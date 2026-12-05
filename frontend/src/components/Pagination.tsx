type Props = {
  page: number
  pageSize: number
  totalItems: number
  label: string
  onPageChange: (page: number) => void
}

export default function Pagination({ page, pageSize, totalItems, label, onPageChange }: Props) {
  const pageCount = Math.ceil(totalItems / pageSize)
  if (totalItems === 0) return null

  const firstPage = Math.max(1, Math.min(page - 2, pageCount - 4))
  const lastPage = Math.min(pageCount, firstPage + 4)
  const firstItem = (page - 1) * pageSize + 1
  const lastItem = Math.min(page * pageSize, totalItems)

  return (
    <nav className="pagination" aria-label={`${label} pagination`}>
      <span className="pagination-summary">Showing {firstItem}–{lastItem} of {totalItems}</span>
      <div className="pagination-pages">
        <button type="button" aria-label="Previous page" disabled={page === 1} onClick={() => onPageChange(page - 1)}>Previous</button>
        {Array.from({ length: lastPage - firstPage + 1 }, (_, index) => {
          const number = firstPage + index
          return <button key={number} type="button" aria-label={`Page ${number}`} aria-current={page === number ? 'page' : undefined} onClick={() => onPageChange(number)}>{number}</button>
        })}
        <button type="button" aria-label="Next page" disabled={page === pageCount} onClick={() => onPageChange(page + 1)}>Next</button>
      </div>
    </nav>
  )
}
