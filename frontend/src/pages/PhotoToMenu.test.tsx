import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import PhotoToMenu from './PhotoToMenu'
import { ApiError } from '../lib/api'

const api = vi.fn()
vi.mock('../lib/api', async (orig) => ({ ...(await orig<typeof import('../lib/api')>()), api: (...a: unknown[]) => api(...a) }))
vi.mock('../lib/resizeImage', () => ({ shrinkToJpeg: async () => new Blob(['x'], { type: 'image/jpeg' }) }))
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
      if (p.startsWith('/menu/items?outletId=')) return Promise.resolve([{ name: 'dal makhani' }])
      return Promise.resolve([])
    })
    render(<PhotoToMenu outletId="o1" onDone={() => undefined} />)
    await userEvent.upload(await screen.findByLabelText('Menu photo'), [photo(), photo()])
    expect(await screen.findByDisplayValue('Paneer Tikka (Full)')).toBeInTheDocument()
    const rows = screen.getAllByLabelText('Add Paneer Tikka (Half)'); expect(rows).toHaveLength(2); expect(rows[0]).toBeChecked(); expect(rows[1]).not.toBeChecked()
    expect(screen.getByLabelText('Add Dal Makhani')).not.toBeChecked()
    expect(screen.getByText('Already on your menu')).toBeInTheDocument(); expect(screen.getByText('Read twice')).toBeInTheDocument(); expect(screen.getByText('Check', { selector: 'div' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add 3 items to menu' })).toBeEnabled()
  })
})
