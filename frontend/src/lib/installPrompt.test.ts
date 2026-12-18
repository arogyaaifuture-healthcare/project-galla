import { describe, expect, it } from 'vitest'
import { installApp, isIos } from './installPrompt'

describe('install prompt', () => {
  it('says unavailable when the browser has not offered install', async () => { expect(await installApp()).toBe('unavailable') })
  it('does not mistake a desktop browser for iOS', () => { expect(isIos()).toBe(false) })
})
