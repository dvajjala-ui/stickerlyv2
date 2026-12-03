// Per-source yield: of the images collected from a site (or found by a topic), how many became stickers.
// Derived from source_images rows; nothing here is stored.

import type { SourceOutcome } from '../api/types'

export interface YieldRow {
  /** Site, or the topic for topicYield. */
  key: string
  /** The collector, or '' when rows of several collectors are mixed. */
  collector: string
  total: number
  /** Not decided yet: new, screened, analyzing, analyzed. */
  pending: number
  /** used: stickers were made from it. */
  made: number
  /** rejected, failed or taken_down. */
  dropped: number
  /** made / (made + dropped) as a whole percent, null while nothing is decided. */
  ratePct: number | null
}

type Bucket = 'pending' | 'made' | 'dropped'

export function bucketOf(status: string): Bucket {
  if (status === 'used') return 'made'
  if (status === 'rejected' || status === 'failed' || status === 'taken_down') return 'dropped'
  return 'pending'
}

function summarise(rows: readonly SourceOutcome[], keyOf: (r: SourceOutcome) => string | null, collectorOf: (r: SourceOutcome) => string): YieldRow[] {
  const groups = new Map<string, YieldRow>()
  for (const r of rows) {
    const key = keyOf(r)
    if (!key) continue
    const collector = collectorOf(r)
    const id = `${key}\u0000${collector}`
    const row = groups.get(id) ?? { key, collector, total: 0, pending: 0, made: 0, dropped: 0, ratePct: null }
    row.total++
    row[bucketOf(r.status)]++
    groups.set(id, row)
  }
  const out = [...groups.values()]
  for (const row of out) {
    const decided = row.made + row.dropped
    row.ratePct = decided ? Math.round((row.made / decided) * 100) : null
  }
  return out.sort((a, b) => b.total - a.total || a.key.localeCompare(b.key) || a.collector.localeCompare(b.collector))
}

/** One row per site and collector, biggest first. */
export function summariseYield(rows: readonly SourceOutcome[]): YieldRow[] {
  return summarise(rows, (r) => r.site || 'unknown', (r) => r.collector)
}

/** One row per topic hint (the search that found the image), biggest first, at most `limit`. Rows without a topic are skipped. */
export function topicYield(rows: readonly SourceOutcome[], limit = 12): YieldRow[] {
  return summarise(rows, (r) => r.topic_hint?.trim().toLowerCase() || null, () => '').slice(0, limit)
}
