import { foodIcon } from '../lib/foodIcon'
import { foodPhoto } from '../lib/foodPhoto'

type Props = { name: string; category?: string; foodType?: string; className?: string; photo?: string | null }

export default function FoodImage({ name, category, foodType, className = '', photo }: Props) {
  const src = photo || foodPhoto(name, category)
  return (
    <span className={`food-image ${className}`} aria-hidden="true">
      <span className="food-image-fallback">{foodIcon(name, foodType)}</span>
      {src && <img src={src} alt="" loading="lazy" decoding="async" onError={(e) => { e.currentTarget.hidden = true }} />}
    </span>
  )
}
