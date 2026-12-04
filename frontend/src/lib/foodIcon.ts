/** A picture for a menu item or category, picked from its name so the menu looks lively without anyone uploading photos. The first matching word wins; the more specific words come first. */
const RULES: [RegExp, string][] = [
  [/\b(chai|tea)\b/i, '🍵'],
  [/\b(biryani|biriyani|pulao|pulav|fried rice|khichdi|khichri)\b/i, '🍛'], [/\b(dal|daal|dhal|sambar|rasam|curry|kadhi|rajma|chole|chana|paneer|masala|korma|makhani|tadka)\b/i, '🍲'],
  [/\b(roti|chapati|chapatti|phulka|naan|nan|paratha|parantha|kulcha|puri|poori|bhatura|dosa|uttapam|thepla)\b/i, '🫓'], [/\b(thali|meal|combo|lunch|tiffin)\b/i, '🍱'],
  [/\b(rice|bhat)\b/i, '🍚'], [/\b(idli|vada|medu|upma|poha)\b/i, '🥘'], [/\b(samosa|pakora|pakoda|bhaji|kachori|cutlet|tikki|fritter|starter|snack)\b/i, '🥟'],
  [/\b(tikka|kebab|kabab|tandoori|seekh|grill|bbq)\b/i, '🍢'], [/\b(chicken|murgh|wings)\b/i, '🍗'], [/\b(mutton|lamb|keema|goat|beef|pork|meat)\b/i, '🍖'], [/\b(fish|prawn|shrimp|crab|seafood|squid)\b/i, '🍤'],
  [/\b(egg|omelette|omelet|bhurji|anda)\b/i, '🍳'], [/\b(breakfast|brunch)\b/i, '🍳'], [/\b(dinner|supper)\b/i, '🍽️'],
  [/\b(pizza)\b/i, '🍕'], [/\b(burger)\b/i, '🍔'], [/\b(sandwich|sub|toast|club)\b/i, '🥪'], [/\b(fries|chips|wedges)\b/i, '🍟'], [/\b(hot dog|hotdog)\b/i, '🌭'], [/\b(wrap|roll|frankie|shawarma|taco|burrito)\b/i, '🌯'],
  [/\b(pasta|spaghetti|noodle|noodles|chowmein|chow mein|hakka|maggi|ramen)\b/i, '🍝'], [/\b(momo|momos|dumpling|dimsum|dim sum)\b/i, '🥟'], [/\b(soup|broth|shorba)\b/i, '🍜'], [/\b(salad|raita|sprout)\b/i, '🥗'],
  [/\b(ice cream|icecream|kulfi|sundae|gelato|falooda)\b/i, '🍨'], [/\b(cake|pastry|brownie|muffin|cupcake)\b/i, '🍰'], [/\b(gulab jamun|jalebi|halwa|ladoo|laddu|barfi|rasgulla|rasmalai|sweet|mithai|kheer|payasam|dessert)\b/i, '🍮'],
  [/\b(coffee|cappuccino|latte|espresso|mocha|cold coffee)\b/i, '☕'], [/\b(lassi|buttermilk|chaas|milk|shake|milkshake|smoothie)\b/i, '🥛'],
  [/\b(juice|lemonade|nimbu|mojito|mocktail|sharbat|jaljeera|soda|cola|coke|pepsi|sprite|drink|beverage|water)\b/i, '🥤'], [/\b(beer|lager)\b/i, '🍺'], [/\b(wine|whisky|whiskey|vodka|rum|gin|cocktail|bar)\b/i, '🍷'],
  [/\b(papad|papadum|pickle|achar|chutney|sauce|dip)\b/i, '🥒'], [/\b(fruit|mango|banana|apple)\b/i, '🍎'], [/\b(bread|bun|pav|garlic bread)\b/i, '🍞'], [/\b(cheese)\b/i, '🧀'], [/\b(popcorn)\b/i, '🍿'],
]
/** foodType is the menu's own VEG / NON_VEG / EGG marking, used only when no word in the name matches. */
export function foodIcon(name: string, foodType?: string): string {
  for (const [re, icon] of RULES) if (re.test(name)) return icon
  return foodType === 'NON_VEG' ? '🍗' : foodType === 'EGG' ? '🥚' : foodType === 'VEG' ? '🥗' : '🍽️'
}
