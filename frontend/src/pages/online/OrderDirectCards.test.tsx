import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import OrderDirectCards from './OrderDirectCards'

describe('OrderDirectCards', () => {
  it('shows four cards with the name and link, and twelve stickers when chosen', async () => {
    render(<OrderDirectCards link="https://galla.org.in/order/spice" restaurant="Spice Garden" />)
    expect(screen.getAllByText('Order direct from Spice Garden')).toHaveLength(4)
    expect(screen.getAllByText('galla.org.in/order/spice')).toHaveLength(4)
    await userEvent.selectOptions(screen.getByLabelText('Print'), 'sticker')
    expect(screen.getAllByText('Order direct from Spice Garden')).toHaveLength(12)
  })
  it('prints from the button and shows an offer only when typed', async () => {
    const print = vi.spyOn(window, 'print').mockImplementation(() => undefined)
    render(<OrderDirectCards link="https://galla.org.in/order/spice" restaurant="" />)
    expect(screen.getAllByText('Order direct')).toHaveLength(4)
    await userEvent.click(screen.getByRole('button', { name: 'Print or save as PDF' })); expect(print).toHaveBeenCalled()
  })
})
