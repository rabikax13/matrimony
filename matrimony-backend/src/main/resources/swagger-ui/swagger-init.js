'use strict'

SwaggerUIBundle({
  dom_id: '#swagger-ui',
  url: '/api/openapi',
  validatorUrl: null,
  queryConfigEnabled: false,
  docExpansion: 'list',
  filter: true,
  showMutatedRequest: false,
  async requestInterceptor(request) {
    const url = new URL(request.url, window.location.href)
    if (url.origin !== window.location.origin) {
      throw new Error('Swagger requests must use this app’s origin.')
    }
    if (url.pathname.endsWith('/socket')) {
      throw new Error('Test this endpoint from the app’s chat page using its WebSocket client.')
    }
    if (!['GET', 'HEAD', 'OPTIONS'].includes((request.method || 'GET').toUpperCase())) {
      const response = await fetch('/api/auth/csrf', { credentials: 'same-origin', cache: 'no-store' })
      if (!response.ok) throw new Error('Could not get the CSRF token. Check that Spring Boot is running.')
      const { headerName, token } = await response.json()
      request.headers = { ...request.headers, [headerName]: token }
    }
    return request
  },
})
