// In-memory tables for demo mode. The demo implementations in each api/<table>.ts module read
// and write these arrays and mimic the schema's triggers and RPCs.

import {
  DEFAULT_SETTINGS,
  type Pack,
  type ProtectedPerson,
  type Report,
  type SavedSourceCollection,
  type SettingKey,
  type SettingValues,
  type SourceImage,
  type Sticker,
  type Takedown,
  type Trend,
  type WorkerRun,
} from '../types'
import type { CreatorProposal } from '../creatorPacks'
import type { StickerGrade } from '../grades'
import type { OwnerPack } from '../ownerPacks'
import { ApiError } from '../util'

export interface DemoPackItem {
  pack_id: string
  sticker_id: string
  position: number
  added_at: string
}

export interface DemoAiCall {
  id: number
  at: string
  purpose: string
  ok: boolean
}

export interface DemoDb {
  latencyMs: number
  admins: { user_id: string; email: string }[]
  sources: SourceImage[]
  stickers: Sticker[]
  packs: Pack[]
  packItems: DemoPackItem[]
  packItemRemovals: Set<string>
  reports: Report[]
  takedowns: Takedown[]
  trends: Trend[]
  settings: { [K in SettingKey]: { value: SettingValues[K]; updated_at: string } }
  protectedPeople: ProtectedPerson[]
  aiCalls: DemoAiCall[]
  workerRuns: WorkerRun[]
  sourceCollections: SavedSourceCollection[]
  creatorProposals: CreatorProposal[]
  /** owner_packs with their items nested, newest first. */
  ownerPacks: OwnerPack[]
  grades: StickerGrade[]
  /** Storage objects: `<bucket>/<path>` → displayable URL (data: or blob:). */
  objects: Map<string, string>
  /** Made-up names that may not send in anything. */
  blockedSenders: Set<string>
}

export function emptyDemoDb(latencyMs = 0): DemoDb {
  const at = new Date().toISOString()
  return {
    latencyMs,
    admins: [],
    sources: [],
    stickers: [],
    packs: [],
    packItems: [],
    packItemRemovals: new Set(),
    reports: [],
    takedowns: [],
    trends: [],
    settings: {
      publish_policy: {
        value: structuredClone(DEFAULT_SETTINGS.publish_policy),
        updated_at: at,
      },
      budgets: {
        value: { vision_per_day: 60, text_per_day: 400, image_gen_per_day: 0, max_new_stickers_per_day: 120 },
        updated_at: at,
      },
      categories: { value: { enabled: ['reactions', 'funny'] }, updated_at: at },
      quality_gate: { value: structuredClone(DEFAULT_SETTINGS.quality_gate), updated_at: at },
      screening: { value: structuredClone(DEFAULT_SETTINGS.screening), updated_at: at },
      pack_themes: { value: [], updated_at: at },
      create_focus: { value: structuredClone(DEFAULT_SETTINGS.create_focus), updated_at: at },
      recipes: { value: structuredClone(DEFAULT_SETTINGS.recipes), updated_at: at },
      harvest: { value: structuredClone(DEFAULT_SETTINGS.harvest), updated_at: at },
      collect: { value: structuredClone(DEFAULT_SETTINGS.collect), updated_at: at },
      moderation: { value: structuredClone(DEFAULT_SETTINGS.moderation), updated_at: at },
      packs: { value: structuredClone(DEFAULT_SETTINGS.packs), updated_at: at },
      sticker_fit: { value: structuredClone(DEFAULT_SETTINGS.sticker_fit), updated_at: at },
      owner_packs: { value: structuredClone(DEFAULT_SETTINGS.owner_packs), updated_at: at },
      film: { value: structuredClone(DEFAULT_SETTINGS.film), updated_at: at },
      art: { value: structuredClone(DEFAULT_SETTINGS.art), updated_at: at },
    },
    protectedPeople: [],
    aiCalls: [],
    workerRuns: [],
    sourceCollections: [],
    creatorProposals: [],
    ownerPacks: [],
    grades: [],
    objects: new Map(),
    blockedSenders: new Set(),
  }
}

export function delay(db: DemoDb): Promise<void> {
  return db.latencyMs > 0 ? new Promise((r) => setTimeout(r, db.latencyMs)) : Promise.resolve()
}

/** Deep copy so callers can't mutate the store through returned rows. */
export function clone<T>(value: T): T {
  return structuredClone(value)
}

export function demoUuid(): string {
  return crypto.randomUUID()
}

export function demoError(message: string, code: string): ApiError {
  return new ApiError(message, code)
}

/** Mirrors the pack_items trigger: recount published stickers and bump the version. */
export function touchPackCounts(db: DemoDb, packId: string, bumps = 1): void {
  const pack = db.packs.find((p) => p.id === packId)
  if (!pack) return
  const ids = db.packItems.filter((i) => i.pack_id === packId).map((i) => i.sticker_id)
  pack.sticker_count = db.stickers.filter((s) => ids.includes(s.id) && s.status === 'published').length
  pack.version += bumps
}
