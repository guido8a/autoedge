<!DOCTYPE html>
<html>
<head><title>Activar licencia</title></head>
<body>
<h1>Activar licencia</h1>
<g:if test="${flash.error}"><p style="color:red">${flash.error}</p></g:if>
<g:form action="upload" method="POST" enctype="multipart/form-data">
    <label>Archivo de licencia (.lic):
        <input type="file" name="licenseFile" accept=".lic" required/>
    </label><br/>
    <button type="submit">Activar</button>
</g:form>
</body>
</html>