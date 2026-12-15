package autoedge

import java.time.LocalDate

class LicenseController {

    LicenseService licenseService

    // Página de bienvenida con enlace a setup
    def index() {
        render(view: 'index')
    }

    // Formulario de contraseña maestra (compartido para setup y upload)
    def auth() {
        // Solo renderiza el formulario
    }

    // GET: muestra el formulario para introducir la contraseña maestra
    def setupForm() {
        render(view: 'setupForm')
    }

    // POST: verifica contraseña y genera las claves
    def setup() {
        if (!verifyMaster()) return
        Map keys = licenseService.generateKeyPair()
        render(view: 'setup', model: [privateKey: keys.privateKey, publicKey: keys.publicKey])
    }

    // Genera el archivo de activación a partir de una fecha
    def generate() {
        if (!verifyMaster()) return
        String expiresStr = params.expires
        if (!expiresStr) {
            flash.error = "Debe indicar la fecha de expiración (yyyy-MM-dd)"
            redirect(action: 'auth', params: [target: 'generate'])
            return
        }
        try {
            LocalDate fecha = LocalDate.parse(expiresStr)
            String contenido = licenseService.generateActivationFile(fecha)
            response.setHeader("Content-Disposition", "attachment; filename=\"license.lic\"")
            response.setContentType("text/plain")
            response.outputStream.write(contenido.getBytes(StandardCharsets.UTF_8))
            response.outputStream.flush()
        } catch (Exception e) {
            flash.error = "Error: ${e.message}"
            redirect(action: 'auth', params: [target: 'generate'])
        }
    }

    // Página para subir el archivo de activación
    def uploadForm() {
        render(view: 'upload')
    }

    // Procesa el archivo subido
    def upload() {
        def file = request.getFile('licenseFile')
        if (!file || file.empty) {
            flash.error = "Debe seleccionar un archivo"
            redirect(action: 'uploadForm')
            return
        }
        String contenido = file.inputStream.getText("UTF-8")

        // La clave pública la carga el propio servicio desde public.key
        Map result = licenseService.validateAndStore(contenido)

        if (result.valid) {
            flash.message = "Licencia activada hasta ${result.expiresDate}"
            redirect(controller: 'selenium', action: 'index')
        } else {
            flash.error = "Licencia inválida: ${result.message}"
            redirect(action: 'uploadForm')
        }
    }

    // Página de error de licencia (mostrada por el interceptor)
    def required() {
        render(view: 'required')
    }

    private boolean verifyMaster() {
        if (request.method != 'POST') {
            response.status = 405
            render "405 - La contraseña maestra debe enviarse por POST"
            return false
        }
        String pass = params.masterPassword
        if (pass != licenseService.masterPassword) {
            response.status = 403
            render "403 - Contraseña maestra incorrecta"
            return false
        }
        return true
    }
}