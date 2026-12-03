// Limits of settings.harvest and settings.collect as the worker reads them (backend/worker/stickerworker/settings.py).
// The worker clamps silently; the panel refuses values outside the range so what is saved is what runs.

import type { CollectSetting, HarvestSetting } from '../api/types'

/** Providers the harvest collector can search (settings.HARVEST_SOURCES). */
export const HARVEST_PROVIDERS = ['imgflip', 'openverse', 'wikimedia'] as const

export const TOPIC_MIN = 3
export const TOPIC_MAX = 80
export const TOPICS_MAX = 40
const SOURCES_MAX = 8

const whole = (n: number, min: number, max: number) => Number.isInteger(n) && n >= min && n <= max

/** Trims, collapses spaces, drops entries shorter than TOPIC_MIN, de-duplicates (case-insensitively) and caps the list. */
export function normaliseTopics(topics: readonly string[]): string[] {
  const seen = new Set<string>()
  const out: string[] = []
  for (const raw of topics) {
    const t = raw.split(/\s+/).filter(Boolean).join(' ').slice(0, TOPIC_MAX)
    const key = t.toLowerCase()
    if (t.length < TOPIC_MIN || seen.has(key)) continue
    seen.add(key)
    out.push(t)
  }
  return out.slice(0, TOPICS_MAX)
}

/** Provider slugs: letters, digits and dashes, like the worker's `_slugs`. */
export function isSlug(value: string): boolean {
  return /^[a-z0-9-]+$/.test(value) && value.replace(/-/g, '') !== ''
}

/** First problem with a harvest setting, or null when it is fine to save. */
export function harvestError(h: HarvestSetting): string | null {
  if (!whole(h.daily_images, 0, 200)) return 'Daily images must be a whole number from 0 to 200'
  if (!whole(h.per_run, 1, 30)) return 'Images per run must be a whole number from 1 to 30'
  if (!h.sources.length) return 'Pick at least one provider'
  if (h.sources.some((s) => !(HARVEST_PROVIDERS as readonly string[]).includes(s))) return `Providers must be ${HARVEST_PROVIDERS.join(', ')}`
  if (h.topics.some((t) => t.trim().length < TOPIC_MIN)) return `Topics need at least ${TOPIC_MIN} characters`
  return null
}

export function collectError(c: CollectSetting): string | null {
  if (!whole(c.daily_images, 0, 500)) return 'Daily images must be a whole number from 0 to 500'
  if (!whole(c.job_size, 1, 100)) return 'Job size must be a whole number from 1 to 100'
  if (!whole(c.topics_per_job, 1, 10)) return 'Topics per job must be a whole number from 1 to 10'
  if (!c.sources.length) return 'Pick at least one source'
  if (c.sources.length > SOURCES_MAX) return `At most ${SOURCES_MAX} sources`
  if (c.sources.some((s) => !isSlug(s))) return 'Sources are short names like pinterest or reddit (letters, digits, dashes)'
  if (c.owner_topics.some((t) => t.trim().length < TOPIC_MIN)) return `Topics need at least ${TOPIC_MIN} characters`
  return null
}

/**
 * How many images a day the two collectors can bring in at most, and whether anything is switched on:
 * a one-line summary for the page header.
 */
export function collectSummary(harvest: HarvestSetting, collect: CollectSetting): string {
  const parts: string[] = []
  parts.push(harvest.enabled ? `harvest on, up to ${harvest.daily_images}/day` : 'harvest off')
  parts.push(collect.enabled ? `HandNavigate plan on, up to ${collect.daily_images}/day` : 'HandNavigate plan off')
  return parts.join(' · ')
}
