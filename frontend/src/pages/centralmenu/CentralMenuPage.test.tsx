import { afterEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import CentralMenuPage from './CentralMenuPage'

const counts = { categoriesCreated: 1, itemsCreated: 3, itemsUpdated: 0, skippedOverridden: 0, skippedNameExists: 0, itemsDeactivated: 0, variantsChanged: 0, groupsChanged: 0 }
function mock(outlets: unknown[]) {
  const calls: string[] = []
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    calls.push(String(url))
    const u = String(url); let body: unknown = []
    if (u.endsWith('/outlets')) body = outlets
    else if (u.includes('/preview') || u.includes('/publish')) body = { dryRun: u.includes('/preview'), mode: 'ADD_AND_UPDATE', targets: [{ outletId: 'b', outletName: 'Branch', counts }], runId: null }
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }))
  return calls
}
afterEach(() => vi.unstubAllGlobals())

describe('CentralMenuPage', () => {
  it('says so when there is only one outlet', async () => {
    mock([{ id: 'a', name: 'Main' }])
    render(<CentralMenuPage />)
    expect(await screen.findByText(/You have one outlet/)).toBeInTheDocument()
  })
  it('previews before it lets you publish', async () => {
    const calls = mock([{ id: 'a', name: 'Main' }, { id: 'b', name: 'Branch' }])
    render(<CentralMenuPage />)
    await userEvent.click(await screen.findByLabelText('Branch'))
    expect(screen.getByRole('button', { name: 'Publish' })).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Preview' }))
    expect(await screen.findByText(/3 new items/)).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Publish' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Publish' }))
    await waitFor(() => expect(calls.some((c) => c.includes('/central-menu/publish'))).toBe(true))
  })
})
