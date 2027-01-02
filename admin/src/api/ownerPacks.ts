// owner_packs + owner_pack_items (20261224000004): whole packs uploaded in this panel. The browser registers a pack,
// then sends each file once to the private bucket; the worker reads it, applies the hard rules and publishes it as it
// is. Nothing here publishes anything, and nothing records which admin uploaded it.

import type { SupabaseClient } from '@supabase/supabase-js'
import { istDayStart } from '../lib/format'
import { isStorageConflict } from '../lib/media'
import type { DraftPack } from '../lib/ownerPacks'
import { clone, delay, demoError, demoUuid, type DemoDb } from './demo/db'
import type { Iso, Rating, StickerKind, Uuid } from './types'
import { ApiError, chunk, unwrap } from './util'

export interface OwnerPackItem {
  id: Uuid
  label: string
  sha256: string
  state: 'pending' | 'public' | 'refused'
  /** Worker reason code of a refused file. */
  reason: string | null
  /** False while the file itself has not arrived. */
  sent: boolean
  /** Set while the sticker is public. */
  file_path: string | null
}

export interface OwnerPack {
  id: Uuid
  title: string
  volume: number
  kind: StickerKind
  rating: Rating
  category: string
  source_url: string | null
  ai_generated: boolean
  editorial_channel_id?: Uuid | null
  state: 'open' | 'public' | 'refused'
  /** 'title_blocked' while it waits for another title; 'too_few' when fewer than 3 stickers passed. */
  note: string | null
  pack_id: Uuid | null
  created_at: Iso
  items: OwnerPackItem[]
}

export interface OwnerPackList {
  packs: OwnerPack[]
  /** Files sent and not read yet, in all packs. */
  waiting: number
  read_today: number
}

/** `resume`: registered before, but the file never arrived. `known`: already a sticker or a collected picture. */
export interface KnownFile {
  sha256: string
  state: 'resume' | 'sent' | 'refused' | 'known' | 'taken_down'
  item_id: Uuid | null
  reason: string | null
}

export type NewOwnerPack = Pick<DraftPack, 'title' | 'volume' | 'kind' | 'rating' | 'category' | 'sourceUrl' | 'aiGenerated'> & {
  editorialChannelId?: Uuid
  files: { sha256: string; name: string; bytes: Uint8Array }[]
}

export interface EditorialChannel {
  id: Uuid
  name: string
}

export interface OwnerPacksApi {
  list(): Promise<OwnerPackList>
  listChannels(): Promise<EditorialChannel[]>
  createChannel(name: string): Promise<Uuid>
  /** The files among these hashes that the project already knows. New ones are not in the answer. */
  check(sha256: string[]): Promise<KnownFile[]>
  /** Registers a pack and all its files at once. Returns each file's item id by hash. */
  create(pack: NewOwnerPack): Promise<Map<string, Uuid>>
  /** Sends one registered file. Sending it twice is harmless. */
  send(itemId: Uuid, bytes: Uint8Array<ArrayBuffer>): Promise<void>
  /** Goes on without the files that never arrived. */
  dropUnsent(packId: Uuid): Promise<number>
  rename(packId: Uuid, title: string): Promise<void>
}

function cleanTitle(title: string): string {
  const clean = title.trim().split(/\s+/).join(' ')
  if (!clean) throw new ApiError('Give the pack a title')
  if (clean.length > 120) throw new ApiError('Keep the title under 120 characters')
  return clean
}

export function supabaseOwnerPacks(sb: SupabaseClient): OwnerPacksApi {
  return {
    async list() {
      return unwrap(await sb.rpc('list_owner_packs'), 'Load uploaded packs') as OwnerPackList
    },

    async listChannels() {
      return unwrap(await sb.rpc('list_editorial_channels'), 'Load editorial channels') as EditorialChannel[]
    },

    async createChannel(name) {
      return unwrap(await sb.rpc('create_editorial_channel', { p_name: name }), 'Create editorial channel') as Uuid
    },

    async check(sha256) {
      const parts = await Promise.all(chunk(sha256, 500).map((p_sha) => sb.rpc('check_owner_files', { p_sha })))
      return parts.flatMap((res) => unwrap(res, 'Check files') as KnownFile[])
    },

    async create(p) {
      const args = {
        p_title: cleanTitle(p.title), p_volume: p.volume, p_kind: p.kind, p_rating: p.rating, p_category: p.category,
        p_source_url: p.sourceUrl.trim() || null, p_ai_generated: p.aiGenerated,
        p_items: p.files.map((f) => ({ sha256: f.sha256, bytes: f.bytes.length, label: f.name })),
      }
      const res = p.editorialChannelId
        ? await sb.rpc('create_channel_owner_pack', { ...args, p_channel: p.editorialChannelId })
        : await sb.rpc('create_owner_pack', args)
      const rows = unwrap(res, 'Register pack') as { item_id: Uuid; item_sha256: string }[]
      return new Map(rows.map((r) => [r.item_sha256, r.item_id]))
    },

    async send(itemId, bytes) {
      const res = await sb.storage.from('sources').upload(`owner/${itemId}.webp`, new Blob([bytes], { type: 'image/webp' }), {
        contentType: 'image/webp', upsert: false,
      })
      if (res.error && !isStorageConflict(res.error)) throw new ApiError(`Send file: ${res.error.message}`)
    },

    async dropUnsent(packId) {
      return unwrap(await sb.rpc('drop_unsent_owner_items', { p_pack: packId }), 'Leave out missing files') as number
    },

    async rename(packId, title) {
      unwrap(await sb.rpc('rename_owner_pack', { p_pack: packId, p_title: cleanTitle(title) }), 'Rename pack')
    },
  }
}

