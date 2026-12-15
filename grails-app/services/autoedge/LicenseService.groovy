package autoedge

import org.apache.commons.net.ntp.NTPUDPClient
import org.apache.commons.net.ntp.TimeInfo
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import groovy.json.JsonSlurper
import java.net.HttpURLConnection
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.time.ZoneId
import java.net.NetworkInterface
import java.net.InetAddress

@Service
class LicenseService {

    private static final String PUBLIC_KEY_B64 = "MCowBQYDK2VwAyEABDOCci4GeGwEcuUP2OmSnuaBL4I/LSYOt1Q+tXd/pq8="

    private String loadPublicKey() {
        return PUBLIC_KEY_B64
    }

    @Value('${app.license.masterPassword}')
    String masterPassword

    @Value('${app.license.licenseFile}')
    String licenseFileName

    @Value('${app.license.tempFile}')
    String tempFilePath

    @Value('${app.license.ntpServer}')
    String ntpServer

    // Estado en memoria de las claves generadas (se pierden al reiniciar; el administrador debe descargarlas)
    private String generatedPrivateKeyB64
    private String generatedPublicKeyB64

    // URL del servidor de verificación (en producción: http://www.tedein.com.ec/api/license/verify)
//    private static final String VERIFY_URL = "http://127.0.0.1:8081/api/license/verify"
    private static final String VERIFY_URL = "http://www.tedein.com.ec/api/license/verify"

// Clave pública del par del SERVIDOR (distinta a PUBLIC_KEY_B64)
    private static final String SERVER_PUBLIC_KEY_B64 = "MCowBQYDK2VwAyEABDOCci4GeGwEcuUP2OmSnuaBL4I/LSYOt1Q+tXd/pq8="
    // ---------- Generación de claves y licencia ----------

    Map generateKeyPair() {
        def gen = KeyPairGenerator.getInstance("Ed25519")
        def pair = gen.generateKeyPair()
        generatedPrivateKeyB64 = Base64.getEncoder().encodeToString(pair.private.encoded)
        generatedPublicKeyB64 = Base64.getEncoder().encodeToString(pair.public.encoded)
        return [privateKey: generatedPrivateKeyB64, publicKey: generatedPublicKeyB64]
    }

    /**
     * Firma un payload con la clave privada generada y devuelve el contenido del archivo de activación
     */
    String generateActivationFile(LocalDate expiresDate) {
        if (!generatedPrivateKeyB64) {
            throw new IllegalStateException("Primero debe generar el par de claves")
        }
        String payload = "expires=${expiresDate}"
        byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8)

        byte[] privBytes = Base64.getDecoder().decode(generatedPrivateKeyB64)
        def privateKey = KeyFactory.getInstance("Ed25519")
                .generatePrivate(new PKCS8EncodedKeySpec(privBytes))

        def signer = Signature.getInstance("Ed25519")
        signer.initSign(privateKey)
        signer.update(payloadBytes)
        byte[] firma = signer.sign()

