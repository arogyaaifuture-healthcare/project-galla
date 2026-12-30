import { describe, expect, it } from 'vitest'
import { foodPhoto } from './foodPhoto'

describe('foodPhoto', () => {
  it('chooses a matching local photo for recognizable menu items', () => {
    expect(foodPhoto('Chicken Biryani')).toBe('/foods/biryani.jpg')
    expect(foodPhoto('Samosa', 'Starters')).toBe('/foods/reference-samosa.jpg')
    expect(foodPhoto('Chocolate Cake')).toBe('/foods/dessert.jpg')
    expect(foodPhoto('Paneer Tikka', 'Mains')).toBe('/foods/curry.jpg')
  })

  it('leaves drinks on their existing food-icon fallback', () => {
    expect(foodPhoto('Masala Chai', 'Beverages')).toBeNull()
  })

  it('uses matching reference photos for the dishes while preserving generic rice matching', () => {
    expect(foodPhoto('Butter Naan', 'Breads & Rice')).toBe('/foods/reference-naan.jpg')
    expect(foodPhoto('Dal Makhani')).toBe('/foods/reference-dal.jpg')
    expect(foodPhoto('Plain Rice')).toBe('/foods/reference-rice.jpg')
    expect(foodPhoto('Roti')).toBe('/foods/reference-roti.jpg')
    expect(foodPhoto('Paratha')).toBe('/foods/reference-paratha.jpg')
    expect(foodPhoto('Jeera Rice', 'Breads & Rice')).toBe('/foods/biryani.jpg')
  })

  it('shows no picture rather than a wrong one when the dish is not recognised', () => {
    expect(foodPhoto('Masala Dosa', 'Starters')).toBeNull()
    expect(foodPhoto('Gulab Jamun', 'Starters')).toBeNull()
    expect(foodPhoto('Chef Special', 'Mains')).toBeNull()
  })
})
