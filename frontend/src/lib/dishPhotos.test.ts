import { describe, expect, it } from 'vitest'
import { buildIndex, dishWords, matchDish } from './dishPhotos'

const idx = buildIndex({
  '../assets/dishes/dal.jpg': '/dal.jpg', '../assets/dishes/masala-dosa.jpg': '/md.jpg', '../assets/dishes/dosa.jpg': '/dosa.jpg',
  '../assets/dishes/paneer-butter-masala.jpg': '/pbm.jpg', '../assets/dishes/paneer.jpg': '/paneer.jpg', '../assets/dishes/cold-coffee.webp': '/cc.webp',
  '../assets/dishes/biryani.png': '/bir.png', '../assets/dishes/ice-cream.jpg': '/ic.jpg', '../assets/dishes/gulab-jamun.jpg': '/gj.jpg',
})

describe('dish picture matching', () => {
  it('ignores capital letters, punctuation and filler words', () => {
    expect(matchDish(idx, 'DAL')).toBe('/dal.jpg')
    expect(matchDish(idx, 'dal')).toBe('/dal.jpg')
    expect(matchDish(idx, 'Special Dal (Full)')).toBe('/dal.jpg')
    expect(matchDish(idx, 'Dosa - Masala')).toBe('/md.jpg')
  })
  it('unifies common spellings, Hindi words and forgives one typing mistake', () => {
    expect(matchDish(idx, 'Daal Fry')).toBe('/dal.jpg')
    expect(matchDish(idx, 'दाल तड़का')).toBe('/dal.jpg')
    expect(matchDish(idx, 'Chicken Biriyani')).toBe('/bir.png')
    expect(matchDish(idx, 'Chiken Biryanii')).toBe('/bir.png')
    expect(matchDish(idx, 'Gulab Jamun')).toBe('/gj.jpg')
    expect(matchDish(idx, 'Icecream')).toBe('/ic.jpg')
  })
  it('prefers the most specific picture', () => {
    expect(matchDish(idx, 'Paneer Butter Masala')).toBe('/pbm.jpg')
    expect(matchDish(idx, 'Paneer Tikka')).toBe('/paneer.jpg')
    expect(matchDish(idx, 'Plain Dosa')).toBe('/dosa.jpg')
    expect(matchDish(idx, 'Cold Coffee')).toBe('/cc.webp')
  })
  it('returns nothing for a dish it has no picture for, and never matches a short word loosely', () => {
    expect(matchDish(idx, 'Chef Special')).toBeNull()
    expect(matchDish(idx, 'Dum Aloo')).toBeNull()
    expect(matchDish(idx, 'Dai')).toBeNull()
    expect(matchDish(idx, '')).toBeNull()
    expect(dishWords('  ICE   Cream!! ')).toEqual(['ice-cream'])
  })
})