/** The demo keeps uploads in memory: files arrive and wait, since there is no worker to read them. */
export function demoOwnerPacks(db: DemoDb): OwnerPacksApi {
  const channels: EditorialChannel[] = []
  const items = () => db.ownerPacks.flatMap((p) => p.items)
  const find = (sha: string) => items().find((i) => i.sha256 === sha && !['not_read', 'damaged'].includes(i.reason ?? ''))
  const known = (sha: string): KnownFile | null => {
    const item = find(sha)
    if (item) return { sha256: sha, state: item.state === 'refused' ? 'refused' : item.state === 'pending' && !item.sent ? 'resume' : 'sent', item_id: item.id, reason: item.reason }
    if (db.takedowns.some((t) => t.sha256 === sha)) return { sha256: sha, state: 'taken_down', item_id: null, reason: null }
    const here = db.stickers.some((s) => s.sha256 === sha) || db.sources.some((s) => s.sha256 === sha)
    return here ? { sha256: sha, state: 'known', item_id: null, reason: null } : null
  }
  return {
    async listChannels() {
      await delay(db)
      return clone(channels).sort((a, b) => a.name.localeCompare(b.name))
    },

    async createChannel(name) {
      await delay(db)
      const clean = name.trim().replace(/ +/g, ' ')
      if (clean.length < 2 || clean.length > 40 || /@|^stickerdock/i.test(clean)) throw demoError('Use a channel name of 2 to 40 characters', 'P0001')
      if (channels.some((channel) => channel.name.toLowerCase() === clean.toLowerCase())) throw demoError('That channel already exists', '23505')
      const id = demoUuid()
      channels.push({ id, name: clean })
      return id
    },

    async list() {
      await delay(db)
      return {
        packs: clone(db.ownerPacks),
        waiting: items().filter((i) => i.state === 'pending' && i.sent).length,
        read_today: db.ownerPacks.filter((p) => p.created_at >= istDayStart().toISOString()).flatMap((p) => p.items).filter((i) => i.state !== 'pending').length,
      }
    },

    async check(sha256) {
      await delay(db)
      return [...new Set(sha256)].map(known).filter((k): k is KnownFile => k !== null)
    },

    async create(p) {
      await delay(db)
      if (p.editorialChannelId && !channels.some((channel) => channel.id === p.editorialChannelId)) throw demoError('Channel not found', 'P0001')
      if (p.files.length < 3 || p.files.length > 30) throw demoError('Register pack: a pack holds 3 to 30 stickers', 'P0001')
      if (p.files.some((f) => known(f.sha256))) throw demoError('Register pack: some of these files are already here; add them again to refresh the list', 'P0001')
      const pack: OwnerPack = {
        id: demoUuid(), title: cleanTitle(p.title), volume: p.volume, kind: p.kind, rating: p.rating, category: p.category,
        source_url: p.sourceUrl.trim() || null, ai_generated: p.aiGenerated, editorial_channel_id: p.editorialChannelId ?? null,
        state: 'open', note: null, pack_id: null,
        created_at: new Date().toISOString(),
        items: p.files.map((f) => ({ id: demoUuid(), label: f.name, sha256: f.sha256, state: 'pending', reason: null, sent: false, file_path: null })),
      }
      db.ownerPacks.unshift(pack)
      return new Map(pack.items.map((i) => [i.sha256, i.id]))
    },

    async send(itemId, bytes) {
      await delay(db)
      const item = items().find((i) => i.id === itemId)
      if (!item) throw demoError('Send file: not registered', '42501')
      const blob = new Blob([bytes], { type: 'image/webp' })
      db.objects.set(`sources/owner/${itemId}.webp`, typeof URL.createObjectURL === 'function' ? URL.createObjectURL(blob) : `blob:demo/${itemId}`)
      item.sent = true
    },

    async dropUnsent(packId) {
      await delay(db)
      const pack = db.ownerPacks.find((p) => p.id === packId)
      if (!pack) return 0
      const before = pack.items.length
      pack.items = pack.items.filter((i) => i.sent || i.state !== 'pending')
      const dropped = before - pack.items.length
      if (!pack.items.length) db.ownerPacks = db.ownerPacks.filter((p) => p !== pack)
      return dropped
    },

    async rename(packId, title) {
      await delay(db)
      const pack = db.ownerPacks.find((p) => p.id === packId && p.state === 'open')
      if (!pack) throw demoError('Rename pack: this pack is finished; rename it on the Packs page', 'P0001')
      pack.title = cleanTitle(title)
      pack.note = null
    },
  }
}
