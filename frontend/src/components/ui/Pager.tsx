import { useState } from 'react'

/** Shows long lists a page at a time. `usePaged(rows)` gives the rows for the current page; put <Pager p={…} /> under the list. Nothing is drawn when everything fits on one page. */
export function usePaged<T>(rows: T[], size = 25) {
  const [page, setPage] = useState(0)
  const pages = Math.max(1, Math.ceil(rows.length / size))
  const cur = Math.min(page, pages - 1)
  return { slice: rows.slice(cur * size, cur * size + size), cur, pages, total: rows.length, setPage }
}

export function Pager({ p }: { p: { cur: number; pages: number; total: number; setPage: (n: number) => void } }) {
  if (p.pages <= 1) return null
  return (
    <div className="row between" role="navigation" aria-label="Pages">
      <span className="muted">Page {p.cur + 1} of {p.pages} · {p.total} rows</span>
      <span className="row"><button type="button" className="btn small" disabled={p.cur === 0} onClick={() => p.setPage(p.cur - 1)}>Previous</button><button type="button" className="btn small" disabled={p.cur >= p.pages - 1} onClick={() => p.setPage(p.cur + 1)}>Next</button></span>
    </div>)
}
