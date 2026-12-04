// "Start fresh": wipe the sticker catalogue on purpose, once, after one typed confirmation.
//
// Pure planning (what is selected, what is kept, what the counts are) and a batched, honestly-reported run
// that goes through the API. The run only ever touches `stickers` rows, their stored files, and packs that end
// up with no stickers. It never touches the `takedowns` fingerprint table (nothing here has a way to), nor
// source_images, reports or settings. Fingerprints are what stop blocked material being collected again, so
// that promise survives a wipe.

import type { PackLink, PacksApi } from '../api/packs'
import { bucketFor, type StickersApi, type StorageBucket } from '../api/stickers'
import type { Pack, Sticker, StickerStatus, Uuid } from '../api/types'
import { chunk } from '../api/util'
import { BULK_BATCH, collectAll, runBatches } from './bulk'
import { hasArchiveNote } from './bulkPublish'
import { plural } from './format'

/** What the owner sees in the counts. `archived` is a draft/held sticker stamped by the 2026-12-03 catalogue archive. */
export type WipeBucket = 'published' | 'draft' | 'held' | 'hidden' | 'archived' | 'rejected' | 'taken_down'
export const WIPE_BUCKETS: readonly WipeBucket[] = ['published', 'draft', 'held', 'hidden', 'archived', 'rejected', 'taken_down']
export const BUCKET_LABEL: Record<WipeBucket, string> = {
  published: 'Published',
  draft: 'Draft',
  held: 'Held',
  hidden: 'Hidden by reports',
  archived: 'Archived',
  rejected: 'Rejected',
  taken_down: 'Taken down',
}
/** The two statuses that carry the record of what was refused and what was reported. */
export const RECORD_BUCKETS: readonly WipeBucket[] = ['rejected', 'taken_down']

/** Never read or delete more than this in one run; a bigger catalogue is wiped over several runs. */
export const WIPE_CAP = 20_000
/** The first request deletes a single sticker, so a problem with stored files shows up after one, not a hundred. */
export const CANARY_SIZE = 1

export type WipeRow = Pick<Sticker, 'id' | 'status' | 'review_note' | 'file_path'>

/** Both default to false: Start fresh deletes everything unless the owner chooses to keep the records. */
export interface WipeScope {
  keepRejected: boolean
  keepTakenDown: boolean
}
export const FULL_SCOPE: WipeScope = { keepRejected: false, keepTakenDown: false }

export type BucketCounts = Record<WipeBucket, number>
const emptyCounts = (): BucketCounts => ({ published: 0, draft: 0, held: 0, hidden: 0, archived: 0, rejected: 0, taken_down: 0 })
export const sumCounts = (c: BucketCounts): number => WIPE_BUCKETS.reduce((n, b) => n + c[b], 0)

export function bucketOf(row: Pick<WipeRow, 'status' | 'review_note'>): WipeBucket {
  if ((row.status === 'draft' || row.status === 'held') && hasArchiveNote(row.review_note)) return 'archived'
  return row.status
}

/** The statuses a run may delete. This list is also sent with every delete, so a row that changed to a kept status is skipped. */
export function statusesToDelete(scope: WipeScope): StickerStatus[] {
  const out: StickerStatus[] = ['published', 'draft', 'held', 'hidden']
  if (!scope.keepRejected) out.push('rejected')
  if (!scope.keepTakenDown) out.push('taken_down')
  return out
}

export interface StoredFile {
  bucket: StorageBucket
  path: string
}
export const fileOf = (row: Pick<WipeRow, 'file_path'>): StoredFile => ({ bucket: bucketFor(row.file_path), path: row.file_path })

export interface WipePlan {
  /** Every row that was read, counted by what the owner sees. */
  all: BucketCounts
  /** What this scope deletes. */
  deleting: BucketCounts
  /** What this scope keeps (rejected / taken down, when the owner chose to keep them). */
  keeping: BucketCounts
  /** Rows to delete, each once. */
  selected: WipeRow[]
  statuses: StickerStatus[]
}

export function planWipe(rows: readonly WipeRow[], scope: WipeScope): WipePlan {
  const statuses = statusesToDelete(scope)
  const plan: WipePlan = { all: emptyCounts(), deleting: emptyCounts(), keeping: emptyCounts(), selected: [], statuses }
  const seen = new Set<string>()
  for (const row of rows) {
    if (seen.has(row.id)) continue
    seen.add(row.id)
    const bucket = bucketOf(row)
    plan.all[bucket]++
    if (statuses.includes(row.status)) {
      plan.deleting[bucket]++
      plan.selected.push(row)
    } else {
      plan.keeping[bucket]++
    }
  }
  return plan
}

