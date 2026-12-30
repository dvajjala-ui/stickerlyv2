// reports (user reports of stickers/packs).

import type { SupabaseClient } from '@supabase/supabase-js'
import { clone, delay, demoError, type DemoDb } from './demo/db'
import { refreshPackCountsDemo } from './shared'
import { demoTakedowns } from './takedowns'
import type { ReportAction } from '../lib/reportClock'
import type { Page, PageReq, Report, ReportStatus, TargetType, Uuid } from './types'
import { unwrap, unwrapCount } from './util'

export interface ReportsApi {
  /** Open reports oldest first (takedown SLA); resolved ones newest first. */
  list(status: ReportStatus, page: PageReq): Promise<Page<Report>>
  /** Stops the clock: an admin says they will handle it. */
  markSeen(ids: Uuid[]): Promise<void>
  /**
   * public.answer_report(): acts on what was reported, closes every open report about it (all but 'answer') and queues the
   * message for those who left an address. Resolves how many mails were queued.
   */
  answer(id: Uuid, action: ReportAction, message: string, stickerId?: Uuid | null): Promise<number>
  /** Resolves every still-open report about one target. */
  resolveTarget(targetId: Uuid, status: Exclude<ReportStatus, 'open'>): Promise<void>
  countOpen(): Promise<number>
  /**
   * Community moderation: public.restore_hidden() republishes a sticker/pack the reports hid and dismisses the open
   * reports about it, so the count starts again. Resolves false when it was no longer hidden (nothing changed).
   */
  restore(type: TargetType, id: Uuid): Promise<boolean>
}

/** Distinct reporters among reports, counted the way the auto-hide trigger counts them (no identity = one each). */
export function distinctReporters(reports: readonly Pick<Report, 'reporter'>[]): number {
  const known = new Set<string>()
  let anonymous = 0
  for (const r of reports) {
    if (r.reporter) known.add(r.reporter)
    else anonymous++
  }
  return known.size + anonymous
}

export function supabaseReports(sb: SupabaseClient): ReportsApi {
  return {
    async list(status, page) {
      const res = await sb
        .from('reports')
        .select('*', { count: 'exact' })
        .eq('status', status)
        .order(status === 'open' ? 'created_at' : 'resolved_at', { ascending: status === 'open', nullsFirst: false })
        .range(page.offset, page.offset + page.limit - 1)
      return { rows: unwrap(res, 'Load reports') as Report[], total: res.count ?? 0 }
    },

    async markSeen(ids) {
      const all = await Promise.all(ids.map((id) => sb.rpc('mark_report_seen', { p_report: id })))
      for (const res of all) unwrap(res, 'Stop the clock')
    },

    async answer(id, action, message, stickerId = null) {
      const res = await sb.rpc('answer_report', { p_report: id, p_action: action, p_message: message, p_sticker: stickerId })
      return (unwrap(res, 'Answer the report') as number | null) ?? 0
    },

    async resolveTarget(targetId, status) {
      const res = await sb
        .from('reports')
        .update({ status, resolved_at: new Date().toISOString() })
        .eq('target_id', targetId)
        .eq('status', 'open')
      unwrap(res, 'Resolve reports')
    },

    async countOpen() {
      const res = await sb.from('reports').select('id', { count: 'exact', head: true }).eq('status', 'open')
      return unwrapCount(res, 'Count reports')
    },

    async restore(type, id) {
      const res = await sb.rpc('restore_hidden', { p_type: type, p_id: id })
      return unwrap(res, 'Restore') === true
    },
  }
}

export function demoReports(db: DemoDb): ReportsApi {
  const resolve = (pred: (r: Report) => boolean, status: Exclude<ReportStatus, 'open'>) => {
    const at = new Date().toISOString()
    for (const r of db.reports) {
      if (r.status === 'open' && pred(r)) {
        r.status = status
        r.resolved_at = at
      }
    }
  }
  return {
    async list(status, page) {
      await delay(db)
      const rows = db.reports
        .filter((r) => r.status === status)
        .sort((a, b) =>
          status === 'open' ? a.created_at.localeCompare(b.created_at) : (b.resolved_at ?? '').localeCompare(a.resolved_at ?? ''),
        )
      return { rows: rows.slice(page.offset, page.offset + page.limit).map(clone), total: rows.length }
    },
    async markSeen(ids) {
      await delay(db)
      const at = new Date().toISOString()
      for (const r of db.reports) if (ids.includes(r.id) && r.status === 'open') r.first_seen_at ??= at
    },
    /** Mirrors public.answer_report() (20261230000001). */
    async answer(id, action, message, stickerId = null) {
      await delay(db)
      const r = db.reports.find((x) => x.id === id)
      if (!r) throw demoError('no such report', 'P0001')
      if (r.status !== 'open') throw demoError('this report is closed already', 'P0001')
      const about = db.reports.filter((x) => x.status === 'open' && x.target_type === r.target_type && x.target_id === r.target_id)
      const row = r.target_type === 'sticker' ? db.stickers.find((s) => s.id === r.target_id) : db.packs.find((p) => p.id === r.target_id)
      const at = new Date().toISOString()
      if (action === 'answer') {
        if (!message.trim()) throw demoError('write an answer first', 'P0001')
        r.answered_at = at
        r.first_seen_at ??= at
        return r.contact_email ? 1 : 0
      }
      if (action === 'take_down') await demoTakedowns(db).takeDown(r.target_type, r.target_id, r.reason, r.id)
      if (action === 'remove_sticker') {
        if (!stickerId || r.target_type !== 'pack' || !db.packItems.some((i) => i.pack_id === r.target_id && i.sticker_id === stickerId)) {
          throw demoError('that sticker is not in the reported pack', 'P0001')
        }
        await demoTakedowns(db).takeDown('sticker', stickerId, r.reason, r.id)
        const pack = db.packs.find((p) => p.id === r.target_id)
        if (pack?.status === 'hidden' && pack.sticker_count >= 3) pack.status = 'published'
      }
      if (action === 'keep') await this.restore(r.target_type, r.target_id)
      if (action === 'keep_down' && row?.status !== 'hidden') throw demoError('it is not hidden', 'P0001')
      for (const x of about) {
        x.status = action === 'keep' ? 'dismissed' : 'actioned'
        x.resolved_at = x.answered_at = at
        x.first_seen_at ??= at
      }
      return message.trim() ? about.filter((x) => x.contact_email).length : 0
    },
    async resolveTarget(targetId, status) {
      await delay(db)
      resolve((r) => r.target_id === targetId, status)
    },
    async countOpen() {
      return db.reports.filter((r) => r.status === 'open').length
    },
    /** Mirrors public.restore_hidden() and the hidden_republished trigger (20261204000001). */
    async restore(type, id) {
      await delay(db)
      if (type !== 'sticker' && type !== 'pack') throw demoError('bad target', 'P0001')
      const at = new Date().toISOString()
      const row = type === 'sticker' ? db.stickers.find((s) => s.id === id) : db.packs.find((p) => p.id === id)
      if (!row || row.status !== 'hidden') return false
      row.status = 'published'
      row.updated_at = at
      if (type === 'sticker') refreshPackCountsDemo(db, [id])
      else (row as { version: number }).version += 1 // packs_meta_version: a status change bumps the version
      resolve((r) => r.target_type === type && r.target_id === id, 'dismissed')
      return true
    },
  }
}
