// Packs page: "Active packs" are published, "Building packs" are drafts that the worker fills with similar stickers
// until they reach settings.packs.publish_at and go public. Other statuses (archived, hidden, taken down) are on
// neither tab; hidden ones are handled from Reports.

import type { PackStatus } from '../api/types'

export type PackTab = 'active' | 'building'

export const PACK_TABS: readonly { value: PackTab; label: string; status: PackStatus }[] = [
  { value: 'active', label: 'Active packs', status: 'published' },
  { value: 'building', label: 'Building packs', status: 'draft' },
]

/** The `tab` URL value; anything else is the first tab, Active packs. */
export function packTab(value: string | null | undefined): PackTab {
  return value === 'building' ? 'building' : 'active'
}

/** The one pack status a tab lists (filtered by the database, so paging and totals stay right). */
export function tabStatus(tab: PackTab): PackStatus {
  return tab === 'building' ? 'draft' : 'published'
}

/** Which tab a pack belongs on, or null when it is on neither. */
export function tabOf(status: PackStatus): PackTab | null {
  return status === 'published' ? 'active' : status === 'draft' ? 'building' : null
}

/** Splits rows between the two tabs; rows in any other status are left out. */
export function splitByTab<T extends { status: PackStatus }>(rows: readonly T[]): Record<PackTab, T[]> {
  const out: Record<PackTab, T[]> = { active: [], building: [] }
  for (const r of rows) {
    const tab = tabOf(r.status)
    if (tab) out[tab].push(r)
  }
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

/** How far a building pack is: its published stickers against settings.packs.publish_at. */
export function buildProgress(count: number, publishAt: number): BuildProgress {
  const have = Number.isFinite(count) ? Math.max(0, Math.trunc(count)) : 0
  const need = Number.isFinite(publishAt) ? Math.max(1, Math.trunc(publishAt)) : 1
  return { text: `${have} of ${need}`, percent: Math.min(100, Math.round((have / need) * 100)), ready: have >= need }
}
