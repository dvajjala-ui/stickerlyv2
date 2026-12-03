// "Publish everything that is waiting": which draft/held stickers and draft packs may go live, and how.
// Selection is pure so it is unit-tested. Rows promote through the panel's existing single-row paths
// (setStatus for drafts, reviewHeld for held rows, approveClip for private clips), never by editing status
// directly, so the publish rules and the database's own checks still apply.

import type { StickersApi } from '../api/stickers'
import type { PackStatus, StickerRow, StickerStatus } from '../api/types'
import { runBatches } from './bulk'
import { plural } from './format'
import { PACK_MIN } from './packRules'
import { errorsOf, isPrivateClip, stickerIssues } from './stickerRules'

/** Stamped on the generic catalogue the owner archived on purpose. These rows are never bulk-published. */
export const ARCHIVE_NOTE = 'bulk-archived-2026-12-03'

/** review_note can hold several comma-joined reasons, so the stamp is matched as a whole token. */
export function hasArchiveNote(note: string | null | undefined): boolean {
  return !!note && note.split(',').some((part) => part.trim() === ARCHIVE_NOTE)
}

/** Only these two statuses are ever picked up. rejected and taken_down are never listed, whatever the caller passes. */
export const WAITING_STATUSES: StickerStatus[] = ['draft', 'held']

export type WaitingSticker = Pick<StickerRow, 'id' | 'kind' | 'rating' | 'status' | 'bytes' | 'emojis' | 'file_path' | 'caption' | 'description' | 'tags' | 'source' | 'review_note' | 'sha256' | 'updated_at'>

export interface Skipped {
  id: string
  caption: string
  reasons: string[]
}

export interface StickerPublishPlan {
  /** Draft stickers published through setStatus. */
  drafts: WaitingSticker[]
  /** Held stickers approved through reviewHeld. */
  held: WaitingSticker[]
  /** Draft private clips published through approveClip, one at a time. */
  clips: WaitingSticker[]
  /** Rows carrying the archive stamp: left alone, only counted. */
  archived: number
  /** Rows a publish rule or the clip path blocks. */
  skipped: Skipped[]
}

export const planTotal = (p: StickerPublishPlan) => p.drafts.length + p.held.length + p.clips.length

export function planStickerPublish(rows: readonly WaitingSticker[], protectedNames: readonly string[]): StickerPublishPlan {
  const plan: StickerPublishPlan = { drafts: [], held: [], clips: [], archived: 0, skipped: [] }
  const seen = new Set<string>()
  for (const r of rows) {
    if (seen.has(r.id)) continue
    seen.add(r.id)
    if (!WAITING_STATUSES.includes(r.status)) continue // rejected, taken_down and published are never touched
    if (hasArchiveNote(r.review_note)) {
      plan.archived++
      continue
    }
    const clip = isPrivateClip(r.file_path)
    // A private clip is reviewed through approveClip; the rule that demands that review is satisfied by using it.
    const reasons = errorsOf(stickerIssues(r, { protectedNames })).filter((i) => !(clip && i.code === 'clip_review')).map((i) => i.message)
    const label = r.caption || r.id.slice(0, 8)
    if (reasons.length) plan.skipped.push({ id: r.id, caption: label, reasons })
    else if (clip && r.status === 'held') plan.skipped.push({ id: r.id, caption: label, reasons: ['Held private clip: open it in the drawer to review the animation'] })
    else if (clip) plan.clips.push(r)
    else if (r.status === 'held') plan.held.push(r)
    else plan.drafts.push(r)
  }
  return plan
}

export interface PublishSummary {
  published: number
  /** Sent but left alone by the API (changed elsewhere, taken down, or hidden from this account). */
  notChanged: number
  failed: { count: number; message: string } | null
}

type PublishApi = Pick<StickersApi, 'setStatus' | 'reviewHeld' | 'approveClip'>

/** Promotes the plan in batches. A failed batch or clip is recorded and the rest still run. */
export async function runStickerPublish(api: PublishApi, plan: StickerPublishPlan): Promise<PublishSummary> {
  let published = 0
  let failedCount = 0
  let firstError = ''
  const fail = (n: number, message: string) => {
    failedCount += n
    firstError ||= message
  }

  const drafts = await runBatches(plan.drafts.map((r) => r.id), (batch) => api.setStatus(batch, 'published'))
  published += drafts.done.length
  for (const f of drafts.failed) fail(f.ids.length, f.message)

  const held = await runBatches(plan.held.map((r) => r.id), async (batch) => {
    const out = await api.reviewHeld(batch, 'approve')
    for (const f of out.failed) fail(f.ids.length, f.message)
    return out.done
  })
  published += held.done.length
  for (const f of held.failed) fail(f.ids.length, f.message)

  for (const clip of plan.clips) {
    try {
      await api.approveClip(clip)
      published++
    } catch (e) {
      fail(1, e instanceof Error ? e.message : String(e))
    }
  }
  return { published, notChanged: Math.max(0, planTotal(plan) - published - failedCount), failed: failedCount ? { count: failedCount, message: firstError } : null }
}

/** The confirm step always states the exact number of rows that will go live. */
export function stickerConfirmText(plan: StickerPublishPlan): string {
  const n = planTotal(plan)
  const parts = [`Publish ${plural(n, 'sticker')} now? ${n === 1 ? 'It goes' : 'They go'} live on Discover right away.`]
  if (plan.clips.length) parts.push(`${plural(plan.clips.length, 'private clip')} will be published without a manual look (they passed the worker's multi-frame safety analysis).`)
  if (plan.archived) parts.push(`${plan.archived} archived ${plan.archived === 1 ? 'sticker stays' : 'stickers stay'} archived.`)
  if (plan.skipped.length) parts.push(`${plan.skipped.length} will be skipped (they break a publish rule).`)
  return parts.join(' ')
}

export function stickerSummaryText(summary: PublishSummary, plan: StickerPublishPlan): string {
  const total = planTotal(plan)
  const parts = [`Published ${summary.published} of ${total}`]
  if (plan.archived) parts.push(`${plan.archived} archived left alone`)
  if (plan.skipped.length) parts.push(`${plan.skipped.length} skipped (rule)`)
  if (summary.notChanged) parts.push(`${summary.notChanged} not changed (changed elsewhere)`)
  if (summary.failed) parts.push(`${summary.failed.count} failed: ${summary.failed.message}`)
  return parts.join(' · ')
}

// ------------------------------------------------------------------ packs

export interface WaitingPack {
  id: string
  status: PackStatus
  sticker_count: number
}

export interface PackPublishPlan {
  publish: string[]
  /** Draft packs with fewer than PACK_MIN live stickers: Discover would not show them. */
  thin: number
}

/** Only `draft` packs, and only ones with enough live stickers. archived and taken_down packs are never listed. */
export function planPackPublish(rows: readonly WaitingPack[]): PackPublishPlan {
  const plan: PackPublishPlan = { publish: [], thin: 0 }
  const seen = new Set<string>()
  for (const p of rows) {
    if (seen.has(p.id) || p.status !== 'draft') continue
    seen.add(p.id)
    if (p.sticker_count >= PACK_MIN) plan.publish.push(p.id)
    else plan.thin++
  }
  return plan
}

export function packConfirmText(plan: PackPublishPlan): string {
  const n = plan.publish.length
  return `Publish ${plural(n, 'draft pack')} now? ${n === 1 ? 'It goes' : 'They go'} live on Discover right away.` +
    (plan.thin ? ` ${plan.thin} with fewer than ${PACK_MIN} live stickers will be skipped.` : '') +
    ' Archived packs stay archived.'
}
