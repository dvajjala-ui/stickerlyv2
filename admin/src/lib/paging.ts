import { useEffect } from 'react'

/** PostgREST's "range not satisfiable" (HTTP 416): the requested page starts past the last row. */
const RANGE_PAST_END = 'PGRST103'

/**
 * Where a paged list should go after a load, or null to stay. A page left empty because its rows were just
 * moved away (or a stale link) steps back to the last page that has rows; a 416 from paging past the end
 * goes back to the first page.
 */
export function pageFix(
  offset: number,
  limit: number,
  page: { rows: readonly unknown[]; total: number } | undefined,
  error: Error | null,
): number | null {
  if (offset <= 0) return null
  if (error) return (error as { code?: unknown }).code === RANGE_PAST_END ? 0 : null
  if (!page || page.rows.length > 0) return null
  return page.total > 0 ? Math.floor((page.total - 1) / limit) * limit : 0
}

/** Applies pageFix once a list has finished loading. */
export function usePageFix(
  offset: number,
  limit: number,
  list: { data: { rows: readonly unknown[]; total: number } | undefined; error: Error | null; loading: boolean },
  setOffset: (offset: number) => void,
): void {
  const next = list.loading ? null : pageFix(offset, limit, list.data, list.error)
  useEffect(() => {
    if (next !== null && next !== offset) setOffset(next)
  }, [next, offset, setOffset])
}
