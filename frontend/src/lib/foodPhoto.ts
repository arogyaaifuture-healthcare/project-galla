import { dishPhoto } from './dishPhotos'

const PHOTO = {
  biryani: '/foods/biryani.jpg',
  burger: '/foods/burger.jpg',
  curry: '/foods/curry.jpg',
  dessert: '/foods/dessert.jpg',
  pizza: '/foods/pizza.jpg',
  salad: '/foods/salad.jpg',
  snacks: '/foods/snacks.jpg',
  referenceDal: '/foods/reference-dal.jpg',
  referenceNaan: '/foods/reference-naan.jpg',
  referenceParatha: '/foods/reference-paratha.jpg',
  referenceRice: '/foods/reference-rice.jpg',
  referenceRoti: '/foods/reference-roti.jpg',
  referenceSamosa: '/foods/reference-samosa.jpg',
} as const

export function foodPhoto(name: string, category = ''): string | null {
  const own = dishPhoto(name)
  if (own) return own
  const item = name.toLowerCase()
  const group = category.toLowerCase()
  if (/\b(dal|daal|dhal)\b/.test(item)) return PHOTO.referenceDal
  if (/\bsamosa\b/.test(item)) return PHOTO.referenceSamosa
  if (/^(plain )?rice$/.test(item.trim())) return PHOTO.referenceRice
  if (/\b(roti|chapati|chapatti|phulka)\b/.test(item)) return PHOTO.referenceRoti
  if (/\b(naan|nan)\b/.test(item)) return PHOTO.referenceNaan
  if (/\b(paratha|parantha)\b/.test(item)) return PHOTO.referenceParatha
  if (/\b(naan|nan|roti|chapati|chapatti|phulka|paratha|parantha|kulcha|puri|poori|bhatura|thepla|bread)\b/.test(item) || /^breads?$/.test(group.trim())) return null
  if (/\b(chai|tea|coffee|drink|beverage|juice|soda|water|lassi|mocktail)\b/.test(item) || /\b(drinks?|beverages?)\b/.test(group)) return null
  if (/\b(cake|pastry|brownie|muffin|dessert|sweet|mithai|kulfi|ice cream)\b/.test(item) || /\b(desserts?|sweets?)\b/.test(group)) return PHOTO.dessert
  if (/\b(burger|sandwich|sub|wrap|fries)\b/.test(item)) return PHOTO.burger
  if (/\b(pizza|pasta|noodle|noodles)\b/.test(item)) return PHOTO.pizza
  if (/\b(samosa|pakora|pakoda|snack|starter|kachori|cutlet|tikki)\b/.test(item) || /\b(starters?|snacks?)\b/.test(group)) return PHOTO.snacks
  if (/\b(salad|raita)\b/.test(item)) return PHOTO.salad
  if (/\b(biryani|biriyani|pulao|pulav|rice|khichdi|khichri)\b/.test(item) || /\b(rice|biryani)\b/.test(group)) return PHOTO.biryani
  return PHOTO.curry
}
