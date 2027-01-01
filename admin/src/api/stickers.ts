// stickers (+ the public `stickers` storage bucket).

import type { SupabaseClient } from '@supabase/supabase-js'
import { sha256Hex } from '../lib/sha256'
import { isPrivateClip } from '../lib/stickerRules'
import { delay, demoError, demoUuid, touchPackCounts, type DemoDb } from './demo/db'
import { STICKER_SELECT, demoStickerRow, refreshPackCounts, refreshPackCountsDemo } from './shared'
import {
  STICKER_DETAILS,
  HELD_DECISION_STATUS,
  type HeldDecision,
  type HeldReviewOutcome,
  type Sender,
  type Iso,
  type Page,
  type PageReq,
  type Sticker,
  type StickerFilter,
  type StickerPatch,
  type StickerRow,
  type StickerStatus,
  type Uuid,
} from './types'
import { CAPTIONED_RECIPES, captionBy, stickerWords } from '../lib/reasons'
import { afterFilter, compareRows, cursorOf, orderBy, slicePage, type OrderKey } from '../lib/keyset'
import { chunk, friendlyMessage, matchesTerms, searchTerms, unwrap, unwrapCount } from './util'

/**
 * Statuses an admin can set directly. `taken_down` goes through the take_down RPC only,
 * `held` is set by the worker's quality gate only, and `hidden` by community reports only (restore: api.reports.restore).
 */
export type StickerSettableStatus = Exclude<StickerStatus, 'taken_down' | 'held' | 'hidden'>

/** The two storage buckets a sticker's file can live in: published art, or a private clip still waiting for review. */
export type StorageBucket = 'stickers' | 'sources'

/** Where a sticker row's file lives. Private clips are in the `sources` bucket, everything else in `stickers`. */
export function bucketFor(filePath: string): StorageBucket {
  return isPrivateClip(filePath) ? 'sources' : 'stickers'
}

export interface StickersApi {
  list(filter: StickerFilter, page: PageReq): Promise<Page<StickerRow>>
  get(id: Uuid): Promise<StickerRow | null>
  byIds(ids: Uuid[]): Promise<StickerRow[]>
  bySource(sourceId: Uuid): Promise<StickerRow[]>
  update(id: Uuid, patch: StickerPatch): Promise<StickerRow>
  approveClip(sticker: Pick<StickerRow, 'id' | 'status' | 'file_path' | 'sha256' | 'updated_at' | 'review_note'>): Promise<void>
  /**
   * Bulk status change; rows that are taken_down are never changed. Returns the ids that did change, so
   * callers report real counts. Pack counts/versions follow from migration 000002's stickers_status_recount.
   */
  setStatus(ids: Uuid[], status: StickerSettableStatus): Promise<Uuid[]>
  /**
   * Permanently deletes stickers (they leave every pack that holds them; the packs recount). Taken-down rows are
   * kept as a moderation record and never deleted. Returns the ids that were deleted, so callers report real counts.
   * Storage files are left in place.
   */
  deleteMany(ids: Uuid[]): Promise<Uuid[]>
  /**
   * Permanently deletes stickers for "Start fresh". Unlike deleteMany it can delete taken-down rows, but only when
   * `taken_down` is listed in `statuses`; a row whose status is not listed (it changed since it was read, or the
   * owner chose to keep that status) is left alone. Never touches the `takedowns` fingerprints table. Returns the
   * ids that were deleted. Storage files are removed separately (removeFiles).
   */
  purge(ids: Uuid[], statuses: StickerStatus[]): Promise<Uuid[]>
  /**
   * Removes stored files and returns the paths that really were removed. A path missing from the answer was not
   * removed: it was already gone, or this account is not allowed to delete it (storage policies hide the object
   * instead of raising an error), so callers compare and report the difference.
   */
  removeFiles(bucket: StorageBucket, paths: string[]): Promise<string[]>
  /**
   * Publish (approve) or reject held stickers, which only exist on older rows. Only rows that are still `held` change, so a sticker
   * changed elsewhere in the meantime is reported, never overwritten. Request failures are reported
   * per batch in the outcome instead of thrown, so one bad batch never hides the others' results.
   */
  reviewHeld(ids: Uuid[], decision: HeldDecision): Promise<HeldReviewOutcome>
  /** Who sent in this sticker. `on` stops them from sending more, or lets them again; without it nothing changes. */
  sender(id: Uuid, on?: boolean): Promise<Sender>
  publicUrl(filePath: string): string
  countSince(column: 'created_at' | 'published_at', since: Iso): Promise<number>
}

