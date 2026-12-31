// packs + pack_items (ordered membership).

import type { SupabaseClient } from '@supabase/supabase-js'
import { PACK_MAX, PACK_MIN } from '../lib/packRules'
import { clone, delay, demoError, demoUuid, touchPackCounts, type DemoDb } from './demo/db'
import { STICKER_SELECT, demoStickerRow } from './shared'
import type {
  Iso,
  Pack,
  PackFilter,
  PackInput,
  PackItemRow,
  PackRef,
  PackRow,
  PackStatus,
  Page,
  PageReq,
  Uuid,
} from './types'
import { afterFilter, compareRows, cursorOf, orderBy, slicePage, type OrderKey } from '../lib/keyset'
import { AUTO_PUBLISH_TYPE } from '../lib/packTabs'
import { ApiError, matchesTerms, randomSuffix, searchTerms, slugify, unwrap, unwrapCount } from './util'

/** `taken_down` goes through the take_down RPC, `hidden` is set by community reports only (restore: api.reports.restore). */
export type PublicPackRemoval = 'removed' | 'unpublished' | 'already_removed'

export type PackSettableStatus = Exclude<PackStatus, 'taken_down' | 'hidden'>

/** One membership row: which sticker sits in which pack. */
export interface PackLink {
  pack_id: Uuid
  sticker_id: Uuid
}

export type HoldingPack = Pick<Pack, 'id' | 'title' | 'status' | 'sticker_count'>

export interface PacksApi {
  list(filter: PackFilter, page: PageReq): Promise<Page<PackRow>>
  get(id: Uuid): Promise<PackRow | null>
  items(packId: Uuid): Promise<PackItemRow[]>
  /** Every pack that holds this sticker, for the question before it is removed everywhere. */
  holding(stickerId: Uuid): Promise<HoldingPack[]>
  create(input: PackInput): Promise<Pack>
  /** Saves metadata and bumps `version` so phones refresh the pack. */
  update(id: Uuid, patch: Partial<PackInput>): Promise<Pack>
  /** Replaces the ordered sticker list. Only removed/moved/new rows are written. */
  setItems(packId: Uuid, stickerIds: Uuid[]): Promise<void>
  /** Remove a member from a public pack, including for people following it. */
  removePublicSticker(packId: Uuid, stickerId: Uuid): Promise<PublicPackRemoval>
  /** publish / unpublish (draft) / archive. A taken-down pack can't be changed here. */
  setStatus(id: Uuid, status: PackSettableStatus): Promise<Pack>
  /**
   * Bulk status change. Taken-down packs are never changed; `published_at` is set on first publish. Returns the
   * ids that changed, so callers report real counts (RLS may hide some rows).
   */
  setStatusMany(ids: Uuid[], status: PackSettableStatus): Promise<Uuid[]>
  /**
   * Permanently deletes packs (their pack_items go with them; the stickers stay). Taken-down packs are kept as a
   * record. Returns the ids that were deleted.
   */
  deleteMany(ids: Uuid[]): Promise<Uuid[]>
  /** Every pack↔sticker membership in a stable order, for working out which packs a deletion would empty. */
  links(page: PageReq): Promise<Page<PackLink>>
  forSticker(stickerId: Uuid): Promise<PackRef[]>
  countSince(column: 'created_at' | 'published_at', since: Iso): Promise<number>
  countLive(): Promise<number>
  /** When StickerDock last brought out a pack by itself, whatever became of that pack; null when it never did. Packs
   * uploaded by the owner or made by users have another type, so they don't hide a stopped factory. */
  lastPublished(): Promise<Iso | null>
}

const PACK_ORDER: OrderKey[] = [{ column: 'updated_at' }, { column: 'id', asc: true }]

const PACK_COLUMNS =
  'id,slug,title,description,kind,rating,category,pack_type,series,volume,cover_sticker_id,version,sticker_count,status,published_at,created_at,updated_at'
// packs↔stickers has two paths (cover FK and pack_items), so the cover embed names its FK.
// `*`, not the list above: `film` exists only once 20261224000005 is applied.
const PACK_SELECT = `*,cover:stickers!packs_cover_sticker_id_fkey(id,file_path,kind)`
const PACK_LIST_SELECT = `${PACK_SELECT},community_reviews:creator_pack_reviews!creator_pack_reviews_pack_id_fkey(proposal_id)`

