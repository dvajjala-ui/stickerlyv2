// source_images (+ the private `sources` storage bucket).

import type { SupabaseClient } from '@supabase/supabase-js'
import { isStorageConflict, sourceObjectPath, type PreparedUpload } from '../lib/media'
import { facetsMatch, facetWord, sourceFormat, sourceSearchText } from '../lib/sourceCatalog'
import { clone, delay, demoError, demoUuid, type DemoDb } from './demo/db'
import {
  SOURCE_COLUMNS,
  SOURCE_LIST_COLUMNS,
  SOURCE_STATUSES,
  WAITING_STATUSES,
  type Iso,
  type Page,
  type PageReq,
  type SavedSourceCollection,
  type SourceFilter,
  type SourceImage,
  type SourceIntakeRecord,
  type SourceOutcome,
  type SourceStatus,
  type SourceSummary,
  type TriState,
  type UploadOutcome,
  type Uuid,
} from './types'
import { afterFilter, compareRows, cursorOf, orderBy, slicePage, type OrderKey } from '../lib/keyset'
import { ApiError, chunk, matchesTerms, searchTerms, unwrap, unwrapCount } from './util'

export type SourceAction = 'reject' | 'reanalyze'

export interface SourcesApi {
  list(filter: SourceFilter, page: PageReq): Promise<Page<SourceSummary>>
  get(id: Uuid): Promise<SourceImage | null>
  /** Signed (private bucket) URLs keyed by storage path. Cached until shortly before expiry. */
  signedUrls(paths: string[]): Promise<Record<string, string>>
  /**
   * reject → status rejected; reanalyze → status screened with attempts reset. Never touches taken_down rows,
   * nor rows the worker holds a live lease on (it would write its result over the admin's change). Returns the
   * ids that changed, so callers can say which were skipped.
   */
  apply(ids: Uuid[], action: SourceAction): Promise<Uuid[]>
  upload(file: PreparedUpload): Promise<UploadOutcome>
  sites(): Promise<string[]>
  /** Site, collector, status and topic of the newest sources (at most 1000), for the per-site yield table. */
  recentOutcomes(limit: number): Promise<SourceOutcome[]>
  countSince(column: 'collected_at' | 'analyzed_at', since: Iso): Promise<number>
  countByStatus(): Promise<Record<SourceStatus, number>>
  /** When StickerDock last copied a picture from the Pinterest collector; null when it never did. */
  lastCollected(): Promise<Iso | null>
  /** Admin-saved collections (public.source_collections), oldest first. */
  savedCollections(): Promise<SavedSourceCollection[]>
  /** Save the given filter params under a name; a name already in use (case-insensitive) is refused. */
  saveCollection(label: string, params: Record<string, string>): Promise<SavedSourceCollection>
  deleteCollection(id: Uuid): Promise<void>
  /** How this source arrived (public.source_intake_records), oldest first. */
  intakeRecords(sourceId: Uuid): Promise<SourceIntakeRecord[]>
}

const COLLECTION_COLUMNS = 'id,label,hint,params,created_at,updated_at'
const INTAKE_COLUMNS =
  'id,source_id,sha256,storage_bucket,storage_path,site,collector,source_url,page_url,author,license,topic_hint,collected_at,recorded_at'

function collectionLabel(label: string): string {
  const clean = label.trim().split(/\s+/).join(' ')
  if (!clean) throw new ApiError('Give the collection a name')
  if (clean.length > 60) throw new ApiError('Keep the collection name under 60 characters')
  return clean
}

const duplicateName = (label: string) => new ApiError(`A collection called “${label}” already exists`)

/** The Pinterest collector. StickerDock's own small search (`harvest`) brings pictures daily and would hide its silence. */
const PINTEREST = 'handnavigate'

function sourceOrder(sort: SourceFilter['sort']): OrderKey[] {
  const first: OrderKey[] = sort === 'score' ? [{ column: 'sticker_score', nullable: true }]
    : sort === 'analyzed' ? [{ column: 'analyzed_at', nullable: true }]
    : []
  return [...first, { column: 'collected_at' }, { column: 'id', asc: true }]
}

