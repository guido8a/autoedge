<!DOCTYPE html>
<html>
<head><title>Gestión de Licencia</title></head>
<body>
<h1>Gestión de Licencia</h1>
<p>
    <a href="${createLink(action: 'setupForm')}">Generar par de claves</a>
    <a href="${createLink(action: 'auth', params: [target: 'generate'])}">Generar archivo de activación</a> |
    <a href="${createLink(action: 'uploadForm')}">Subir archivo de activación</a>
</p>
</body>
</html>