// ------------------------------------------------------------------ packs

export interface PackLite {
  id: Uuid
  status: Pack['status']
  sticker_count: number
}
export interface PackCleanup {
  /** Packs with no stickers left: deleted. */
  remove: Uuid[]
  /** Published packs that still hold stickers but no live one: back to draft so they are not served empty. */
  unpublish: Uuid[]
  /** Taken-down packs are kept as a record even when empty. */
  keptTakenDown: number
}

/**
 * Which packs a deletion leaves pointing at nothing. `gone` is the set of stickers about to disappear (empty once
 * they are really gone). Membership comes from `links`, so a pack with a kept sticker is never removed.
 * `unpublish` relies on sticker_count, which is only meaningful after the deletion has happened.
 */
export function planPackCleanup(packs: readonly PackLite[], links: readonly PackLink[], gone: ReadonlySet<string>): PackCleanup {
  const members = new Map<string, number>()
  for (const l of links) if (!gone.has(l.sticker_id)) members.set(l.pack_id, (members.get(l.pack_id) ?? 0) + 1)
  const out: PackCleanup = { remove: [], unpublish: [], keptTakenDown: 0 }
  for (const p of packs) {
    if (p.status === 'taken_down') {
      out.keptTakenDown++
      continue
    }
    const left = members.get(p.id) ?? 0
    if (left === 0) out.remove.push(p.id)
    else if (p.status === 'published' && p.sticker_count === 0) out.unpublish.push(p.id)
  }
  return out
}

// ------------------------------------------------------------------ typed confirmation

/** The exact words the owner types. Tied to the count on screen, so it cannot be typed blind. */
export function confirmPhrase(count: number): string {
  return `delete ${plural(count, 'sticker')}`
}
export function phraseMatches(input: string, count: number): boolean {
  return count > 0 && input.trim().replace(/\s+/g, ' ').toLowerCase() === confirmPhrase(count)
}

// ------------------------------------------------------------------ reading the live catalogue

export interface Catalogue {
  rows: WipeRow[]
  total: number
  /** More stickers exist than one run reads (WIPE_CAP). */
  truncated: boolean
  /** The list changed while it was being read, so the numbers may be off: read again. */
  unsteady: boolean
}

export async function readCatalogue(api: Pick<StickersApi, 'list'>): Promise<Catalogue> {
  const all = await collectAll((offset, limit) => api.list({ sort: 'created' }, { offset, limit }), WIPE_CAP)
  return {
    rows: all.rows.map((r) => ({ id: r.id, status: r.status, review_note: r.review_note, file_path: r.file_path })),
    total: all.total,
    truncated: all.truncated,
    unsteady: !all.truncated && all.rows.length !== all.total,
  }
}

const LINK_PAGE = 1000
const LINK_CAP = 200_000

async function readLinks(api: Pick<PacksApi, 'links'>): Promise<{ links: PackLink[]; complete: boolean }> {
  const links: PackLink[] = []
  let total = 0
  for (let offset = 0; offset === 0 || (offset < total && offset < LINK_CAP); offset += LINK_PAGE) {
    const page = await api.links({ offset, limit: LINK_PAGE })
    total = page.total
    if (!page.rows.length) break
    links.push(...page.rows)
  }
  return { links, complete: links.length === total }
}

/** How many packs a wipe of `selected` would remove, from the live packs and memberships. */
export async function previewPacks(api: Pick<PacksApi, 'list' | 'links'>, selected: readonly WipeRow[]): Promise<{ remove: number; of: number } | null> {
  try {
    const packs = await collectAll((offset, limit) => api.list({}, { offset, limit }), WIPE_CAP)
    const { links, complete } = await readLinks(api)
    if (packs.truncated || !complete) return null
    return { remove: planPackCleanup(packs.rows, links, new Set(selected.map((r) => r.id))).remove.length, of: packs.rows.length }
  } catch {
    return null
  }
}

// ------------------------------------------------------------------ the run

export type StopReason = 'user' | 'failed' | 'files_not_removed'

export interface WipeResult {
  /** Rows the plan set out to delete. */
  planned: number
  /** Rows really gone. */
  deleted: number
  /** In the plan but not deleted, without an error: changed to a kept status meanwhile, or not visible to this account. */
  notDeleted: number
  /** Rows never sent because the run stopped early. */
  notAttempted: number
  stopped: StopReason | null
  /** The failing step, when stopped === 'failed'. */
  failure: { step: string; batch: number; of: number; message: string } | null
  filesRemoved: number
  /** Files of deleted rows that are still in storage. */
  filesLeft: StoredFile[]
  packs: { ran: boolean; removed: number; unpublished: number; failed: number; message: string | null }
  /** Stickers still in the catalogue afterwards, or null if it could not be read. */
  remaining: number | null
}

