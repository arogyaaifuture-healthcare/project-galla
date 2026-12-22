import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import RideProgress, { progressOf } from './RideProgress'

describe('RideProgress', () => {
  it('moves from 0 to 1 and never outside', () => {
    expect(progressOf(5, 5)).toBe(0); expect(progressOf(5, 1)).toBeCloseTo(0.8); expect(progressOf(5, 0)).toBe(1); expect(progressOf(5, 9)).toBe(0); expect(progressOf(0, null)).toBe(0)
  })
  it('shows the whole way when delivered', () => {
    render(<RideProgress lat={null} lng={null} destLat={null} destLng={null} delivered />)
    expect(screen.getByLabelText(/100 percent/)).toBeInTheDocument()
  })
  it('shows an early position part of the way', () => {
    const { rerender } = render(<RideProgress lat={12.9} lng={77.6} destLat={12.95} destLng={77.6} />)
    rerender(<RideProgress lat={12.93} lng={77.6} destLat={12.95} destLng={77.6} />)
    expect(screen.getByLabelText(/percent of the way/)).toBeInTheDocument()
  })
})
