/** Bill and screen strings. A missing key falls back to English, so a half-translated language never shows a blank. */
export type Lang = 'en' | 'hi'
const STR: Record<Lang, Record<string, string>> = {
  en: { item: 'Item', qty: 'Qty', amount: 'Amount', subtotal: 'Subtotal', discount: 'Discount', serviceCharge: 'Service charge', roundOff: 'Round off', total: 'Total', bill: 'Bill', order: 'Order', guest: 'Guest', phone: 'Phone',
    pricesInclude: 'Prices include tax.', taxAdded: 'Tax is added to the prices.', thanks: 'Thank you, visit again!', hsn: 'HSN', TAX_INVOICE: 'Tax Invoice', BILL_OF_SUPPLY: 'Bill of Supply', INVOICE: 'Invoice', BILL: 'Bill' },
  hi: { item: 'वस्तु', qty: 'मात्रा', amount: 'राशि', subtotal: 'उप-योग', discount: 'छूट', serviceCharge: 'सेवा शुल्क', roundOff: 'पूर्णांकन', total: 'कुल', bill: 'बिल', order: 'ऑर्डर', guest: 'अतिथि', phone: 'फ़ोन',
    pricesInclude: 'कीमतों में कर शामिल है।', taxAdded: 'कर कीमतों में जोड़ा गया है।', thanks: 'धन्यवाद, फिर पधारें!', hsn: 'एचएसएन', TAX_INVOICE: 'कर चालान', BILL_OF_SUPPLY: 'आपूर्ति बिल', INVOICE: 'चालान', BILL: 'बिल' },
}
export const t = (lang: string | undefined, key: string): string => STR[(lang === 'hi' ? 'hi' : 'en')][key] ?? STR.en[key] ?? key
