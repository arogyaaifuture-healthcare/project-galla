import { useEffect, useState } from 'react'
import { api } from '../../lib/api'
import { REVIEWS, type Review } from './landingContent'

type Public = { restaurant: string; rating: number; message: string }

/** The reviews for the home page: real ones that restaurants allowed and the Galla team approved. Until there is at least one, the labelled sample reviews stay so the section is not empty. */
export function usePublicReviews(): Review[] {
  const [real, setReal] = useState<Review[]>([])
  useEffect(() => {
    let live = true
    api<Public[]>('/public/reviews').then((l) => {
      if (live && Array.isArray(l)) setReal(l.filter((x) => x && x.message).map((x) => ({ name: x.restaurant, role: 'Galla customer', quote: x.message, stars: x.rating })))
    }).catch(() => undefined)
    return () => { live = false }
  }, [])
  return real.length > 0 ? real : REVIEWS
}
