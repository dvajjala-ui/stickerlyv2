// The Overview's two questions: is everything working, and what needs the owner now?

import type { GradeSummary } from '../api/grades'
import type { WorkerRun } from '../api/types'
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
    return { tone: 'danger', title: `StickerDock has not run for over ${STALE_HOURS} hours`, detail: `${last} Check the scheduled runs on GitHub Actions.` }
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
