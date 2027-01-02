import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const html = readFileSync('index.html', 'utf8')
const doc = new DOMParser().parseFromString(html, 'text/html')

describe('search engine basics in index.html (what a crawler reads before the app runs)', () => {
  it('has a descriptive title and meta description of a good length', () => {
    const title = doc.title
    expect(title).toMatch(/Galla/); expect(title).toMatch(/restaurant pos/i); expect(title).toMatch(/KOT/); expect(title).toMatch(/free trial/i)
    expect(title.length).toBeLessThanOrEqual(65)
    const d = doc.querySelector('meta[name=description]')?.getAttribute('content') ?? ''
    expect(d.length).toBeGreaterThan(70); expect(d.length).toBeLessThanOrEqual(160)
  })
  it('has exactly one h1 and some real text before the app loads', () => {
    expect(doc.querySelectorAll('#root h1')).toHaveLength(1)
    expect(doc.querySelector('#root h1')?.textContent).toMatch(/Galla/)
    expect((doc.querySelector('#root')?.textContent ?? '').length).toBeGreaterThan(400)
  })
  it('names the canonical address and the share-card details', () => {
    expect(doc.querySelector('link[rel=canonical]')?.getAttribute('href')).toBe('https://galla.org.in/')
    for (const p of ['og:title', 'og:description', 'og:image', 'og:url']) expect(doc.querySelector(`meta[property="${p}"]`)?.getAttribute('content')).toBeTruthy()
    expect(doc.documentElement.lang).toBe('en')
  })
  it('carries valid structured data with only the real contact details', () => {
    const j = JSON.parse(doc.querySelector('script[type="application/ld+json"]')?.textContent ?? '{}')
    const types = (j['@graph'] as { '@type': string }[]).map((x) => x['@type'])
    expect(types).toEqual(expect.arrayContaining(['Organization', 'SoftwareApplication', 'WebSite']))
    expect(JSON.stringify(j)).toContain('support@galla.org.in'); expect(JSON.stringify(j)).toContain('+91-92582-26632')
    expect(JSON.stringify(j)).not.toMatch(/aggregateRating|review/i)
    const app = (j['@graph'] as { '@type': string; offers?: { price: string; priceCurrency: string } }[]).find((x) => x['@type'] === 'SoftwareApplication')
    expect(app?.offers).toMatchObject({ price: '0', priceCurrency: 'INR' })
  })
  it('puts the words people search for, in English and Hindi, where a crawler can read them', () => {
    const text = doc.querySelector('#root')?.textContent ?? ''
    for (const w of ['KOT', 'GST', 'cafes', 'cloud kitchens', 'dhabas', 'Pricing', 'जीएसटी बिलिंग', 'रेस्टोरेंट', 'कैफ़े', 'ढाबे']) expect(text).toContain(w)
  })
  it('ships robots.txt and a sitemap that point at each other', () => {
    expect(readFileSync('public/robots.txt', 'utf8')).toContain('Sitemap: https://galla.org.in/sitemap.xml')
    expect(readFileSync('public/sitemap.xml', 'utf8')).toContain('<loc>https://galla.org.in/</loc>')
  })
})