export interface WipeProgress {
  done: number
  total: number
  stage: 'stickers' | 'packs'
}

export interface WipeOptions {
  onProgress?: (p: WipeProgress) => void
  /** Asked before each batch; true ends the run cleanly after the current batch. */
  shouldStop?: () => boolean
  batchSize?: number
}

export type WipeApi = {
  stickers: Pick<StickersApi, 'list' | 'purge' | 'removeFiles'>
  packs: Pick<PacksApi, 'list' | 'links' | 'deleteMany' | 'setStatusMany'>
}

const messageOf = (e: unknown): string => (e instanceof Error ? e.message : String(e))
const key = (f: StoredFile): string => `${f.bucket}/${f.path}`

/** Removes files per bucket; reports what the storage answered, plus the first error if a request failed. */
async function removeFiles(api: WipeApi['stickers'], files: readonly StoredFile[]): Promise<{ removed: Set<string>; error: string | null }> {
  const removed = new Set<string>()
  let error: string | null = null
  for (const bucket of ['stickers', 'sources'] as const) {
    const paths = files.filter((f) => f.bucket === bucket).map((f) => f.path)
    for (const batch of chunk(paths, BULK_BATCH)) {
      try {
        for (const path of await api.removeFiles(bucket, batch)) removed.add(`${bucket}/${path}`)
      } catch (e) {
        error ??= messageOf(e)
      }
    }
  }
  return { removed, error }
}

/**
 * Deletes the selected stickers and their files in batches (the first batch is a single sticker), then removes the packs
 * that are left empty. Stops at the first failed batch, the first batch whose files could not be removed at all, or when
 * asked; it never reports more than it did.
 */
export async function runWipe(api: WipeApi, plan: WipePlan, opts: WipeOptions = {}): Promise<WipeResult> {
  const size = opts.batchSize ?? BULK_BATCH
  const result: WipeResult = {
    planned: plan.selected.length,
    deleted: 0,
    notDeleted: 0,
    notAttempted: 0,
    stopped: null,
    failure: null,
    filesRemoved: 0,
    filesLeft: [],
    packs: { ran: false, removed: 0, unpublished: 0, failed: 0, message: null },
    remaining: null,
  }
  const batches = [plan.selected.slice(0, CANARY_SIZE), ...chunk(plan.selected.slice(CANARY_SIZE), size)].filter((b) => b.length)
  let handled = 0
  for (const [i, batch] of batches.entries()) {
    if (opts.shouldStop?.()) {
      result.stopped = 'user'
      break
    }
    let ids: Uuid[]
    try {
      ids = await api.stickers.purge(batch.map((r) => r.id), plan.statuses)
    } catch (e) {
      result.stopped = 'failed'
      result.failure = { step: 'Deleting stickers', batch: i + 1, of: batches.length, message: messageOf(e) }
      break
    }
    handled += batch.length
    result.deleted += ids.length
    result.notDeleted += batch.length - ids.length
    const gone = new Set(ids)
    const files = batch.filter((r) => gone.has(r.id)).map(fileOf)
    const out = await removeFiles(api.stickers, files)
    const left = files.filter((f) => !out.removed.has(key(f)))
    result.filesRemoved += files.length - left.length
    result.filesLeft.push(...left)
    opts.onProgress?.({ done: handled, total: plan.selected.length, stage: 'stickers' })
    if (out.error) {
      result.stopped = 'failed'
      result.failure = { step: 'Deleting stored files', batch: i + 1, of: batches.length, message: out.error }
      break
    }
    if (files.length > 0 && left.length === files.length) {
      result.stopped = 'files_not_removed'
      break
    }
  }
  result.notAttempted = plan.selected.length - handled

  if (result.stopped === null) await cleanPacks(api.packs, result, opts)
  try {
    result.remaining = (await api.stickers.list({}, { offset: 0, limit: 1 })).total
  } catch {
    result.remaining = null
  }
  return result
}