function newSlug(title: string): string {
  return `${slugify(title) || 'pack'}-${randomSuffix()}`
}

function checkItemList(ids: Uuid[]): void {
  if (new Set(ids).size !== ids.length) throw new ApiError('A sticker can only appear once in a pack')
  if (ids.length > PACK_MAX) throw new ApiError(`A pack holds at most ${PACK_MAX} stickers`)
}

// ------------------------------------------------------------------ Supabase

export function supabasePacks(sb: SupabaseClient): PacksApi {
  async function getRow(id: Uuid): Promise<PackRow | null> {
    const res = await sb.from('packs').select(PACK_SELECT).eq('id', id).maybeSingle()
    return unwrap(res, 'Load pack') as unknown as PackRow | null
  }

  return {
    async list(f, page) {
      let q = sb.from('packs').select(PACK_LIST_SELECT, { count: 'exact' })
      if (f.pack_type) q = q.eq('pack_type', f.pack_type)
      if (f.source === 'community') q = q.not('community_reviews', 'is', null)
      if (f.source === 'stickerdock') q = q.is('community_reviews', null)
      if (Array.isArray(f.status)) q = q.in('status', f.status)
      else if (f.status) q = q.eq('status', f.status)
      for (const term of searchTerms(f.q)) q = q.ilike('title', `%${term}%`)
      if (page.after) q = q.or(afterFilter(PACK_ORDER, page.after))
      const from = page.after ? 0 : page.offset
      const res = await orderBy(q, PACK_ORDER).range(from, from + page.limit - 1)
      const matched = unwrap(res, 'Load packs') as unknown as (PackRow & { community_reviews: { proposal_id: Uuid }[] })[]
      const rows = matched.map(({ community_reviews, ...pack }) => ({ ...pack, community: !!community_reviews?.length }))
      const before = page.after ? page.offset : 0
      return { rows, total: before + (res.count ?? 0), next: rows.length ? cursorOf(rows[rows.length - 1], PACK_ORDER) : undefined }
    },

    get: getRow,

    async items(packId) {
      const res = await sb
        .from('pack_items')
        .select(`sticker_id,position,added_at,sticker:stickers(${STICKER_SELECT})`)
        .eq('pack_id', packId)
        .order('position')
      return unwrap(res, 'Load pack stickers') as unknown as PackItemRow[]
    },

    async holding(stickerId) {
      const res = await sb.from('pack_items').select('pack:packs(id,title,status,sticker_count)').eq('sticker_id', stickerId)
      return (unwrap(res, 'Load its packs') as unknown as { pack: HoldingPack | null }[]).flatMap((r) => (r.pack ? [r.pack] : []))
    },

    async create(input) {
      const res = await sb.from('packs').insert({ ...input, slug: newSlug(input.title) }).select(PACK_COLUMNS).single()
      return unwrap(res, 'Create pack') as unknown as Pack
    },

    async update(id, patch) {
      const cur = unwrap(await sb.from('packs').select('version').eq('id', id).single(), 'Load pack') as { version: number }
      const res = await sb
        .from('packs')
        .update({ ...patch, version: cur.version + 1 })
        .eq('id', id)
        .select(PACK_COLUMNS)
        .single()
      return unwrap(res, 'Save pack') as unknown as Pack
    },

    async setItems(packId, ids) {
      checkItemList(ids)
      const cur = unwrap(
        await sb.from('pack_items').select('sticker_id,position').eq('pack_id', packId),
        'Load pack items',
      ) as { sticker_id: string; position: number }[]
      const wanted = new Set(ids)
      const removed = cur.filter((c) => !wanted.has(c.sticker_id)).map((c) => c.sticker_id)
      if (removed.length) {
        unwrap(await sb.from('pack_items').delete().eq('pack_id', packId).in('sticker_id', removed), 'Remove stickers')
      }
      const curPos = new Map(cur.map((c) => [c.sticker_id, c.position]))
      const changed = ids
        .map((sticker_id, position) => ({ pack_id: packId, sticker_id, position }))
        .filter((r) => curPos.get(r.sticker_id) !== r.position)
      if (changed.length) {
        unwrap(await sb.from('pack_items').upsert(changed, { onConflict: 'pack_id,sticker_id' }), 'Save sticker order')
      }
    },

    async removePublicSticker(packId, stickerId) {
      const result = await sb.rpc('remove_public_pack_sticker', { p_pack: packId, p_sticker: stickerId })
      return unwrap(result, 'Remove from public pack') as PublicPackRemoval
    },

    async setStatus(id, status) {
      const cur = unwrap(
        await sb.from('packs').select('status,published_at').eq('id', id).single(),
        'Load pack',
      ) as Pick<Pack, 'status' | 'published_at'>
      if (cur.status === 'taken_down') throw new ApiError('This pack was taken down and stays down')
      const patch: Partial<Pack> = { status }
      if (status === 'published' && !cur.published_at) patch.published_at = new Date().toISOString()
      // sticker_count is kept current by the pack_items/stickers triggers and packs_meta_version bumps the
      // version on a status change, so no pack_items re-touch here (it only added a second bump).
      unwrap(await sb.from('packs').update(patch).eq('id', id), 'Update pack status')
      const row = await getRow(id)
      if (!row) throw new ApiError('Pack disappeared')
      return row
    },

    async setStatusMany(ids, status) {
      if (!ids.length) return []
      const changed = (data: unknown) => ((data ?? []) as { id: Uuid }[]).map((r) => r.id)
      if (status !== 'published') {
        const res = await sb.from('packs').update({ status }).in('id', ids).neq('status', 'taken_down').select('id')
        return changed(unwrap(res, 'Update pack status'))
      }
      // First publish stamps published_at; packs that were published before keep theirs. The first UPDATE commits
      // before the second runs, so a freshly published pack now satisfies the second filter too and comes back in
      // both result sets — dedupe, or the caller counts each first-time publish twice ("Published 10 of 5").
      const at = new Date().toISOString()
      const first = await sb.from('packs').update({ status, published_at: at }).in('id', ids).neq('status', 'taken_down').is('published_at', null).select('id')
      const again = await sb.from('packs').update({ status }).in('id', ids).neq('status', 'taken_down').not('published_at', 'is', null).select('id')
      return [...new Set([...changed(unwrap(first, 'Update pack status')), ...changed(unwrap(again, 'Update pack status'))])]
    },

    async deleteMany(ids) {
      if (!ids.length) return []
      const res = await sb.from('packs').delete().in('id', ids).neq('status', 'taken_down').select('id')
      return ((unwrap(res, 'Delete packs') ?? []) as { id: Uuid }[]).map((r) => r.id)
    },

    async links(page) {
      const res = await sb
        .from('pack_items')
        .select('pack_id,sticker_id', { count: 'exact' })
        .order('pack_id')
        .order('sticker_id')
        .range(page.offset, page.offset + page.limit - 1)
      return { rows: unwrap(res, 'Load pack stickers') as PackLink[], total: res.count ?? 0 }
    },

    async forSticker(stickerId) {
      const res = await sb.from('pack_items').select('pack:packs(id,title,kind,rating,status)').eq('sticker_id', stickerId)
      const rows = unwrap(res, 'Load packs for sticker') as unknown as { pack: PackRef | null }[]
      return rows.map((r) => r.pack).filter((p): p is PackRef => p !== null)
    },

    async countSince(column, since) {
      const res = await sb.from('packs').select('id', { count: 'exact', head: true }).gte(column, since)
      return unwrapCount(res, 'Count packs')
    },

    async countLive() {
      const res = await sb.from('packs').select('id', { count: 'exact', head: true }).eq('status', 'published')
      return unwrapCount(res, 'Count packs')
    },

    async lastPublished() {
      const res = await sb.from('packs').select('published_at').eq('pack_type', AUTO_PUBLISH_TYPE).not('published_at', 'is', null)
        .order('published_at', { ascending: false }).limit(1)
      return (unwrap(res, 'Load the newest pack') as { published_at: Iso }[])[0]?.published_at ?? null
    },
  }
}

