/** How to reach Galla. The one place these values live: the home page and anything else that shows them read from here. */
const PHONE_DIGITS = '919258226632'
export const CONTACT = {
  phoneDisplay: '+91 92582 26632',
  phoneHref: `tel:+${PHONE_DIGITS}`,
  whatsappHref: `https://wa.me/${PHONE_DIGITS}?text=${encodeURIComponent('Hi Galla, I would like to know more about using Galla for my restaurant.')}`,
  email: 'support@galla.org.in',
  emailHref: 'mailto:support@galla.org.in?subject=' + encodeURIComponent('Galla for my restaurant'),
} as const