const MAX_IN = 200
/** settings.film.min_confidence as shipped: from here a film the reader named counts. */
const FILM_SURE = 0.8
const clipChanged = () => new Error('This clip changed elsewhere. Reopen and review the latest draft.')

function checkClipDraft(sticker: Parameters<StickersApi['approveClip']>[0]) {
  if (sticker.status !== 'draft' || !isPrivateClip(sticker.file_path)) throw clipChanged()
}

function clipReviewed(note: string | null): string {
  return [...(note?.split(',').filter((reason) => reason && reason !== 'clip_review_required') ?? []), 'clip_reviewed'].join(',')
}
/** Ids per held-review request: keeps the URL short and a failure's blast radius small. */
export const HELD_REVIEW_BATCH = 50

// ------------------------------------------------------------------ Supabase

export function supabaseStickers(sb: SupabaseClient): StickersApi {
  return {
    async list(f, page) {
      let q = sb.from('stickers').select(STICKER_SELECT, { count: 'exact' })
      if (Array.isArray(f.status)) q = q.in('status', f.status)
      else if (f.status) q = q.eq('status', f.status)
      if (f.category) q = q.eq('category', f.category)
      if (f.rating) q = q.eq('rating', f.rating)
      if (f.kind) q = q.eq('kind', f.kind)
      if (f.recipe) q = q.eq('recipe', f.recipe)
      if (f.origin) q = q.eq('origin', f.origin)
      if (f.excludeRecipe) q = q.neq('recipe', f.excludeRecipe)
      if (f.captionBy) q = q.eq('quality_signals->>caption_by', f.captionBy)
      // The twin of lib/reasons stickerWords, in PostgREST terms.
      const captioned = `(${CAPTIONED_RECIPES.join(',')})`
      if (f.words === 'ours') {
        q = q.or(`quality_signals->>caption_form.not.is.null,quality_signals->>caption_by.not.is.null,and(caption.not.is.null,recipe.in.${captioned}),and(caption.not.is.null,recipe.eq.motion,ai_generated.is.true)`)
      } else if (f.words) {
        q = q.is('quality_signals->>caption_form', null).is('quality_signals->>caption_by', null)
        if (f.words === 'none') q = q.is('caption', null)
        else q = q.not('caption', 'is', null).not('recipe', 'in', captioned).or('recipe.neq.motion,ai_generated.is.false')
      }
      if (f.excludeIds?.length) q = q.not('id', 'in', `(${f.excludeIds.slice(0, MAX_IN).join(',')})`)
      for (const key of STICKER_DETAILS) for (const term of searchTerms(f.details?.[key])) q = q.ilike(key, `%${term}%`)
      if (f.filmSure === 'none') q = q.is('film', null)
      else if (f.filmSure) q = q.not('film', 'is', null)
      if (f.filmSure === 'sure') q = q.or(`film_confidence.is.null,film_confidence.gte.${FILM_SURE}`)
      if (f.filmSure === 'unsure') q = q.lt('film_confidence', FILM_SURE)
      for (const term of searchTerms(f.q)) q = q.ilike('search_text', `%${term}%`)
      const keys = stickerOrder(f.sort)
      if (page.after) q = q.or(afterFilter(keys, page.after))
      const from = page.after ? 0 : page.offset
      const res = await orderBy(q, keys).range(from, from + page.limit - 1)
      const rows = unwrap(res, 'Load stickers') as unknown as StickerRow[]
      const before = page.after ? page.offset : 0
      return { rows, total: before + (res.count ?? 0), next: rows.length ? cursorOf(rows[rows.length - 1], keys) : undefined }
    },

    async sender(id, on) {
      const res = await sb.rpc('block_sender', { p_sticker: id, p_on: on ?? null, p_note: null }).single()
      return unwrap(res, on === undefined ? 'Find the sender' : 'Change the sender') as Sender
    },

    async get(id) {
      const res = await sb.from('stickers').select(STICKER_SELECT).eq('id', id).maybeSingle()
      return unwrap(res, 'Load sticker') as unknown as StickerRow | null
    },

    async byIds(ids) {
      if (!ids.length) return []
      const res = await sb.from('stickers').select(STICKER_SELECT).in('id', ids.slice(0, MAX_IN))
      return unwrap(res, 'Load stickers') as unknown as StickerRow[]
    },

    async bySource(sourceId) {
      const res = await sb
        .from('stickers')
        .select(STICKER_SELECT)
        .eq('source_id', sourceId)
        .order('created_at', { ascending: false })
      return unwrap(res, 'Load stickers') as unknown as StickerRow[]
    },

    async update(id, patch) {
      const res = await sb.from('stickers').update(patch).eq('id', id).select(STICKER_SELECT).single()
      const row = unwrap(res, 'Save sticker') as unknown as StickerRow
      await refreshPackCounts(sb, [id]) // bumps the version of packs holding it, so phones re-sync metadata
      return row
    },

    async approveClip(sticker) {
      checkClipDraft(sticker)
      const { id, file_path, sha256, updated_at } = sticker
      const blob = unwrap(await sb.storage.from('sources').download(file_path), 'Read reviewed clip')
      if (!blob || (await sha256Hex(blob)) !== sha256) throw new Error('Clip failed its integrity check. Reload the draft.')
      const publishedPath = `reviewed-clip/${crypto.randomUUID()}.webp`
      const publicBucket = sb.storage.from('stickers')
      unwrap(await publicBucket.upload(publishedPath, blob, { contentType: 'image/webp', cacheControl: '3600', upsert: false }), 'Upload reviewed clip')
      try {
        const update = await sb.from('stickers').update({ file_path: publishedPath, status: 'published', review_note: clipReviewed(sticker.review_note) })
          .eq('id', id).eq('status', 'draft').eq('file_path', file_path).eq('updated_at', updated_at).select('id').maybeSingle()
        if (!unwrap(update, 'Publish reviewed clip')) throw clipChanged()
      } catch (error) {
        // If the response was lost after the update succeeded, keep the live copy.
        const current = unwrap(await sb.from('stickers').select('file_path').eq('id', id).maybeSingle(), 'Check clip publication') as Pick<Sticker, 'file_path'> | null
        if (current?.file_path === publishedPath) return
        unwrap(await publicBucket.remove([publishedPath]), 'Clean up unreferenced clip')
        throw error
      }
    },

    async setStatus(ids, status) {
      if (!ids.length) return []
      // No pack_items re-touch: the stickers_status_recount trigger already recounts and bumps each pack.
      const res = await sb.from('stickers').update({ status }).in('id', ids).neq('status', 'taken_down').select('id')
      return ((unwrap(res, 'Update stickers') ?? []) as { id: Uuid }[]).map((r) => r.id)
    },

    async deleteMany(ids) {
      if (!ids.length) return []
      const res = await sb.from('stickers').delete().in('id', ids).neq('status', 'taken_down').select('id')
      return ((unwrap(res, 'Delete stickers') ?? []) as { id: Uuid }[]).map((r) => r.id)
    },

    async purge(ids, statuses) {
      if (!ids.length || !statuses.length) return []
      const res = await sb.from('stickers').delete().in('id', ids).in('status', statuses).select('id')
      return ((unwrap(res, 'Delete stickers') ?? []) as { id: Uuid }[]).map((r) => r.id)
    },

    async removeFiles(bucket, paths) {
      if (!paths.length) return []
      const res = await sb.storage.from(bucket).remove(paths)
      return (unwrap(res, 'Delete stored files') ?? []).map((f) => f.name)
    },

    async reviewHeld(ids, decision) {
      // published_at is filled by the stickers_search trigger on first publish, as with setStatus.
      // No pack refresh: held stickers are never in packs (compose skips them), and migration 000002's
      // stickers_status_recount trigger recounts any pack that does hold one.
      const status = HELD_DECISION_STATUS[decision]
      const what = decision === 'approve' ? 'Publish held stickers' : 'Reject held stickers'
      const out: HeldReviewOutcome = { done: [], notHeld: [], failed: [] }
      for (const batch of chunk([...new Set(ids)], HELD_REVIEW_BATCH)) {
        const res = await sb.from('stickers').update({ status }).in('id', batch).eq('status', 'held').select('id')
        if (res.error) {
          out.failed.push({ ids: batch, message: friendlyMessage(res.error, what) })
          continue
        }
        const changed = new Set(((res.data ?? []) as { id: Uuid }[]).map((r) => r.id))
        for (const id of batch) (changed.has(id) ? out.done : out.notHeld).push(id)
      }
      return out
    },

    publicUrl(filePath) {
      if (isPrivateClip(filePath)) return ''
      return sb.storage.from('stickers').getPublicUrl(filePath).data.publicUrl
    },

    async countSince(column, since) {
      const res = await sb.from('stickers').select('id', { count: 'exact', head: true }).gte(column, since)
      return unwrapCount(res, 'Count stickers')
    },
  }
}

