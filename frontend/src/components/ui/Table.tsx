import { useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { EmptyState, ErrorState, Skeleton } from './Display'

export type Column<T> = { key: string; header: string; render: (row: T) => ReactNode; sortValue?: (row: T) => string | number; numeric?: boolean }

/** Data grid: sticky header, sortable columns, built-in loading/empty/error states, pagination footer, keyboard-reachable sort buttons and rows. */
export function Table<T>({ columns, rows, rowKey, loading = false, error, onRetry, emptyMessage = 'Nothing here yet', pageSize = 20, onRowOpen }: {
  columns: Column<T>[]; rows: T[]; rowKey: (r: T) => string; loading?: boolean; error?: string; onRetry?: () => void
  emptyMessage?: string; pageSize?: number; onRowOpen?: (r: T) => void
}) {
  const [sort, setSort] = useState<{ key: string; dir: 1 | -1 } | null>(null)
  const [page, setPage] = useState(0)
  const sorted = useMemo(() => {
    const col = columns.find((c) => c.key === sort?.key)
    if (!col?.sortValue || !sort) return rows
    const v = col.sortValue
    return [...rows].sort((a, b) => (v(a) < v(b) ? -1 : v(a) > v(b) ? 1 : 0) * sort.dir)
  }, [rows, columns, sort])
  const pages = Math.max(1, Math.ceil(sorted.length / pageSize))
  const cur = Math.min(page, pages - 1)
  const slice = sorted.slice(cur * pageSize, cur * pageSize + pageSize)

  if (error) return <ErrorState message={error} onRetry={onRetry} />
  if (loading) return <div aria-busy="true" aria-label="Loading" style={{ display: 'grid', gap: 8 }}>{[0, 1, 2, 3].map((i) => <Skeleton key={i} height={36} />)}</div>
  if (!rows.length) return <EmptyState message={emptyMessage} />
  return (
    <div>
      <div className="ui-table-wrap">
        <table className="ui-table">
          <thead><tr>{columns.map((c) => (
            <th key={c.key} scope="col" className={c.numeric ? 'num' : undefined} aria-sort={sort?.key === c.key ? (sort.dir === 1 ? 'ascending' : 'descending') : undefined}>
              {c.sortValue ? <button onClick={() => setSort(sort?.key === c.key ? { key: c.key, dir: sort.dir === 1 ? -1 : 1 } : { key: c.key, dir: 1 })}>{c.header}</button> : c.header}
            </th>))}</tr></thead>
          <tbody>{slice.map((r) => (
            <tr key={rowKey(r)} tabIndex={onRowOpen ? 0 : undefined} onClick={() => onRowOpen?.(r)} onKeyDown={(e) => { if (onRowOpen && e.key === 'Enter') onRowOpen(r) }}>
              {columns.map((c) => <td key={c.key} className={c.numeric ? 'num' : undefined}>{c.render(r)}</td>)}
            </tr>))}</tbody>
        </table>
      </div>
      <div className="inline" style={{ justifyContent: 'space-between', marginTop: 8 }}>
        <span className="muted">Page {cur + 1} of {pages} · {sorted.length} rows</span>
        <span className="inline">
          <button className="btn" disabled={cur === 0} onClick={() => setPage(cur - 1)}>Previous</button>
          <button className="btn" disabled={cur >= pages - 1} onClick={() => setPage(cur + 1)}>Next</button>
        </span>
      </div>
    </div>
  )
}