const KNOWN_SITES = ['reddit', 'pinterest', 'imgflip', 'openverse', 'upload']
const SIGNED_TTL_S = 3600

function actionPatch(action: SourceAction): Partial<SourceImage> {
  return action === 'reject'
    ? { status: 'rejected', locked_until: null }
    : { status: 'screened', attempts: 0, last_error: null, locked_until: null }
}

function uploadRow(f: PreparedUpload, path: string): Record<string, unknown> {
  const row: Record<string, unknown> = {
    sha256: f.sha256,
    storage_path: path,
    mime: f.mime,
    bytes: f.bytes,
    width: f.width,
    height: f.height,
    site: 'upload',
    collector: 'admin',
    status: 'new',
  }
  if (f.frames !== null) row.frames = f.frames
  if (f.duration_ms !== null) row.duration_ms = f.duration_ms
  return row
}

// ------------------------------------------------------------------ Supabase

export function supabaseSources(sb: SupabaseClient): SourcesApi {
  const signedCache = new Map<string, { url: string; expires: number }>()

  return {
    async list(f, page) {
      let q = sb.from('source_images').select(SOURCE_LIST_COLUMNS.join(','), { count: 'exact' })
      if (f.status === 'waiting') q = q.in('status', WAITING_STATUSES)
      else if (f.status) q = q.eq('status', f.status)
      if (f.site) q = q.eq('site', f.site)
      if (f.collector) q = q.eq('collector', f.collector)
      if (f.kind) q = q.eq('kind', f.kind)
      if (f.format === 'video') q = q.like('mime', 'video/%')
      if (f.format === 'animated') q = q.like('mime', 'image/%').gt('frames', 1)
      if (f.format === 'still') q = q.like('mime', 'image/%').lte('frames', 1)
      if (f.language) q = f.language === 'unknown' ? q.is('language', null) : q.eq('language', f.language)
      if (f.category) q = q.eq('category', f.category)
      if (f.topicHint) q = q.eq('topic_hint', f.topicHint)
      // Exact facet filters over analysis.metadata (20261223000001_source_facet_indexes.sql indexes these paths).
      if (f.region) q = q.eq('analysis->metadata->>region', f.region)
      if (f.reaction) q = q.eq('analysis->metadata->>reaction', facetWord(f.reaction))
      if (f.subject) q = q.filter('analysis->metadata->subject', 'cs', JSON.stringify([facetWord(f.subject)]))
      if (f.label) q = q.filter('analysis->metadata->content_labels', 'cs', JSON.stringify([f.label]))
      for (const term of searchTerms(f.film)) q = q.ilike('analysis->metadata->>film', `%${term}%`)
      if (f.filmCheck) q = q.eq('analysis->metadata->>film_check', f.filmCheck)
      if (f.filmYear) q = q.eq('analysis->metadata->>film_year', f.filmYear.trim())
      if (f.filmId) q = q.eq('analysis->metadata->>film_id', f.filmId.trim().toUpperCase())
      if (f.nsfw) q = f.nsfw === 'unknown' ? q.is('nsfw', null) : q.eq('nsfw', f.nsfw)
      if (f.minors && f.minors !== 'any') q = f.minors === 'unknown' ? q.is('minors', null) : q.eq('minors', f.minors === 'yes')
      if (f.hasText && f.hasText !== 'any') {
        q = f.hasText === 'unknown' ? q.is('has_text', null) : q.eq('has_text', f.hasText === 'yes')
      }
      if (f.scoreMin !== undefined) q = q.gte('sticker_score', f.scoreMin)
      if (f.scoreMax !== undefined) q = q.lte('sticker_score', f.scoreMax)
      for (const term of searchTerms(f.q)) q = q.ilike('search_text', `%${term}%`)
      const keys = sourceOrder(f.sort)
      if (page.after) q = q.or(afterFilter(keys, page.after))
      const from = page.after ? 0 : page.offset
      const res = await orderBy(q, keys).range(from, from + page.limit - 1)
      const rows = unwrap(res, 'Load sources') as unknown as SourceSummary[]
      const before = page.after ? page.offset : 0
      return { rows, total: before + (res.count ?? 0), next: rows.length ? cursorOf(rows[rows.length - 1], keys) : undefined }
    },

    async get(id) {
      const res = await sb.from('source_images').select(SOURCE_COLUMNS.join(',')).eq('id', id).maybeSingle()
      return unwrap(res, 'Load source') as unknown as SourceImage | null
    },

    async signedUrls(paths) {
      const now = Date.now()
      const out: Record<string, string> = {}
      const missing: string[] = []
      for (const p of new Set(paths)) {
        const hit = signedCache.get(p)
        if (hit && hit.expires - now > 120_000) out[p] = hit.url
        else missing.push(p)
      }
      for (const group of chunk(missing, 100)) {
        const { data, error } = await sb.storage.from('sources').createSignedUrls(group, SIGNED_TTL_S)
        if (error) throw new ApiError(`Sign source URLs: ${error.message}`)
        for (const d of data ?? []) {
          if (!d.path || !d.signedUrl) continue
          signedCache.set(d.path, { url: d.signedUrl, expires: now + SIGNED_TTL_S * 1000 })
          out[d.path] = d.signedUrl
        }
      }
      return out
    },

    async apply(ids, action) {
      if (!ids.length) return []
      const res = await sb
        .from('source_images')
        .update(actionPatch(action))
        .in('id', ids)
        .neq('status', 'taken_down')
        .or(`locked_until.is.null,locked_until.lt.${new Date().toISOString()}`) // same lease test as claim_sources
        .select('id')
      const rows = unwrap(res, action === 'reject' ? 'Reject sources' : 'Re-analyze sources') as { id: Uuid }[] | null
      return (rows ?? []).map((r) => r.id)
    },

    async upload(f) {
      const blocked = await sb.from('takedowns').select('id').eq('sha256', f.sha256).limit(1)
      if ((unwrap(blocked, 'Check takedowns') ?? []).length) return { status: 'blocked', reason: 'Taken down before, so it stays blocked' }
      const existing = await sb.from('source_images').select('id').eq('sha256', f.sha256).maybeSingle()
      const dupe = unwrap(existing, 'Check duplicates') as { id: string } | null
      if (dupe) return { status: 'duplicate', id: dupe.id }

      const path = sourceObjectPath(f.sha256, f.ext)
      const up = await sb.storage
        .from('sources')
        .upload(path, f.blob, { contentType: f.mime, upsert: false, cacheControl: '31536000' })
      if (up.error && !isStorageConflict(up.error)) throw new ApiError(`Upload ${f.filename}: ${up.error.message}`)

      const ins = await sb.from('source_images').insert(uploadRow(f, path)).select('id').single()
      if (ins.error?.code === '23505') {
        const again = await sb.from('source_images').select('id').eq('sha256', f.sha256).maybeSingle()
        const row = unwrap(again, 'Check duplicates') as { id: string } | null
        if (row) return { status: 'duplicate', id: row.id }
      }
      const created = unwrap(ins, `Save ${f.filename}`) as { id: string }
      return { status: 'created', id: created.id, path }
    },

    async sites() {
      const res = await sb.from('source_images').select('site').order('collected_at', { ascending: false }).limit(1000)
      const rows = unwrap(res, 'Load sites') as { site: string }[]
      return [...new Set([...KNOWN_SITES, ...rows.map((r) => r.site)])].sort()
    },

    async recentOutcomes(limit) {
      const res = await sb
        .from('source_images')
        .select('site,collector,status,topic_hint,collected_at')
        .order('collected_at', { ascending: false })
        .limit(Math.min(limit, 1000))
      return unwrap(res, 'Load source outcomes') as unknown as SourceOutcome[]
    },

    async countSince(column, since) {
      const res = await sb.from('source_images').select('id', { count: 'exact', head: true }).gte(column, since)
      return unwrapCount(res, 'Count sources')
    },

    async lastCollected() {
      const res = await sb.from('source_images').select('collected_at').eq('collector', PINTEREST)
        .order('collected_at', { ascending: false }).limit(1)
      return (unwrap(res, 'Load the newest picture') as { collected_at: Iso }[])[0]?.collected_at ?? null
    },

    async countByStatus() {
      const counts = await Promise.all(
        SOURCE_STATUSES.map(async (s) => {
          const res = await sb.from('source_images').select('id', { count: 'exact', head: true }).eq('status', s)
          return [s, unwrapCount(res, 'Count sources')] as const
        }),
      )
      return Object.fromEntries(counts) as Record<SourceStatus, number>
    },

    async savedCollections() {
      const res = await sb.from('source_collections').select(COLLECTION_COLUMNS).order('created_at')
      return unwrap(res, 'Load saved collections') as unknown as SavedSourceCollection[]
    },

    async saveCollection(label, params) {
      const name = collectionLabel(label)
      const res = await sb.from('source_collections').insert({ label: name, params }).select(COLLECTION_COLUMNS).single()
      if (res.error?.code === '23505') throw duplicateName(name)
      return unwrap(res, 'Save collection') as unknown as SavedSourceCollection
    },

    async deleteCollection(id) {
      unwrap(await sb.from('source_collections').delete().eq('id', id), 'Delete collection')
    },

    async intakeRecords(sourceId) {
      const res = await sb.from('source_intake_records').select(INTAKE_COLUMNS).eq('source_id', sourceId).order('recorded_at')
      return unwrap(res, 'Load intake record') as unknown as SourceIntakeRecord[]
    },
  }
}

