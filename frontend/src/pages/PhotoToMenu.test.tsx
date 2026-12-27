import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import PhotoToMenu from './PhotoToMenu'
import { ApiError } from '../lib/api'

const api = vi.fn()
vi.mock('../lib/api', async (orig) => ({ ...(await orig<typeof import('../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
const turned = vi.fn()
vi.mock('../lib/resizeImage', () => ({ turnJpeg: async (...a: unknown[]) => { turned(...a); return new Blob(['turned'], { type: 'image/jpeg' }) }, shrinkToJpeg: async (f: File) => { if (f.name === 'bad.heic') throw new Error('cannot open'); return new Blob(['x'], { type: 'image/jpeg' }) } }))
const pdfPages = vi.fn()
vi.mock('../lib/pdfPages', () => ({ pdfToJpegPages: (...a: unknown[]) => pdfPages(...a) }))
const draft = { itemCount: 2, categories: [{ name: 'Starters', items: [{ name: 'Paneer Tikka', price: 220, foodType: 'VEG' }, { name: 'Chicken 65', price: 180.5, foodType: 'NON_VEG' }] }] }
const photo = () => new File(['x'], 'menu.jpg', { type: 'image/jpeg' })

describe('PhotoToMenu', () => {
  beforeEach(() => { api.mockReset() })
  it('says plainly when the AI helper is off and offers no upload', async () => {
    api.mockResolvedValue({ available: false })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    expect(await screen.findByText(/not switched on for this server/)).toBeInTheDocument(); expect(screen.queryByLabelText('Menu photo')).toBeNull()
  })
  it('shows the draft for review and adds only the ticked lines', async () => {
    const onDone = vi.fn(); const posts: unknown[] = []
    api.mockImplementation((p: string, i?: RequestInit) => {
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') return Promise.resolve(draft)
      if (p.startsWith('/menu/categories') && !i) return Promise.resolve([])
      if (p === '/menu/categories') return Promise.resolve({ id: 'c1' })
      posts.push(JSON.parse(String(i?.body))); return Promise.resolve({})
    })
    render(<PhotoToMenu outletId="o1" onDone={onDone} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    expect(await screen.findByDisplayValue('Paneer Tikka')).toBeInTheDocument()
    await userEvent.click(screen.getByLabelText('Add Chicken 65'))
    await userEvent.click(screen.getByRole('button', { name: 'Add 1 item to menu' }))
    expect(await screen.findByText('Added 1 item to your menu.')).toBeInTheDocument()
    expect(posts).toEqual([{ outletId: 'o1', categoryId: 'c1', name: 'Paneer Tikka', basePrice: '220', foodType: 'VEG' }]); expect(onDone).toHaveBeenCalled()
  })
  it('blocks import while a price is not a number', async () => {
    api.mockImplementation((p: string) => p === '/menu/photo-import/status' ? Promise.resolve({ available: true }) : Promise.resolve(draft))
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    const price = await screen.findByLabelText('Price of Paneer Tikka'); await userEvent.clear(price); await userEvent.type(price, 'abc')
    expect(screen.getByText(/missing name or a price/)).toBeInTheDocument(); expect(screen.getByRole('button', { name: 'Add 2 items to menu' })).toBeDisabled()
  })
  it('shows the server message when the picture cannot be read', async () => {
    api.mockImplementation((p: string) => p === '/menu/photo-import/status' ? Promise.resolve({ available: true }) : Promise.reject(new ApiError(422, 'MENU_NOT_READ', 'We could not read that menu. Try a clearer, closer photo.')))
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Try a clearer, closer photo'))
  })
  it('reads several pages, leaves out dishes already on the menu or read twice, and marks unsure lines', async () => {
    const pages = [
      { itemCount: 3, categories: [{ name: 'Starters', items: [{ name: 'Paneer Tikka (Half)', price: 150, foodType: 'VEG' }, { name: 'Paneer Tikka (Full)', price: 280, foodType: 'VEG' }, { name: 'Mnchow Soup', price: 90, foodType: null, check: true }] }] },
      { itemCount: 2, categories: [{ name: 'Starters', items: [{ name: 'Paneer Tikka (Half)', price: 150, foodType: 'VEG' }, { name: 'Dal Makhani', price: 240, foodType: 'VEG' }] }] },
    ]
    let n = 0
    api.mockImplementation((p: string) => {
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') return Promise.resolve(pages[n++])
      if (p.startsWith('/menu/items?outletId=')) return Promise.resolve([{ id: 'i9', categoryId: 'c9', name: 'dal makhani', basePrice: '240.00', active: true, version: 1 }])
      return Promise.resolve([])
    })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), [photo(), photo()])
    expect(await screen.findByDisplayValue('Paneer Tikka (Full)')).toBeInTheDocument()
    const rows = screen.getAllByLabelText('Add Paneer Tikka (Half)'); expect(rows).toHaveLength(2); expect(rows[0]).toBeChecked(); expect(rows[1]).not.toBeChecked()
    expect(screen.getByLabelText('Add Dal Makhani')).not.toBeChecked()
    expect(screen.getByText('Already on your menu, same price')).toBeInTheDocument(); expect(screen.getByText('Read twice')).toBeInTheDocument(); expect(screen.getByText('Check', { selector: 'div' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add 3 items to menu' })).toBeEnabled()
  })
  const items = [
    { id: 'i1', categoryId: 'c1', name: 'Paneer Tikka', basePrice: '200.00', active: true, version: 3 },
    { id: 'i2', categoryId: 'c1', name: 'Chicken 65', basePrice: '180.50', active: true, version: 1 },
    { id: 'i3', categoryId: 'c1', name: 'Old Special', basePrice: '99.00', active: false, version: 1 },
    { id: 'i4', categoryId: 'c1', name: 'Tea', basePrice: '10.00', active: true, version: 1 },
    { id: 'i5', categoryId: 'c2', name: 'Tea', basePrice: '12.00', active: true, version: 1 },
  ]
  it('updates only the price of a dish already on the menu, adds new dishes, and leaves the rest alone', async () => {
    const calls: { p: string; i?: RequestInit }[] = []
    const d = { itemCount: 5, categories: [{ name: 'Starters', items: [
      { name: 'Paneer Tikka', price: 220, foodType: 'VEG' }, { name: 'Chicken 65', price: 180.5, foodType: 'NON_VEG' }, { name: 'Old Special', price: 120, foodType: null },
      { name: 'Gulab Jamun', price: 60, foodType: 'VEG' }] }, { name: 'Beverages', items: [{ name: 'Tea', price: 15, foodType: null }] }] }
    api.mockImplementation((p: string, i?: RequestInit) => {
      calls.push({ p, i })
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') return Promise.resolve(d)
      if (p.startsWith('/menu/items?')) return Promise.resolve(items)
      if (p.startsWith('/menu/categories') && !i) return Promise.resolve([{ id: 'c1', name: 'Starters' }, { id: 'c2', name: 'Drinks' }])
      return Promise.resolve({ id: 'new' })
    })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    expect(await screen.findByText(/Price ₹200 → ₹220/)).toBeInTheDocument()
    expect(screen.getByText('was ₹200')).toBeInTheDocument()
    expect(screen.getByText('Already on your menu, same price')).toBeInTheDocument()
    expect(screen.getByText('Switched off on your menu: left alone')).toBeInTheDocument()
    expect(screen.getByText('Several dishes have this name: left alone')).toBeInTheDocument()
    expect(screen.getByLabelText('Add Chicken 65')).toBeDisabled()
    await userEvent.click(screen.getByRole('button', { name: 'Add 1 item and update 1 price' }))
    expect(await screen.findByText(/Added 1 item to your menu\. Updated 1 price\./)).toBeInTheDocument()
    const writes = calls.filter((c) => c.i?.method === 'PATCH' || (c.i?.method === 'POST' && c.p === '/menu/items')).map((c) => [c.i?.method, c.p, JSON.parse(String(c.i?.body))])
    expect(writes).toEqual([['PATCH', '/menu/items/i1', { basePrice: '220', version: 3 }], ['POST', '/menu/items', { outletId: 'o1', categoryId: 'c1', name: 'Gulab Jamun', basePrice: '60', foodType: 'VEG' }]])
  })
  it('does not update a price it was unsure of until the owner ticks it', async () => {
    const d = { itemCount: 1, categories: [{ name: 'Starters', items: [{ name: 'Paneer Tikka', price: 2200, foodType: null, check: true }] }] }
    api.mockImplementation((p: string, i?: RequestInit) => {
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') return Promise.resolve(d)
      if (p.startsWith('/menu/items?')) return Promise.resolve(items)
      if (p.startsWith('/menu/categories') && !i) return Promise.resolve([{ id: 'c1', name: 'Starters' }])
      return Promise.resolve({})
    })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    expect(await screen.findByText('Hard to read: check, then tick to update')).toBeInTheDocument()
    expect(screen.getByLabelText('Add Paneer Tikka')).not.toBeChecked()
    expect(screen.getByRole('button', { name: /to menu/ })).toBeDisabled()
    await userEvent.click(screen.getByLabelText('Add Paneer Tikka'))
    expect(screen.getByRole('button', { name: 'Update 1 price' })).toBeEnabled()
  })
  it('reads a PDF menu page by page, shows the pages, and explains a file it cannot open', async () => {
    pdfPages.mockResolvedValue([new Blob(['a'], { type: 'image/jpeg' }), new Blob(['b'], { type: 'image/jpeg' })])
    let n = 0
    api.mockImplementation((p: string) => {
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') return Promise.resolve({ itemCount: 1, categories: [{ name: 'Menu', items: [{ name: `Dish ${++n}`, price: 50, foodType: null }] }] })
      return Promise.resolve([])
    })
    URL.createObjectURL = vi.fn(() => 'blob:page'); URL.revokeObjectURL = vi.fn()
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), [new File(['p'], 'menu.pdf', { type: 'application/pdf' }), new File(['h'], 'bad.heic', { type: 'image/heic' })])
    expect(await screen.findByDisplayValue('Dish 2')).toBeInTheDocument()
    expect(pdfPages).toHaveBeenCalledTimes(1); expect(screen.getByAltText('Menu page 2')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('"bad.heic" could not be opened here. Please use a JPG, PNG, WebP or PDF.')
  })
  it('keeps a printed description (editable) and sends none for a dish that has none', async () => {
    const posts: Record<string, unknown>[] = []
    const withText = { itemCount: 2, categories: [{ name: 'Pasta', items: [{ name: 'White Sauce Pasta', price: 220, foodType: 'VEG', description: 'Penne in creamy white sauce' }, { name: 'Dal', price: 150, foodType: null, description: null }] }] }
    api.mockImplementation((p: string, i?: RequestInit) => {
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') return Promise.resolve(withText)
      if (p.startsWith('/menu/categories') && !i) return Promise.resolve([])
      if (p === '/menu/categories') return Promise.resolve({ id: 'c1' })
      posts.push(JSON.parse(String(i?.body))); return Promise.resolve({})
    })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    const d = await screen.findByLabelText('Description of White Sauce Pasta'); expect(d).toHaveValue('Penne in creamy white sauce')
    await userEvent.clear(d); await userEvent.type(d, 'Penne, white sauce, mushrooms')
    await userEvent.click(screen.getByRole('button', { name: 'Add 2 items to menu' }))
    await screen.findByText('Added 2 items to your menu.')
    expect(posts[0].description).toBe('Penne, white sauce, mushrooms'); expect('description' in posts[1]).toBe(false)
  })
  it('turns a sideways page and reads it again, replacing only that page', async () => {
    let reads = 0
    api.mockImplementation((p: string) => {
      if (p === '/menu/photo-import/status') return Promise.resolve({ available: true })
      if (p === '/menu/photo-import') { reads++; return Promise.resolve(reads === 1 ? { itemCount: 0, categories: [] } : draft) }
      return Promise.resolve([])
    })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), photo())
    expect(await screen.findByText(/could not find any dishes/)).toHaveTextContent('use Turn')
    await userEvent.click(screen.getByRole('button', { name: 'Turn page 1 and read it again' }))
    expect(await screen.findByDisplayValue('Paneer Tikka')).toBeInTheDocument()
    expect(turned).toHaveBeenCalledTimes(1); expect(reads).toBe(2)
  })
})
