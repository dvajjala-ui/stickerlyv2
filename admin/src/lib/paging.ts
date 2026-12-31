import { useEffect } from 'react'
import type { Page, PageReq } from '../api/types'
import type { Cursor } from './keyset'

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

/** Where each page of each list starts. Kept while the admin is open, so Prev and coming back from a pack work too. */
const starts = new Map<string, Cursor>()

/**
 * One page of a list that new rows arrive in: it starts after the last row of the page before, so nothing repeats or
 * is skipped. The first page always reads from the top. A page reached some other way (a reload, a shared link)
 * counts rows as before. `list` names the list with its filter and sort.
 */
export async function keptPage<T>(list: string, offset: number, limit: number, load: (req: PageReq) => Promise<Page<T>>): Promise<Page<T>> {
  const at = (n: number) => `${list}\n${limit}\n${n}`
  const page = await load({ offset, limit, after: offset > 0 ? starts.get(at(offset)) : undefined })
  if (page.next) starts.set(at(offset + limit), page.next)
  return page
}