// ------------------------------------------------------------------ demo

function demoRow(db: DemoDb, p: Pack): PackRow {
  const cover = p.cover_sticker_id ? db.stickers.find((s) => s.id === p.cover_sticker_id) : undefined
  return { ...clone(p), cover: cover ? { id: cover.id, file_path: cover.file_path, kind: cover.kind } : null }
}

function checkPackRow(db: DemoDb, p: Pack): void {
  if (p.title.length < 1 || p.title.length > 128) throw demoError('Save pack: title must be 1–128 characters', '23514')
  const clash = db.packs.find(
    (o) => o.id !== p.id && p.series !== null && o.series === p.series && o.kind === p.kind && o.rating === p.rating && o.volume === p.volume,
  )
  if (clash) throw demoError(`Save pack: already exists (series ${p.series} volume ${p.volume})`, '23505')
}

export function demoPacks(db: DemoDb): PacksApi {
  const removalKey = (packId: Uuid, stickerId: Uuid) => packId + '/' + stickerId
  return {
    async list(f, page) {
      await delay(db)
      const terms = searchTerms(f.q)
      const communityIds = new Set(db.creatorProposals.map((proposal) => proposal.review?.pack_id))
      const rows = db.packs
        .filter(
          (p) =>
            (!f.pack_type || p.pack_type === f.pack_type) &&
            (!f.source || communityIds.has(p.id) === (f.source === 'community')) &&
            (!f.status || (Array.isArray(f.status) ? f.status.includes(p.status) : p.status === f.status)) &&
            (!terms.length || matchesTerms(p.title, terms)),
        )
        .sort(compareRows(PACK_ORDER))
      const out = slicePage(rows, PACK_ORDER, page)
      return { ...out, rows: out.rows.map((p) => ({ ...demoRow(db, p), community: communityIds.has(p.id) })) }
    },

    async get(id) {
      await delay(db)
      const p = db.packs.find((x) => x.id === id)
      return p ? demoRow(db, p) : null
    },

    async items(packId) {
      await delay(db)
      return db.packItems
        .filter((i) => i.pack_id === packId)
        .sort((a, b) => a.position - b.position)
        .flatMap((i) => {
          const s = db.stickers.find((x) => x.id === i.sticker_id)
          return s ? [{ sticker_id: i.sticker_id, position: i.position, added_at: i.added_at, sticker: demoStickerRow(db, s) }] : []
        })
    },

    async holding(stickerId) {
      await delay(db)
      return db.packs
        .filter((p) => db.packItems.some((i) => i.pack_id === p.id && i.sticker_id === stickerId))
        .map(({ id, title, status, sticker_count }) => ({ id, title, status, sticker_count }))
    },

    async create(input) {
      await delay(db)
      const at = new Date().toISOString()
      const p: Pack = {
        ...clone(input),
        id: demoUuid(),
        slug: newSlug(input.title),
        version: 1,
        sticker_count: 0,
        status: 'draft',
        published_at: null,
        created_at: at,
        updated_at: at,
      }
      checkPackRow(db, p)
      db.packs.unshift(p)
      return clone(p)
    },

    async update(id, patch) {
      await delay(db)
      const p = db.packs.find((x) => x.id === id)
      if (!p) throw demoError('Save pack: not found', 'PGRST116')
      const next: Pack = { ...p, ...clone(patch), version: p.version + 1, updated_at: new Date().toISOString() }
      checkPackRow(db, next)
      Object.assign(p, next)
      return clone(p)
    },

    async setItems(packId, ids) {
      await delay(db)
      checkItemList(ids)
      const at = new Date().toISOString()
      if (ids.some((id) => db.packItemRemovals.has(removalKey(packId, id)))) {
        throw new ApiError('This sticker was removed from this public pack')
      }
      const before = db.packItems.filter((i) => i.pack_id === packId)
      const removed = before.filter((i) => !ids.includes(i.sticker_id)).length
      let changed = 0
      db.packItems = db.packItems.filter((i) => i.pack_id !== packId || ids.includes(i.sticker_id))
      ids.forEach((sticker_id, position) => {
        const item = db.packItems.find((i) => i.pack_id === packId && i.sticker_id === sticker_id)
        if (!item) {
          db.packItems.push({ pack_id: packId, sticker_id, position, added_at: at })
          changed++
        } else if (item.position !== position) {
          item.position = position
          changed++
        }
      })
      if (removed + changed > 0) touchPackCounts(db, packId, removed + changed) // one bump per row, like the trigger
    },

    async removePublicSticker(packId, stickerId) {
      await delay(db)
      const key = removalKey(packId, stickerId)
      if (db.packItemRemovals.has(key)) return 'already_removed'
      const pack = db.packs.find((item) => item.id === packId)
      if (!pack || (pack.status !== 'published' && !(pack.status === 'hidden' && pack.published_at))) {
        throw new ApiError('This pack is not public or hidden by reports')
      }
      const index = db.packItems.findIndex((item) => item.pack_id === packId && item.sticker_id === stickerId)
      if (index < 0) throw new ApiError('This sticker is no longer in the pack')
      db.packItems.splice(index, 1)
      db.packItemRemovals.add(key)
      const remaining = db.packItems.filter((item) => item.pack_id === packId)
        .sort((a, b) => a.position - b.position)
        .map((item) => db.stickers.find((sticker) => sticker.id === item.sticker_id))
        .filter((sticker) => sticker?.status === 'published' && sticker.kind === pack.kind && sticker.rating === pack.rating)
      if (pack.cover_sticker_id === stickerId) pack.cover_sticker_id = remaining[0]?.id ?? null
      if (pack.status === 'published' && remaining.length < PACK_MIN) pack.status = 'draft'
      touchPackCounts(db, packId)
      pack.updated_at = new Date().toISOString()
      return pack.status === 'draft' ? 'unpublished' : 'removed'
    },

    async setStatus(id, status) {
      await delay(db)
      const p = db.packs.find((x) => x.id === id)
      if (!p) throw demoError('Update pack status: not found', 'PGRST116')
      if (p.status === 'taken_down') throw new ApiError('This pack was taken down and stays down')
      const changed = p.status !== status
      p.status = status
      p.updated_at = new Date().toISOString()
      if (status === 'published') p.published_at ??= p.updated_at
      if (changed) touchPackCounts(db, id) // packs_meta_version: one bump per status change
      return demoRow(db, p)
    },

    async setStatusMany(ids, status) {
      await delay(db)
      const at = new Date().toISOString()
      const changed: Uuid[] = []
      for (const p of db.packs) {
        if (!ids.includes(p.id) || p.status === 'taken_down') continue
        const moved = p.status !== status
        p.status = status
        p.updated_at = at
        if (status === 'published') p.published_at ??= at
        if (moved) touchPackCounts(db, p.id) // packs_meta_version: one bump per status change
        changed.push(p.id)
      }
      return changed
    },

    async deleteMany(ids) {
      await delay(db)
      const gone = db.packs.filter((p) => ids.includes(p.id) && p.status !== 'taken_down').map((p) => p.id)
      db.packs = db.packs.filter((p) => !gone.includes(p.id))
      db.packItems = db.packItems.filter((i) => !gone.includes(i.pack_id)) // on delete cascade
      return gone
    },

    async links(page) {
      await delay(db)
      const rows = [...db.packItems].sort((a, b) => a.pack_id.localeCompare(b.pack_id) || a.sticker_id.localeCompare(b.sticker_id))
      return { rows: rows.slice(page.offset, page.offset + page.limit).map((i) => ({ pack_id: i.pack_id, sticker_id: i.sticker_id })), total: rows.length }
    },

    async forSticker(stickerId) {
      await delay(db)
      const packIds = db.packItems.filter((i) => i.sticker_id === stickerId).map((i) => i.pack_id)
      return db.packs
        .filter((p) => packIds.includes(p.id))
        .map((p) => ({ id: p.id, title: p.title, kind: p.kind, rating: p.rating, status: p.status }))
    },

    async countSince(column, since) {
      await delay(db)
      return db.packs.filter((p) => (p[column] ?? '') >= since).length
    },

    async countLive() {
      return db.packs.filter((p) => p.status === 'published').length
    },

    async lastPublished() {
      return db.packs.flatMap((p) => (p.pack_type === AUTO_PUBLISH_TYPE && p.published_at ? [p.published_at] : [])).sort().at(-1) ?? null
    },
  }
}