// ------------------------------------------------------------------ demo

export function stickerSearchText(s: Sticker): string {
  return [s.caption, s.description, s.tags.join(' '), s.emojis.join(' '), s.category, ...STICKER_DETAILS.map((key) => s[key])]
    .filter(Boolean).join(' ')
}

/** The demo equivalent of the film and detail filters in supabaseStickers.list. */
function detailsMatch(s: Sticker, f: StickerFilter): boolean {
  if (STICKER_DETAILS.some((key) => !matchesTerms(s[key] ?? '', searchTerms(f.details?.[key])))) return false
  if (!f.filmSure) return true
  if (!s.film) return f.filmSure === 'none'
  return f.filmSure === ((s.film_confidence ?? 1) >= FILM_SURE ? 'sure' : 'unsure')
}

/** The sort key (empty last), then newest first, then the id so that two rows never tie. */
function stickerOrder(sort: StickerFilter['sort']): OrderKey[] {
  const first: OrderKey[] = sort === 'published' ? [{ column: 'published_at', nullable: true }]
    : sort === 'rank' ? [{ column: 'rank', nullable: true }]
    : sort === 'quality' ? [{ column: 'quality', nullable: true }]
    : sort === 'size' ? [{ column: 'bytes' }]
    : sort === 'score' ? [{ column: 'quality_score', asc: true, nullable: true }] // the gate score sorts lowest first
    : []
  return [...first, { column: 'created_at' }, { column: 'id', asc: true }]
}

