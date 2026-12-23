// Packs page tabs. "Active packs" are published. "Building packs" are drafts: the worker's compose stage
// (backend/worker/stickerworker/pipeline/packs.py) fills a `series` draft with similar stickers and makes it public
// once it holds settings.packs.publish_at of them; a draft of any other type goes public only when someone publishes
// it. "Archived and down" lists the rest: archived, taken down, and hidden by reports (restored from Reports).

import type { Pack, PackStatus, PackType } from '../api/types'

export type PackTab = 'active' | 'building' | 'archived'

/** The statuses on "Archived and down": every status that is neither published nor draft. */
export const ARCHIVED_TAB_STATUSES: PackStatus[] = ['archived', 'taken_down', 'hidden']

export const PACK_TABS: readonly { value: PackTab; label: string; status: PackStatus | PackStatus[] }[] = [
  { value: 'active', label: 'Active packs', status: 'published' },
  { value: 'building', label: 'Building packs', status: 'draft' },
  { value: 'archived', label: 'Archived and down', status: ARCHIVED_TAB_STATUSES },
]

/** The `tab` URL value; anything else is the first tab, Active packs. */
export function packTab(value: string | null | undefined): PackTab {
  return value === 'building' || value === 'archived' ? value : 'active'
}

/** The status or statuses a tab lists (filtered by the database, so paging and totals stay right). */
export function tabStatus(tab: PackTab): PackStatus | PackStatus[] {
  return tab === 'building' ? 'draft' : tab === 'archived' ? ARCHIVED_TAB_STATUSES : 'published'
}

/** Which tab a pack belongs on. Every status is on exactly one. */
export function tabOf(status: PackStatus): PackTab {
  return status === 'published' ? 'active' : status === 'draft' ? 'building' : 'archived'
}

/** Splits rows between the tabs. */
export function splitByTab<T extends { status: PackStatus }>(rows: readonly T[]): Record<PackTab, T[]> {
  const out: Record<PackTab, T[]> = { active: [], building: [], archived: [] }
  for (const r of rows) out[tabOf(r.status)].push(r)
  return out
}

export interface BuildProgress {
  /** "9 of 12" */
  text: string
  /** 0 to 100, for the bar. */
  percent: number
  /** Has enough stickers to go public on the worker's next run. */
  ready: boolean
}

const wholeCount = (n: number, min: number) => (Number.isFinite(n) ? Math.max(min, Math.trunc(n)) : min)

/** How far a building pack is: its published stickers against settings.packs.publish_at. */
export function buildProgress(count: number, publishAt: number): BuildProgress {
  const have = wholeCount(count, 0)
  const need = wholeCount(publishAt, 1)
  return { text: `${have} of ${need}`, percent: Math.min(100, Math.round((have / need) * 100)), ready: have >= need }
}

/** The one pack type the worker publishes by itself; every other draft waits for a person. */
export const AUTO_PUBLISH_TYPE: PackType = 'series'

export function autoPublishes(packType: PackType): boolean {
  return packType === AUTO_PUBLISH_TYPE
}

export const PUBLISH_YOURSELF = 'Publish it yourself: only series packs go public by themselves'

/**
 * A draft's progress toward going public, with a hint for its tooltip. Only a series draft has one; any other type
 * gets null, as the worker never publishes it (packNote says so on its row).
 */
export function draftProgress(p: Pick<Pack, 'pack_type' | 'sticker_count'>, publishAt: number): (BuildProgress & { hint: string }) | null {
  if (!autoPublishes(p.pack_type)) return null
  const progress = buildProgress(p.sticker_count, publishAt)
  const hint = progress.ready ? 'Enough stickers: it goes public on the next automatic run' : `Goes public at ${wholeCount(publishAt, 1)} stickers`
  return { ...progress, hint }
}

export interface PackPill {
  label: string
  tone: 'ok' | 'warn' | 'danger' | 'neutral'
}

const STATUS_PILL: Record<PackStatus, PackPill> = {
  published: { label: 'Active', tone: 'ok' },
  draft: { label: 'Building', tone: 'warn' },
  archived: { label: 'Archived', tone: 'neutral' },
  taken_down: { label: 'Taken down', tone: 'danger' },
  hidden: { label: 'Hidden', tone: 'danger' },
}

/** The status shown on a pack's row. A draft the worker never publishes reads "Draft", not "Building". */
export function packPill(p: Pick<Pack, 'status' | 'pack_type'>): PackPill {
  if (p.status === 'draft' && !autoPublishes(p.pack_type)) return { label: 'Draft', tone: 'warn' }
  return STATUS_PILL[p.status]
}

/** The line under a pack's title, when its row needs one: how a draft of another type goes public, or where a hidden pack is restored. */
export function packNote(p: Pick<Pack, 'status' | 'pack_type'>): string | null {
  if (p.status === 'draft' && !autoPublishes(p.pack_type)) return PUBLISH_YOURSELF
  if (p.status === 'hidden') return 'Hidden by reports: restore it from Reports'
  return null
}
