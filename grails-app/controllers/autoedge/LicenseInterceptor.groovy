package autoedge

import grails.converters.JSON

class LicenseInterceptor {

    LicenseService licenseService

    LicenseInterceptor() {
        matchAll()
                .except(controller: 'license', action: 'index')
                .except(controller: 'license', action: 'auth')
                .except(controller: 'license', action: 'setupForm')
                .except(controller: 'license', action: 'setup')
                .except(controller: 'license', action: 'generate')
                .except(controller: 'license', action: 'uploadForm')
                .except(controller: 'license', action: 'upload')
                .except(controller: 'license', action: 'required')
    }

    boolean before() {
        String clientIp = request.getHeader("X-Forwarded-For") ?: request.remoteAddr
        if (!licenseService.isValidRemotely(clientIp)) {
            if (request.xhr) {
                response.status = 403
                render([error: 'license_required'] as JSON)
            } else {
                redirect(controller: 'license', action: 'required')
            }
            return false
        }
        return true
    }
}