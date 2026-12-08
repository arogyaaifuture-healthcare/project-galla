import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import MenuTimesPage from './MenuTimesPage'

const json = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status })
afterEach(() => vi.restoreAllMocks())

const time = (over = {}) => ({ id: 'm1', name: 'Breakfast', weekdays: [1, 2, 3, 4, 5, 6, 7], startTime: '07:00', endTime: '11:30', categoryIds: ['c1'], categoryNames: ['Morning items'], active: true, activeNow: true, ...over })

function mock(state: { times: object[]; sent: { url: string; method: string; body?: unknown }[]; fail?: boolean }) {
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (u, init) => {
    const url = String(u); const method = init?.method ?? 'GET'
    if (method !== 'GET') {
      state.sent.push({ url, method, body: init?.body ? JSON.parse(init.body as string) : undefined })
      if (state.fail) return json({ code: 'MENU_TIME_NAME_TAKEN', message: 'There is already a menu time called Breakfast', details: [] }, 409)
      return json({})
    }
    if (url.includes('/menu-times')) return json(state.times)
    if (url.includes('/outlets')) return json([{ id: 'o1', name: 'Spice' }])
    if (url.includes('/menu/categories')) return json([{ id: 'c1', name: 'Morning items' }, { id: 'c2', name: 'Mains' }])
    return json([])
  })
}

describe('Menu times page', () => {
  it('lists each menu time with its hours, days, categories and whether it is being served now', async () => {
    mock({ times: [time(), time({ id: 'm2', name: 'Dinner', startTime: '19:00', endTime: '23:00', weekdays: [5, 6], active: false, activeNow: false, categoryNames: ['Mains'] })], sent: [] })
    render(<MenuTimesPage />)
    expect(await screen.findByText('Breakfast')).toBeInTheDocument()
    expect(screen.getByText('Being served now')).toBeInTheDocument(); expect(screen.getByText('Switched off')).toBeInTheDocument()
    expect(screen.getByText('07:00–11:30')).toBeInTheDocument(); expect(screen.getByText('Categories: Mains')).toBeInTheDocument()
    expect(screen.getByRole('img', { name: 'Days: Fri, Sat' })).toBeInTheDocument()
  })
  it('explains an empty list', async () => {
    mock({ times: [], sent: [] }); render(<MenuTimesPage />)
    expect(await screen.findByText(/whole menu is served all day/)).toBeInTheDocument()
  })
  it('adds a menu time with the chosen categories, days and hours', async () => {
    const state = { times: [], sent: [] as { url: string; method: string; body?: unknown }[] }; mock(state); render(<MenuTimesPage />)
    const form = await screen.findByRole('form', { name: 'Add menu time' })
    await screen.findByLabelText('Mains')
    await userEvent.type(within(form).getByLabelText('Name'), 'Lunch')
    await userEvent.click(within(form).getByLabelText('Mains'))
    await userEvent.click(within(form).getByLabelText('Sun'))
    await userEvent.click(within(form).getByRole('button', { name: 'Add menu time' }))
    expect(await screen.findByText('Menu time added.')).toBeInTheDocument()
    const sent = state.sent[0]
    expect(sent.method).toBe('POST'); expect(sent.url).toContain('/menu-times?outletId=o1')
    expect(sent.body).toEqual({ name: 'Lunch', weekdays: [1, 2, 3, 4, 5, 6], startTime: '07:00', endTime: '11:30', categoryIds: ['c2'], active: true })
  })
  it('will not send without a category or without a day', async () => {
    const state = { times: [], sent: [] as { url: string; method: string; body?: unknown }[] }; mock(state); render(<MenuTimesPage />)
    const form = await screen.findByRole('form', { name: 'Add menu time' }); await screen.findByLabelText('Mains')
    await userEvent.type(within(form).getByLabelText('Name'), 'Lunch')
    await userEvent.click(within(form).getByRole('button', { name: 'Add menu time' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Choose at least one category.')
    await userEvent.click(within(form).getByLabelText('Mains'))
    for (const d of ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']) await userEvent.click(within(form).getByLabelText(d))
    await userEvent.click(within(form).getByRole('button', { name: 'Add menu time' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Choose at least one day.')
    expect(state.sent).toHaveLength(0)
  })
  it('edits, switches off and deletes', async () => {
    const state = { times: [time()], sent: [] as { url: string; method: string; body?: unknown }[] }; mock(state)
    vi.spyOn(window, 'confirm').mockReturnValue(true); render(<MenuTimesPage />)
    await userEvent.click(await screen.findByRole('button', { name: 'Switch off' }))
    expect((state.sent[0].body as { active: boolean }).active).toBe(false); expect(state.sent[0].url).toContain('/menu-times/m1'); expect(state.sent[0].method).toBe('PUT')
    await userEvent.click(screen.getByRole('button', { name: 'Edit' }))
    const form = screen.getByRole('form', { name: 'Change menu time' }); expect(within(form).getByLabelText('Name')).toHaveValue('Breakfast')
    await userEvent.clear(within(form).getByLabelText('Name')); await userEvent.type(within(form).getByLabelText('Name'), 'Brunch')
    await userEvent.click(within(form).getByRole('button', { name: 'Save changes' }))
    expect(await screen.findByText('Menu time changed.')).toBeInTheDocument(); expect((state.sent[1].body as { name: string }).name).toBe('Brunch')
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }))
    expect(state.sent[2].method).toBe('DELETE')
  })
  it('shows the server message when the name is taken', async () => {
    const state = { times: [], sent: [] as { url: string; method: string; body?: unknown }[], fail: true }; mock(state); render(<MenuTimesPage />)
    const form = await screen.findByRole('form', { name: 'Add menu time' }); await screen.findByLabelText('Mains')
    await userEvent.type(within(form).getByLabelText('Name'), 'Breakfast'); await userEvent.click(within(form).getByLabelText('Mains'))
    await userEvent.click(within(form).getByRole('button', { name: 'Add menu time' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('already a menu time called Breakfast')
  })
})
