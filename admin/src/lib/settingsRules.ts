// The owner switches left in Settings after the decisions of 9 Dec 2026 (no review rounds): how a stored value reads,
// and when an edit can be saved. Pure, so the defaults and limits are unit-tested.

import { DEFAULT_SETTINGS, type ArtSetting, type FilmSetting, type ModerationSetting, type OwnerPacksSetting, type PacksSetting, type PolicyChoice } from '../api/types'
import { PACK_MAX, PACK_MIN } from './packRules'

/** A stored "review" (or anything unknown) reads as "publish": nothing waits for a person any more. */
export function policyChoice(value: unknown): PolicyChoice {
  return value === 'block' ? 'block' : 'publish'
}

/** The database's moderation_threshold() reads at most this many reporters. */
export const AUTO_HIDE_MAX = 1000

/** The smallest pack a weekly release may publish (owner decision: never below 3, WhatsApp's own minimum). */
export const WEEKLY_MIN_FLOOR = PACK_MIN

const whole = (v: unknown, min: number, max: number): v is number =>
  typeof v === 'number' && Number.isInteger(v) && v >= min && v <= max

/** null when the row can be saved. */
export function moderationError(v: ModerationSetting): string | null {
  return whole(v.auto_hide_reports, 0, AUTO_HIDE_MAX) ? null : `Reports must be a whole number from 0 to ${AUTO_HIDE_MAX}`
}

/** null when the row can be saved. Pack sizes stay inside WhatsApp's 3 to 30. */
export function packsError(v: PacksSetting): string | null {
  if (!whole(v.publish_at, PACK_MIN, PACK_MAX)) return `Make a pack public at a whole number from ${PACK_MIN} to ${PACK_MAX}`
  if (!whole(v.max_size, PACK_MIN, PACK_MAX)) return `Most stickers in a pack must be a whole number from ${PACK_MIN} to ${PACK_MAX}`
  if (v.max_size < v.publish_at) return 'Most stickers in a pack cannot be lower than the number that makes it public'
  if (typeof v.weekly !== 'boolean') return 'Weekly release must be on or off'
  if (!whole(v.weekly_min, WEEKLY_MIN_FLOOR, v.publish_at)) {
    return `Smallest weekly pack must be a whole number from ${WEEKLY_MIN_FLOOR} to ${v.publish_at}`
  }
  return null
}

/** The range the worker accepts (owner_intake.parse_owner_settings); outside it, it would use 20. */
export function ownerPacksError(v: OwnerPacksSetting): string | null {
  return whole(v.reads_per_day, 0, 1000) ? null : 'Uploads per day must be a whole number from 0 to 1000'
}

/** The range the worker accepts (settings.Film); outside it, it would use 0.8. */
export function filmError(v: FilmSetting): string | null {
  return v.min_confidence >= 0.5 && v.min_confidence <= 1 ? null : 'How sure must be from 50 to 100 percent'
}

/** The ranges the worker accepts (settings.Art). */
export function artError(v: ArtSetting): string | null {
  if (!whole(v.per_day, 0, 90)) return 'Pictures drawn per day must be a whole number from 0 to 90'
  return whole(v.neurons_per_day, 0, 10_000) ? null : 'The drawing allowance must be a whole number from 0 to 10000'
}

/** The size that makes a pack public, as the Packs page shows it; a stored value out of range reads as the default. */
export function publishAt(v: Partial<PacksSetting> | null | undefined): number {
  const n = v?.publish_at
  return whole(n, PACK_MIN, PACK_MAX) ? n : DEFAULT_SETTINGS.packs.publish_at
}

/** The ranges the worker itself accepts (settings.py); outside them it would quietly use other numbers. */
export function stickerFitError(v: { min_score: number; stock_min_score: number; max_words: number; min_letters: number }): string | null {
  if (!whole(v.min_score, 0, 10) || !whole(v.stock_min_score, 0, 10)) return 'Scores must be whole numbers from 0 to 10'
  if (!whole(v.max_words, 1, 200)) return 'Most words must be a whole number from 1 to 200'
  if (!whole(v.min_letters, 0, 20)) return 'Smallest letters must be a whole number from 0 to 20'
  return null
}
