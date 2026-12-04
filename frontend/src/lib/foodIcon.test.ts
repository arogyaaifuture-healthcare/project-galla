import { describe, expect, it } from 'vitest'
import { foodIcon } from './foodIcon'

describe('foodIcon', () => {
  it('picks a picture from the name', () => {
    expect(foodIcon('Dal Tadka')).toBe('🍲'); expect(foodIcon('Butter Roti')).toBe('🫓'); expect(foodIcon('Chicken Biryani')).toBe('🍛')
    expect(foodIcon('Masala Chai')).toBe('🍵')
    expect(foodIcon('Lunch')).toBe('🍱'); expect(foodIcon('Breakfast')).toBe('🍳'); expect(foodIcon('Dinner')).toBe('🍽️'); expect(foodIcon('Cold Coffee')).toBe('☕'); expect(foodIcon('Veg Pizza')).toBe('🍕')
  })
  it('falls back to the food type, then to a plate', () => {
    expect(foodIcon('Chef special', 'NON_VEG')).toBe('🍗'); expect(foodIcon('Chef special', 'EGG')).toBe('🥚'); expect(foodIcon('Chef special', 'VEG')).toBe('🥗'); expect(foodIcon('Chef special')).toBe('🍽️')
  })
  it('is case-insensitive and matches whole words only', () => {
    expect(foodIcon('DAL FRY')).toBe('🍲'); expect(foodIcon('Modal')).toBe('🍽️')
  })
})