/** Removes packs that no longer hold any sticker. Never aborts the report: a problem is recorded in the result. */
async function cleanPacks(api: WipeApi['packs'], result: WipeResult, opts: WipeOptions): Promise<void> {
  result.packs.ran = true
  try {
    const packs = await collectAll((offset, limit) => api.list({}, { offset, limit }), WIPE_CAP)
    const { links, complete } = await readLinks(api)
    if (packs.truncated || !complete) {
      result.packs.message = 'There are too many packs to check safely in one run; no pack was removed. Run Start fresh again.'
      return
    }
    const cleanup = planPackCleanup(packs.rows, links, new Set())
    const total = cleanup.remove.length + cleanup.unpublish.length
    opts.onProgress?.({ done: 0, total, stage: 'packs' })
    const removed = await runBatches(cleanup.remove, (ids) => api.deleteMany(ids))
    const unpublished = await runBatches(cleanup.unpublish, (ids) => api.setStatusMany(ids, 'draft'))
    result.packs.removed = removed.done.length
    result.packs.unpublished = unpublished.done.length
    const failures = [...removed.failed, ...unpublished.failed]
    result.packs.failed = failures.reduce((n, f) => n + f.ids.length, 0)
    if (failures.length) result.packs.message = failures[0].message
    opts.onProgress?.({ done: total, total, stage: 'packs' })
  } catch (e) {
    result.packs.message = messageOf(e)
  }
}

// ------------------------------------------------------------------ words

export const PERMANENT = 'This permanently deletes the stickers and their image files. It cannot be undone.'

/** Why rejected and taken-down rows are worth keeping, in one plain line. */
export const KEEP_RECORDS_NOTE =
  'Rejected and taken-down stickers are the record of what was refused and what was reported; deleting them removes that audit trail, and a rejected sticker can then be collected again. Keeping them is recommended.'

export interface WipeSummary {
  tone: 'ok' | 'error'
  headline: string
  lines: string[]
}

/** The final report. Success only when every planned row is gone, every file is gone and every empty pack is handled. */
export function summarize(r: WipeResult): WipeSummary {
  const lines: string[] = []
  const packsOk = r.packs.ran && r.packs.failed === 0 && !r.packs.message
  const complete = r.stopped === null && r.notDeleted === 0 && r.filesLeft.length === 0 && packsOk
  lines.push(`Stickers deleted: ${r.deleted} of ${r.planned}.`)
  lines.push(`Stored files removed: ${r.filesRemoved} of ${r.deleted}.`)
  if (r.notDeleted > 0) lines.push(`${plural(r.notDeleted, 'sticker')} could not be deleted (changed to a kept status meanwhile, or not allowed for this account). They are still in the library.`)
  if (r.filesLeft.length > 0) {
    lines.push(
      `${plural(r.filesLeft.length, 'stored file')} could not be removed and ${r.filesLeft.length === 1 ? 'is' : 'are'} still in storage, with no sticker pointing at ${r.filesLeft.length === 1 ? 'it' : 'them'}. Either they were already gone or this account is not allowed to delete files from storage.`,
    )
  }
  if (r.stopped === 'user') lines.push(`You stopped the run. ${plural(r.notAttempted, 'sticker')} ${r.notAttempted === 1 ? 'was' : 'were'} not touched. Packs were not cleaned up.`)
  if (r.stopped === 'failed' && r.failure) {
    lines.push(
      `Stopped: ${r.failure.step} failed in batch ${r.failure.batch} of ${r.failure.of} (${r.failure.message}). Batches before it are done; ${plural(r.notAttempted, 'sticker')} ${r.notAttempted === 1 ? 'was' : 'were'} not touched. Packs were not cleaned up.`,
    )
  }
  if (r.stopped === 'files_not_removed') {
    lines.push(`Stopped after the first batch whose files could not be removed, so no more stickers lose their files. ${plural(r.notAttempted, 'sticker')} ${r.notAttempted === 1 ? 'was' : 'were'} not touched. Packs were not cleaned up.`)
  }
  if (r.packs.ran) {
    lines.push(`Packs removed because they were left empty: ${r.packs.removed}${r.packs.unpublished ? `; ${plural(r.packs.unpublished, 'pack')} with no live sticker moved back to draft` : ''}.`)
    if (r.packs.failed > 0 || r.packs.message) lines.push(`Pack clean-up was not complete${r.packs.failed ? ` (${plural(r.packs.failed, 'pack')} failed)` : ''}: ${r.packs.message ?? 'unknown error'}.`)
  }
  if (r.remaining !== null) lines.push(`Stickers now in the library: ${r.remaining}.`)
  lines.push('Takedown fingerprints were not touched; blocked material stays blocked.')
  return { tone: complete ? 'ok' : 'error', headline: complete ? 'Fresh start complete.' : 'Partly done: the library is not fully cleared.', lines }
}