        return payload + "." + Base64.getEncoder().encodeToString(firma)
    }

    String getGeneratedPublicKey() { return generatedPublicKeyB64 }
    String getGeneratedPrivateKey() { return generatedPrivateKeyB64 }

    // ---------- Validación de activación ----------

    /**
     * Valida el archivo subido por el usuario. Si es correcto y vigente, lo persiste
     * en el sistema de archivos y escribe el archivo temporal de caché.
     */
    Map validateAndStore(String contenido) {
        String pubKey = loadPublicKey()
        if (!pubKey) {
            return [valid: false, message: "Falta la clave pública en el servidor (public.key)"]
        }
        Map result = parseAndValidate(contenido, pubKey)
        if (!result.valid) return result

        Files.writeString(Path.of(licenseFileName), contenido)
        Files.writeString(Path.of(tempFilePath), "expires=${result.expiresDate}")
        return result
    }

    /**
     * Verificación de activación en cada solicitud:
     * 1. Si el archivo temporal existe y no ha expirado según NTP → válido (sin releer .lic).
     * 2. Si no, se lee .lic, se verifica firma y se compara fecha con NTP.
     */
    boolean isActive() {
        try {
            Path tmp = Path.of(tempFilePath)
            LocalDate cachedExpires = null

            if (Files.exists(tmp)) {
                String tmpContent = Files.readString(tmp)
                if (tmpContent.startsWith("expires=")) {
                    cachedExpires = LocalDate.parse(tmpContent.substring("expires=".length()))
                }
            }

            // La comparación de hora se hace SIEMPRE con NTP, incluso con caché
            Instant now = obtenerHoraNTP()
            LocalDate hoy = now.atZone(ZoneId.systemDefault()).toLocalDate()

            if (cachedExpires != null && !hoy.isAfter(cachedExpires)) {
                return true
            }

            // Si no hay caché válida, leer el archivo .lic
            Path licPath = Path.of(licenseFileName)
            if (!Files.exists(licPath)) return false
            String contenido = Files.readString(licPath)

            // La clave pública debe estar persistida o en memoria
            String pubKey = publicKeyB64 != null ? publicKeyB64 : generatedPublicKeyB64
            if (!pubKey) return false

            Map result = parseAndValidate(contenido, pubKey)
            if (result.valid && !hoy.isAfter(result.expiresDate)) {
                // Re-escribir el archivo temporal (puede haber sido borrado)
                Files.writeString(tmp, "expires=${result.expiresDate}")
                return true
            }
            return false

        } catch (Exception e) {
            return false
        }
    }

    boolean isValidRemotely(String clientIp = null) {
        try {
            Path licPath = Path.of(licenseFileName)
            if (!Files.exists(licPath)) {
                println "Verificación remota: no existe ${licPath}"
                return false
            }
            String lic = Files.readString(licPath).trim()

            def conn = (HttpURLConnection) new URL(VERIFY_URL).openConnection()
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.setRequestProperty("Content-Type", "text/plain; charset=UTF-8")
            conn.setRequestProperty("X-Machine-Id", getMachineId())   // <-- nuevo
            if (clientIp) {
                conn.setRequestProperty("X-Client-IP", clientIp)
            }
            conn.outputStream.withWriter("UTF-8") { it.write(lic) }

            int code = conn.responseCode
            if (code != 200) {
                println "Verificación remota: HTTP ${code}"
                return false
            }

            def resp = new JsonSlurper().parseText(conn.inputStream.getText("UTF-8"))
            println "Respuesta del servidor: status=${resp.status}, payload=${resp.payload}"
            if (resp.status != "valid") {
                println "Verificación remota: status=${resp.status}"
                return false
            }

            // Verificar firma del servidor con SERVER_PUBLIC_KEY_B64
            byte[] pubBytes = Base64.getDecoder().decode(SERVER_PUBLIC_KEY_B64)
            def pubKey = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(pubBytes))

            def verifier = Signature.getInstance("Ed25519")
            verifier.initVerify(pubKey)
            verifier.update(resp.payload.getBytes("UTF-8"))
            if (!verifier.verify(Base64.getDecoder().decode(resp.signature))) {
                println "Verificación remota: firma del servidor inválida"
                return false
            }

            // Extraer expires del payload firmado (no del JSON sin firmar)
            Map<String, String> campos = [:]
            resp.payload.split(";").each { par ->
                def kv = par.split("=", 2)
                if (kv.length == 2) campos[kv[0]] = kv[1]
            }
            if (!campos.expires) {
                println "Verificación remota: payload sin expires"
                return false
            }

            LocalDate expires = LocalDate.parse(campos.expires)
            LocalDate hoy = obtenerHoraNTP().atZone(ZoneId.systemDefault()).toLocalDate()
            boolean vigente = !hoy.isAfter(expires)
            println "Verificación remota: id=${campos.id}, expires=${expires}, hoy=${hoy}, vigente=${vigente}"
            return vigente

        } catch (Exception e) {
            println "Verificación remota falló: ${e.message}"
            return false
        }
    }
    private Map parseAndValidate(String contenido, String publicKeyB64) {
        try {
            String[] partes = contenido.split("\\.")
            if (partes.length != 2) return [valid: false, message: "Formato inválido"]

            String payload = partes[0]
            byte[] firma = Base64.getDecoder().decode(partes[1])

            byte[] pubBytes = Base64.getDecoder().decode(publicKeyB64)
            def publicKey = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(pubBytes))

            def verifier = Signature.getInstance("Ed25519")
            verifier.initVerify(publicKey)
            verifier.update(payload.getBytes(StandardCharsets.UTF_8))
            if (!verifier.verify(firma)) return [valid: false, message: "Firma inválida"]

            // Parsear id=...;expires=...
            Map<String, String> campos = [:]
            payload.split(";").each { par ->
                def kv = par.split("=", 2)
                if (kv.length == 2) campos[kv[0]] = kv[1]
            }

            if (!campos.expires) return [valid: false, message: "Falta expires"]
            LocalDate expiresDate = LocalDate.parse(campos.expires)

            return [valid: true, expiresDate: expiresDate, licenseId: campos.id]

        } catch (Exception e) {
            return [valid: false, message: "Error al validar: ${e.message}"]
        }
    }
    private Instant obtenerHoraNTP() throws Exception {
        def client = new NTPUDPClient()
        client.defaultTimeout = 5000
        client.open()
        try {
            def host = InetAddress.getByName(ntpServer)
            TimeInfo info = client.getTime(host)
            return Instant.ofEpochMilli(info.returnTime)
        } finally {
            client.close()
        }
    }

    String getMachineId() {
        try {
            // Windows: MachineGuid del registro
            if (System.getProperty("os.name").toLowerCase().contains("win")) {
                def proc = ['reg', 'query', 'HKLM\\SOFTWARE\\Microsoft\\Cryptography', '/v', 'MachineGuid'].execute()
                proc.waitFor()
                def matcher = proc.in.text =~ /MachineGuid\s+REG_SZ\s+([a-fA-F0-9-]+)/
                if (matcher.find()) return matcher.group(1)
            }
            // Linux/Mac: /etc/machine-id o /var/lib/dbus/machine-id
            def f = new File("/etc/machine-id")
            if (f.exists()) return f.text.trim()
            f = new File("/var/lib/dbus/machine-id")
            if (f.exists()) return f.text.trim()
        } catch (Exception e) {
            // fallback abajo
        }
        // Fallback: MAC + hostname
        def mac = NetworkInterface.networkInterfaces
                .find { !it.loopback && it.up && it.hardwareAddress }
                ?.hardwareAddress?.encodeHex()?.toString()
        return "${InetAddress.localHost.hostName}-${mac ?: 'unknown'}"
    }
}