// ------------------------------------------------------------------ demo

function triMatch(value: boolean | null, f: TriState | undefined): boolean {
  if (!f || f === 'any') return true
  if (f === 'unknown') return value === null
  return value === (f === 'yes')
}

function summarize(s: SourceImage): SourceSummary {
  const out: Record<string, unknown> = {}
  for (const c of SOURCE_LIST_COLUMNS) out[c] = s[c]
  return clone(out) as SourceSummary
}

export function demoSources(db: DemoDb): SourcesApi {
  return {
    async list(f, page) {
      await delay(db)
      const terms = searchTerms(f.q)
      let rows = db.sources.filter(
        (s) =>
          (!f.status || (f.status === 'waiting' ? WAITING_STATUSES.includes(s.status) : s.status === f.status)) &&
          (!f.site || s.site === f.site) &&
          (!f.collector || s.collector === f.collector) &&
          (!f.kind || s.kind === f.kind) &&
          (!f.format || sourceFormat(s) === f.format) &&
          (!f.language || (f.language === 'unknown' ? s.language === null : s.language === f.language)) &&
          (!f.category || s.category === f.category) &&
          (!f.topicHint || s.topic_hint === f.topicHint) &&
          facetsMatch(s, f) &&
          (!f.nsfw || (f.nsfw === 'unknown' ? s.nsfw === null : s.nsfw === f.nsfw)) &&
          triMatch(s.minors, f.minors) &&
          triMatch(s.has_text, f.hasText) &&
          (f.scoreMin === undefined || (s.sticker_score !== null && s.sticker_score >= f.scoreMin)) &&
          (f.scoreMax === undefined || (s.sticker_score !== null && s.sticker_score <= f.scoreMax)) &&
          (!terms.length || matchesTerms(sourceSearchText(s), terms)),
      )
      const keys = sourceOrder(f.sort)
      rows = [...rows].sort(compareRows(keys))
      const out = slicePage(rows, keys, page)
      return { ...out, rows: out.rows.map(summarize) }
    },

    async get(id) {
      await delay(db)
      const row = db.sources.find((s) => s.id === id)
      return row ? clone(row) : null
    },

    async signedUrls(paths) {
      const out: Record<string, string> = {}
      for (const p of paths) {
        const url = db.objects.get(`sources/${p}`)
        if (url) out[p] = url
      }
      return out
    },

    async apply(ids, action) {
      await delay(db)
      const patch = actionPatch(action)
      const at = new Date().toISOString()
      const changed: Uuid[] = []
      for (const s of db.sources) {
        if (!ids.includes(s.id) || s.status === 'taken_down' || (s.locked_until !== null && s.locked_until >= at)) continue
        Object.assign(s, patch, { updated_at: at })
        changed.push(s.id)
      }
      return changed
    },

    async upload(f) {
      await delay(db)
      if (db.takedowns.some((t) => t.sha256 === f.sha256)) return { status: 'blocked', reason: 'Taken down before, so it stays blocked' }
      const dupe = db.sources.find((s) => s.sha256 === f.sha256)
      if (dupe) return { status: 'duplicate', id: dupe.id }
      const path = sourceObjectPath(f.sha256, f.ext)
      if (db.sources.some((s) => s.storage_path === path)) throw demoError('Save: storage_path already exists', '23505')
      const url = typeof URL.createObjectURL === 'function' ? URL.createObjectURL(f.blob) : `blob:demo/${f.sha256}`
      db.objects.set(`sources/${path}`, url)
      const at = new Date().toISOString()
      const row: SourceImage = {
        id: demoUuid(),
        sha256: f.sha256,
        phash: null,
        storage_path: path,
        mime: f.mime,
        width: f.width,
        height: f.height,
        bytes: f.bytes,
        frames: f.frames ?? 1,
        duration_ms: f.duration_ms ?? 0,
        site: 'upload',
        source_url: null,
        page_url: null,
        author: null,
        license: null,
        collector: 'admin',
        topic_hint: null,
        collected_at: at,
        status: 'new',
        attempts: 0,
        locked_until: null,
        last_error: null,
        prescreen: null,
        prescreen_score: null,
        ocr_text: null,
        analysis: null,
        kind: null,
        has_text: null,
        language: null,
        category: null,
        mood: [],
        tags: [],
        emojis: [],
        description: null,
        nsfw: null,
        minors: null,
        real_person: null,
        public_figure: null,
        sticker_score: null,
        analyzed_at: null,
        created_at: at,
        updated_at: at,
      }
      db.sources.unshift(row)
      return { status: 'created', id: row.id, path }
    },

    async sites() {
      return [...new Set([...KNOWN_SITES, ...db.sources.map((s) => s.site)])].sort()
    },

    async recentOutcomes(limit) {
      await delay(db)
      return [...db.sources]
        .sort((a, b) => b.collected_at.localeCompare(a.collected_at))
        .slice(0, Math.min(limit, 1000))
        .map(({ site, collector, status, topic_hint, collected_at }) => ({ site, collector, status, topic_hint, collected_at }))
    },

    async countSince(column, since) {
      await delay(db)
      return db.sources.filter((s) => (s[column] ?? '') >= since).length
    },

    async lastCollected() {
      return db.sources.filter((s) => s.collector === PINTEREST).map((s) => s.collected_at).sort().at(-1) ?? null
    },

    async countByStatus() {
      const out = Object.fromEntries(SOURCE_STATUSES.map((s) => [s, 0])) as Record<SourceStatus, number>
      for (const s of db.sources) out[s.status]++
      return out
    },

    async savedCollections() {
      await delay(db)
      return clone(db.sourceCollections)
    },

    async saveCollection(label, params) {
      await delay(db)
      const name = collectionLabel(label)
      if (db.sourceCollections.some((c) => c.label.toLowerCase() === name.toLowerCase())) throw duplicateName(name)
      const at = new Date().toISOString()
      const row: SavedSourceCollection = { id: demoUuid(), label: name, hint: '', params: { ...params }, created_at: at, updated_at: at }
      db.sourceCollections.push(row)
      return clone(row)
    },

    async deleteCollection(id) {
      await delay(db)
      db.sourceCollections = db.sourceCollections.filter((c) => c.id !== id)
    },

    async intakeRecords(sourceId) {
      await delay(db)
      // The demo has no trigger: the record is what the row held when it arrived.
      const s = db.sources.find((row) => row.id === sourceId)
      if (!s) return []
      return [{
        id: `intake-${s.id}`, source_id: s.id, sha256: s.sha256, storage_bucket: 'sources', storage_path: s.storage_path,
        site: s.site, collector: s.collector, source_url: s.source_url, page_url: s.page_url, author: s.author,
        license: s.license, topic_hint: s.topic_hint, collected_at: s.collected_at, recorded_at: s.created_at,
      }]
    },
  }
}
