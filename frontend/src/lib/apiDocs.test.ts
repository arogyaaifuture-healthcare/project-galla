import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

// The API page (public/api-docs) shows its own copy of the API description. It must be the committed one, or testers would read an old API.
describe('API docs page', () => {
  it('shows the same description as docs/openapi.json (run "npm run gen" in tools/gen-api to refresh both)', () => {
    expect(readFileSync('public/api-docs/openapi.json', 'utf8')).toBe(readFileSync('../docs/openapi.json', 'utf8'))
  })
  it('loads only its own files, so it works with no outside network', () => {
    const html = readFileSync('public/api-docs/index.html', 'utf8')
    expect(html).not.toMatch(/(src|href)="https?:/)
    for (const f of ['swagger-ui-bundle.js', 'swagger-ui-standalone-preset.js', 'swagger-ui.css', 'init.js']) expect(readFileSync(`public/api-docs/${f}`).length).toBeGreaterThan(100)
  })
  it('keeps the service worker away from the docs page so it cannot replace the app shell', () => {
    expect(readFileSync('public/sw.js', 'utf8')).toContain("url.pathname.startsWith('/api-docs/')")
  })
})
