// Swagger UI for the Galla API. The description file sits next to this page (openapi.json) and is kept equal to docs/openapi.json by a test.
// Calls go to the same address this page is served from, so no extra settings are needed. The sign-in bar gets a token and fills the Authorize box.
(function () {
  var ui = window.SwaggerUIBundle({
    url: 'openapi.json', dom_id: '#swagger', deepLinking: true, docExpansion: 'none', filter: true, tryItOutEnabled: true, displayRequestDuration: true,
    persistAuthorization: false, defaultModelsExpandDepth: 0, operationsSorter: 'alpha', tagsSorter: 'alpha',
    presets: [window.SwaggerUIBundle.presets.apis, window.SwaggerUIStandalonePreset], layout: 'BaseLayout',
  })
  var state = document.getElementById('state'), out = document.getElementById('out'), form = document.getElementById('signin')
  function signedOut() { ui.authActions.logout(['bearerAuth']); state.textContent = 'Not signed in'; out.hidden = true }
  form.addEventListener('submit', function (e) {
    e.preventDefault(); state.textContent = 'Signing in…'
    fetch('/api/v1/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, credentials: 'omit',
      body: JSON.stringify({ email: document.getElementById('email').value.trim(), password: document.getElementById('password').value, role: document.getElementById('role').value }) })
      .then(function (r) { return r.json().then(function (b) { return { ok: r.ok, body: b } }) })
      .then(function (r) {
        if (!r.ok || !r.body.accessToken) { state.textContent = 'Could not sign in: ' + ((r.body && r.body.message) || 'check the details'); return }
        ui.preauthorizeApiKey('bearerAuth', r.body.accessToken); document.getElementById('password').value = ''
        state.textContent = 'Signed in as ' + document.getElementById('role').value + '. The token lasts about 15 minutes.'; out.hidden = false
      })
      .catch(function () { state.textContent = 'Could not reach the server' })
  })
  out.addEventListener('click', signedOut)
})()
