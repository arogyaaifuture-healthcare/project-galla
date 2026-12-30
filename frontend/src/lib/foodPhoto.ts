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

/**
 * Picks a stock picture only when the dish name clearly says what it is. A wrong picture (a samosa on a Gulab Jamun) is worse than none,
 * so anything not recognised returns null and the card shows the dish's own icon instead; the owner can upload a real picture.
 */
export function foodPhoto(name: string, category = ''): string | null {
  const own = dishPhoto(name)
  if (own) return own
  const item = name.toLowerCase()
  const group = category.toLowerCase()
  if (/\b(dal|daal|dhal)\b/.test(item)) return PHOTO.referenceDal
  if (/\bsamosa\b/.test(item)) return PHOTO.referenceSamosa
  if (/^(plain |steamed )?rice$/.test(item.trim())) return PHOTO.referenceRice
  if (/\b(roti|chapati|chapatti|phulka)\b/.test(item)) return PHOTO.referenceRoti
  if (/\b(naan|nan)\b/.test(item)) return PHOTO.referenceNaan
  if (/\b(paratha|parantha)\b/.test(item)) return PHOTO.referenceParatha
  if (/\b(kulcha|puri|poori|bhatura|thepla|bread|dosa|uttapam|idli|vada)\b/.test(item)) return null
  if (/\b(chai|tea|coffee|drink|beverage|juice|soda|water|lassi|mocktail|shake|cola)\b/.test(item) || /\b(drinks?|beverages?)\b/.test(group)) return null
  if (/\b(gulab jamun|jalebi|rasgulla|rasmalai|halwa|ladoo|laddu|barfi|kheer)\b/.test(item)) return null
  if (/\b(cake|pastry|brownie|muffin|dessert|sweet|mithai|kulfi|ice cream)\b/.test(item) || /\b(desserts?|sweets?)\b/.test(group)) return PHOTO.dessert
  if (/\b(burger)\b/.test(item)) return PHOTO.burger
  if (/\b(pizza)\b/.test(item)) return PHOTO.pizza
  if (/\b(pakora|pakoda|kachori|cutlet|tikki|snack)\b/.test(item)) return PHOTO.snacks
  if (/\b(salad)\b/.test(item)) return PHOTO.salad
  if (/\b(biryani|biriyani|pulao|pulav|rice)\b/.test(item)) return PHOTO.biryani
  if (/\b(curry|masala|makhani|korma|paneer|chole|rajma|kadhi|butter chicken|tadka|sabzi|sabji|bhurji)\b/.test(item)) return PHOTO.curry
  return null
}