function applyStatus(s: Sticker, status: StickerStatus, at: Iso): void {
  s.status = status
  s.updated_at = at
  if (status === 'published' && !s.published_at) s.published_at = at // mirrors sticker_search_text()
}

export function demoStickers(db: DemoDb): StickersApi {
  return {
    async list(f, page) {
      await delay(db)
      const terms = searchTerms(f.q)
      const keys = stickerOrder(f.sort)
      const rows = db.stickers.filter(
          (s) =>
            (!f.status || (Array.isArray(f.status) ? f.status.includes(s.status) : s.status === f.status)) &&
            (!f.category || s.category === f.category) &&
            (!f.rating || s.rating === f.rating) &&
            (!f.kind || s.kind === f.kind) &&
            (!f.recipe || s.recipe === f.recipe) &&
            (!f.origin || s.origin === f.origin) &&
            s.recipe !== f.excludeRecipe &&
            (!f.captionBy || captionBy(s.quality_signals) === f.captionBy) &&
            (!f.words || stickerWords(s) === f.words) &&
            !f.excludeIds?.includes(s.id) &&
            detailsMatch(s, f) &&
            (!terms.length || matchesTerms(stickerSearchText(s), terms)),
        )
        .sort(compareRows(keys))
      const out = slicePage(rows, keys, page)
      return { ...out, rows: out.rows.map((s) => demoStickerRow(db, s)) }
    },

    async sender(id, on) {
      await delay(db)
      const s = db.stickers.find((x) => x.id === id)
      const name = s?.origin === 'person' ? db.sources.find((x) => x.id === s.source_id)?.author : null
      if (!name) throw demoError('Find the sender: nobody sent this in', 'P0001')
      if (on === true) db.blockedSenders.add(name)
      if (on === false) db.blockedSenders.delete(name)
      return { pseudonym: name, blocked: db.blockedSenders.has(name) }
    },

    async get(id) {
      await delay(db)
      const s = db.stickers.find((x) => x.id === id)
      return s ? demoStickerRow(db, s) : null
    },

    async byIds(ids) {
      await delay(db)
      return db.stickers.filter((s) => ids.includes(s.id)).map((s) => demoStickerRow(db, s))
    },

    async bySource(sourceId) {
      await delay(db)
      return db.stickers.filter((s) => s.source_id === sourceId).sort(compareRows(stickerOrder('created'))).map((s) => demoStickerRow(db, s))
    },

    async update(id, patch) {
      await delay(db)
      const s = db.stickers.find((x) => x.id === id)
      if (!s) throw demoError('Save sticker: not found', 'PGRST116')
      if (patch.emojis && patch.emojis.length > 3) {
        throw demoError('Save sticker: a database rule rejected it (stickers_emojis_check)', '23514')
      }
      Object.assign(s, structuredClone(patch), { updated_at: new Date().toISOString() })
      refreshPackCountsDemo(db, [id])
      return demoStickerRow(db, s)
    },

    async approveClip(sticker) {
      checkClipDraft(sticker)
      await delay(db)
      const current = db.stickers.find((s) => s.id === sticker.id)
      if (!current || current.status !== 'draft' || current.file_path !== sticker.file_path || current.updated_at !== sticker.updated_at) throw clipChanged()
      const art = db.objects.get(`sources/${sticker.file_path}`)
      if (!art) throw demoError('Read reviewed clip: file not found', '404')
      const path = `reviewed-clip/${demoUuid()}.webp`
      db.objects.set(`stickers/${path}`, art)
      current.file_path = path
      current.review_note = clipReviewed(current.review_note)
      applyStatus(current, 'published', new Date().toISOString())
      refreshPackCountsDemo(db, [current.id])
    },

    async setStatus(ids, status) {
      await delay(db)
      if (status === 'published' && db.stickers.some((s) => s.status !== 'taken_down' && ids.includes(s.id) && isPrivateClip(s.file_path))) {
        throw demoError('Update stickers: private clips must be reviewed', '23514')
      }
      const at = new Date().toISOString()
      const changed: Uuid[] = []
      for (const s of db.stickers) {
        if (!ids.includes(s.id) || s.status === 'taken_down') continue
        applyStatus(s, status, at)
        changed.push(s.id)
      }
      refreshPackCountsDemo(db, changed) // mirrors stickers_status_recount
      return changed
    },

    async deleteMany(ids) {
      await delay(db)
      const gone = db.stickers.filter((s) => ids.includes(s.id) && s.status !== 'taken_down').map((s) => s.id)
      const packIds = new Set(db.packItems.filter((i) => gone.includes(i.sticker_id)).map((i) => i.pack_id))
      db.stickers = db.stickers.filter((s) => !gone.includes(s.id))
      db.packItems = db.packItems.filter((i) => !gone.includes(i.sticker_id))
      for (const p of db.packs) if (p.cover_sticker_id && gone.includes(p.cover_sticker_id)) p.cover_sticker_id = null // on delete set null
      for (const id of packIds) touchPackCounts(db, id) // mirrors the pack_items trigger
      return gone
    },

    async purge(ids, statuses) {
      await delay(db)
      const gone = db.stickers.filter((s) => ids.includes(s.id) && statuses.includes(s.status)).map((s) => s.id)
      const packIds = new Set(db.packItems.filter((i) => gone.includes(i.sticker_id)).map((i) => i.pack_id))
      db.stickers = db.stickers.filter((s) => !gone.includes(s.id))
      db.packItems = db.packItems.filter((i) => !gone.includes(i.sticker_id))
      for (const p of db.packs) if (p.cover_sticker_id && gone.includes(p.cover_sticker_id)) p.cover_sticker_id = null // on delete set null
      for (const id of packIds) touchPackCounts(db, id) // mirrors the pack_items trigger
      return gone
    },

    async removeFiles(bucket, paths) {
      await delay(db)
      return paths.filter((path) => db.objects.delete(`${bucket}/${path}`))
    },

    async reviewHeld(ids, decision) {
      await delay(db)
      const at = new Date().toISOString()
      const out: HeldReviewOutcome = { done: [], notHeld: [], failed: [] }
      for (const id of new Set(ids)) {
        const s = db.stickers.find((x) => x.id === id)
        if (s?.status !== 'held') {
          out.notHeld.push(id)
          continue
        }
        applyStatus(s, HELD_DECISION_STATUS[decision], at)
        out.done.push(id)
      }
      refreshPackCountsDemo(db, out.done) // mirrors stickers_status_recount
      return out
    },

    publicUrl(filePath) {
      if (isPrivateClip(filePath)) return ''
      return db.objects.get(`stickers/${filePath}`) ?? ''
    },

    async countSince(column, since) {
      await delay(db)
      return db.stickers.filter((s) => (s[column] ?? '') >= since).length
    },
  }
}
