<!DOCTYPE html>
<html>
<head><title>Claves generadas</title></head>
<body>
<h1>Claves generadas</h1>
<p>Guarde la clave privada en un lugar seguro (no la distribuya). Incorpore la clave pública en el programa.</p>
<h3>Clave privada (PKCS#8 Base64)</h3>
<textarea rows="6" cols="80" readonly>${privateKey}</textarea>
<h3>Clave pública (X.509 Base64)</h3>
<textarea rows="6" cols="80" readonly>${publicKey}</textarea>
<p><a href="${createLink(action: 'index')}">Volver</a></p>
</body>
</html>