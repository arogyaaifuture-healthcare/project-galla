import { act, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import QRCode from 'qrcode'
import Qr from './Qr'

afterEach(() => vi.restoreAllMocks())

describe('Qr', () => {
  it('does not show the previous payment QR while a new one is being generated', async () => {
    let finish: (value: string) => void = () => { throw new Error('QR generation not started') }
    vi.spyOn(QRCode, 'toDataURL')
      .mockImplementationOnce(() => Promise.resolve('data:image/png;base64,OLD'))
      .mockImplementationOnce(() => new Promise<string>((resolve) => { finish = resolve }))
    const { rerender } = render(<Qr value="old payment" />)
    expect(await screen.findByAltText('UPI payment QR code')).toHaveAttribute('src', 'data:image/png;base64,OLD')
    rerender(<Qr value="new payment" />)
    expect(screen.queryByAltText('UPI payment QR code')).toBeNull()
    expect(screen.getByLabelText('Loading QR code')).toBeInTheDocument()
    await act(async () => finish('data:image/png;base64,NEW'))
    expect(screen.getByAltText('UPI payment QR code')).toHaveAttribute('src', 'data:image/png;base64,NEW')
  })
  it('recovers when a different QR can be generated after an error', async () => {
    vi.spyOn(QRCode, 'toDataURL')
      .mockImplementationOnce(() => Promise.reject(new Error('failed')))
      .mockImplementationOnce(() => Promise.resolve('data:image/png;base64,NEW'))
    const { rerender } = render(<Qr value="bad payment" />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Could not draw the QR code')
    rerender(<Qr value="new payment" />)
    expect(await screen.findByAltText('UPI payment QR code')).toHaveAttribute('src', 'data:image/png;base64,NEW')
  })
})
