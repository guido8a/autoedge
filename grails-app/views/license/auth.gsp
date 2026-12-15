<!DOCTYPE html>
<html>
<head><title>Autenticación</title></head>
<body>
<h1>Contraseña Maestra</h1>
<g:if test="${flash.error}"><p style="color:red">${flash.error}</p></g:if>
<g:form action="${params.target}" method="POST">
    <label>Contraseña: <input type="password" name="masterPassword"/></label>
    <button type="submit">Continuar</button>
</g:form>
</body>
</html>