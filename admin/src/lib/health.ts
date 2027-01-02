// The Overview's two questions: is everything working, and what needs the owner now?

import type { GradeSummary } from '../api/grades'
import type { Iso, WorkerRun } from '../api/types'
import { plural, timeAgo } from './format'
import { GRADE_TARGET } from './grading'
import { stageLabel } from './labels'

/** Scheduled runs often arrive 12 hours apart (GitHub delays them), so only a full day of silence is a problem. */
export const STALE_HOURS = 24

export interface Health {
  tone: 'ok' | 'warn' | 'danger'
  title: string
  detail: string
}

export function workerHealth(runs: readonly WorkerRun[], now: Date = new Date()): Health {
  const newest = [...runs].sort((a, b) => Date.parse(b.started_at) - Date.parse(a.started_at))
  if (!newest.length) return { tone: 'warn', title: 'No automatic runs yet', detail: 'Pictures and stickers appear after the first run.' }
  const last = `Last activity ${timeAgo(newest[0].started_at, now)}.`
  if (now.getTime() - Date.parse(newest[0].started_at) > STALE_HOURS * 3_600_000) {
    return { tone: 'danger', title: `StickerDock has not run for over ${STALE_HOURS} hours`, detail: `${last} Check on GitHub that the automatic runs are switched on.` }
  }
  // Only the newest finished run of each step counts: a failure that has since succeeded is over.
  const seen = new Set<string>()
  const failed: string[] = []
  for (const r of newest) {
    if (r.ok === null || seen.has(r.stage)) continue
    seen.add(r.stage)
    if (!r.ok) failed.push(stageLabel(r.stage))
  }
  if (failed.length) return { tone: 'danger', title: `Problem with: ${failed.join(', ')}`, detail: `${last} See the automatic runs below for the reason.` }
  return { tone: 'ok', title: 'Everything is working', detail: last }
}

/** A usual day brings pictures twice, so a day and a half without one means collecting stopped. */
export const COLLECT_QUIET_HOURS = 36
export const PACK_QUIET_HOURS = 48

/** Newest of each: null when there never was one, undefined when it could not be read. */
export interface Newest {
  lastCollected: Iso | null | undefined
  lastPack: Iso | null | undefined
}

type Quiet = Health & { to: string; action: string }

/** Runs can succeed while nothing comes in or goes out. Each warning says since when, and where to look. */
export function quietWarnings(n: Newest, now: Date = new Date()): Quiet[] {
  const quiet = (at: Iso | null, hours: number) => at === null || now.getTime() - Date.parse(at) > hours * 3_600_000
  const unread = 'Press Refresh. If this stays, something is wrong with this page.'
  const out: Quiet[] = []
  const pictures = { to: '/sources', action: 'See pictures' }
  if (n.lastCollected === undefined) {
    out.push({ tone: 'warn', title: 'Could not check for new pictures', detail: unread, ...pictures })
  } else if (quiet(n.lastCollected, COLLECT_QUIET_HOURS)) {
    out.push({
      tone: 'warn',
      title: n.lastCollected ? `No new pictures from Pinterest for over ${COLLECT_QUIET_HOURS} hours` : 'No pictures from Pinterest yet',
      detail: `${n.lastCollected ? `The last one came ${timeAgo(n.lastCollected, now)}. ` : ''}The collector may have stopped or been signed out, or StickerDock may not have fetched its pictures.`,
      ...pictures,
    })
  }
  const packs = { to: '/packs?tab=building', action: 'See packs being filled' }
  if (n.lastPack === undefined) {
    out.push({ tone: 'warn', title: 'Could not check for new packs', detail: unread, ...packs })
  } else if (quiet(n.lastPack, PACK_QUIET_HOURS)) {
    out.push({
      tone: 'warn',
      title: n.lastPack ? `No new pack for over ${PACK_QUIET_HOURS} hours` : 'No pack from StickerDock yet',
      detail: `${n.lastPack ? `The last one came out ${timeAgo(n.lastPack, now)}. ` : ''}Packs go public once enough stickers fit together.`,
      ...packs,
    })
  }
  return out
}

/** The first line of the Overview: it does not say everything works above a warning. */
export function headline(runs: Health, quiet: readonly Health[]): Health {
  return runs.tone === 'ok' && quiet.length ? { tone: 'warn', title: 'The automatic runs work, but see below', detail: runs.detail } : runs
}

export interface Attention {
  openReports: number
  /** null: could not be read (for example a migration that is not applied yet), so nothing is claimed. */
  proposals: number | null
  /** Draft packs the worker never publishes by itself. */
  ownDrafts: number | null
  failedSources: number
  grades: GradeSummary | null
}

export interface Todo {
  key: string
  text: string
  to: string
  urgent?: boolean
}

/** What only the owner can do, most urgent first. */
export function needsYou(a: Attention): Todo[] {
  const out: Todo[] = []
  if (a.openReports > 0) out.push({ key: 'reports', text: `Act on ${plural(a.openReports, 'open report')}`, to: '/reports', urgent: true })
  if (a.proposals) out.push({ key: 'proposals', text: `Review ${plural(a.proposals, 'pack')} proposed by users`, to: '/packs?tab=building' })
  if (a.ownDrafts) out.push({ key: 'drafts', text: `Publish or remove ${plural(a.ownDrafts, 'draft pack')} only you can publish`, to: '/packs?tab=building' })
  if (a.failedSources > 0) out.push({ key: 'failed', text: `Look at ${plural(a.failedSources, 'picture')} that failed`, to: '/sources?status=failed' })
  if (a.grades && (a.grades.good < GRADE_TARGET || a.grades.bad < GRADE_TARGET)) {
    const have = (n: number) => Math.min(n, GRADE_TARGET)
    out.push({ key: 'grade', text: `Grade stickers: ${have(a.grades.good)} of ${GRADE_TARGET} good, ${have(a.grades.bad)} of ${GRADE_TARGET} bad`, to: '/grade' })
  }
  return out
}
