// Bulk catalogue actions (Stickers and Packs pages): batching, "all matching" collection, confirm copy
// and an honest result line. Pure helpers; the pages own the state and the API calls.

import { chunk } from '../api/util'
import { plural } from './format'

export type BulkAction = 'archive' | 'draft' | 'publish' | 'delete'
export type BulkTarget = 'sticker' | 'pack'

/** Ids per request: keeps URLs short and a failure's blast radius small. */
export const BULK_BATCH = 100
/** "Select all matching" never collects more than this many rows. */
export const MATCH_CAP = 2000
const MATCH_PAGE = 200
/** Publishing more than this many at once asks first (it goes live on Discover right away). */
export const PUBLISH_CONFIRM_FROM = 25

export interface BulkFailure {
  ids: string[]
  message: string
}
export interface BatchOutcome {
  /** Ids the API reports as changed (rows it skipped, e.g. taken down or hidden by RLS, are not here). */
  done: string[]
  failed: BulkFailure[]
}

/** Runs `fn` over `ids` in batches; a failed batch is recorded and the rest still run. */
export async function runBatches(
  ids: readonly string[],
  fn: (batch: string[]) => Promise<readonly string[]>,
  size: number = BULK_BATCH,
): Promise<BatchOutcome> {
  const out: BatchOutcome = { done: [], failed: [] }
  for (const batch of chunk([...new Set(ids)], size)) {
    try {
      out.done.push(...(await fn(batch)))
    } catch (e) {
      out.failed.push({ ids: batch, message: e instanceof Error ? e.message : String(e) })
    }
  }
  return out
}

/** Statuses the two tables use for each non-delete action. Stickers have no `archived`: rejected is the same idea. */
type MovingAction = Exclude<BulkAction, 'delete'>
export function statusFor(target: 'sticker', action: MovingAction): 'draft' | 'published' | 'rejected'
export function statusFor(target: 'pack', action: MovingAction): 'draft' | 'published' | 'archived'
export function statusFor(target: BulkTarget, action: MovingAction): 'draft' | 'published' | 'rejected' | 'archived' {
  if (action === 'publish') return 'published'
  if (action === 'draft') return 'draft'
  return target === 'pack' ? 'archived' : 'rejected'
}

const PAST: Record<BulkAction, string> = { archive: 'Archived', draft: 'Moved to draft', publish: 'Published', delete: 'Deleted' }
export function pastTense(action: BulkAction): string {
  return PAST[action]
}

export function needsConfirm(action: BulkAction, count: number): boolean {
  return action === 'delete' || (action === 'publish' && count > PUBLISH_CONFIRM_FROM)
}

/** The wording of the confirm step: always the count, and for delete that it cannot be undone. */
export function confirmText(target: BulkTarget, action: BulkAction, count: number): string {
  const what = plural(count, target)
  if (action === 'delete') {
    const extra = target === 'pack' ? ' Their stickers stay in the library.' : ' They also leave every pack that holds them.'
    return `Permanently delete ${what}? This cannot be undone.${extra} Taken-down ${target}s are kept as a record and skipped. To keep them, archive instead.`
  }
  if (action === 'publish') return `Publish ${what}? ${count === 1 ? 'It goes' : 'They go'} live on Discover now.`
  return `${pastTense(action)} ${what}?`
}

/** Offer "select all N matching" once the whole visible page is selected and more rows match. */
export function canOfferAllMatching(selected: number, onPage: number, total: number): boolean {
  return onPage > 0 && selected === onPage && total > onPage
}

export interface BulkReport {
  message: string
  tone: 'ok' | 'error'
}

/**
 * Result line. `sent` rows went to the API; only `outcome.done` changed. The gap is split into rows the
 * API left alone (taken down, or not visible to this account under RLS) and rows whose request failed.
 * `held` rows were never sent (a rule would have been broken) and are reported as skipped.
 */
export function bulkReport(verb: string, sent: number, outcome: BatchOutcome, held: { count: number; why: string } | null = null): BulkReport {
  const done = outcome.done.length
  const heldCount = held?.count ?? 0
  const failedRows = outcome.failed.reduce((n, f) => n + f.ids.length, 0)
  const skipped = Math.max(0, sent - done - failedRows)
  const total = sent + heldCount
  const parts = [`${verb} ${done}${done < total ? ` of ${total}` : ''}`]
  if (held && heldCount > 0) parts.push(`${heldCount} skipped: ${held.why}`)
  if (skipped > 0) parts.push(`${skipped} not changed (taken down, or not allowed for this account)`)
  if (failedRows > 0) parts.push(`${failedRows} failed: ${outcome.failed[0].message}`)
  return { message: parts.join(' · '), tone: done === total ? 'ok' : 'error' }
}

export interface Collected<T> {
  rows: T[]
  total: number
  /** More rows match than were collected (MATCH_CAP). */
  truncated: boolean
}

/** Pages through a list until every matching row (up to `cap`) is in hand. */
export async function collectAll<T extends { id: string }>(
  fetchPage: (offset: number, limit: number) => Promise<{ rows: T[]; total: number }>,
  cap: number = MATCH_CAP,
): Promise<Collected<T>> {
  const rows: T[] = []
  const seen = new Set<string>()
  let total = 0
  for (let offset = 0; offset === 0 || (offset < total && offset < cap); offset += MATCH_PAGE) {
    const page = await fetchPage(offset, Math.min(MATCH_PAGE, cap - offset))
    total = page.total
    if (!page.rows.length) break
    for (const r of page.rows) {
      if (seen.has(r.id)) continue
      seen.add(r.id)
      rows.push(r)
    }
  }
  return { rows: rows.slice(0, cap), total, truncated: total > cap }
}
