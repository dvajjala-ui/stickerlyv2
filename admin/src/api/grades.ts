// sticker_grades (20261223000003): the owner's good/bad grade of a finished sticker (TODO 20 F, "3 in 5 good").

import type { SupabaseClient } from '@supabase/supabase-js'
import { delay, type DemoDb } from './demo/db'
import type { Iso, Uuid } from './types'
import { unwrap } from './util'

export type Grade = 'good' | 'bad'

export interface StickerGrade {
  sticker_id: Uuid
  grade: Grade
  note: string | null
  graded_at: Iso
}

export interface GradeSummary {
  good: number
  bad: number
}

export interface GradesApi {
  get(stickerId: Uuid): Promise<StickerGrade | null>
  /** null clears the grade. */
  set(stickerId: Uuid, grade: Grade | null, note?: string | null): Promise<void>
  /** Grades given since `since` (the IST day start for "today"). */
  summary(since: Iso): Promise<GradeSummary>
  /** Every grade given so far (the Grade page skips these and counts them toward 20 and 20). */
  list(): Promise<StickerGrade[]>
}

const COLUMNS = 'sticker_id,grade,note,graded_at'

export function supabaseGrades(sb: SupabaseClient): GradesApi {
  return {
    async get(stickerId) {
      const res = await sb.from('sticker_grades').select(COLUMNS).eq('sticker_id', stickerId).maybeSingle()
      return unwrap(res, 'Load grade') as StickerGrade | null
    },
    async set(stickerId, grade, note) {
      if (grade === null) {
        unwrap(await sb.from('sticker_grades').delete().eq('sticker_id', stickerId), 'Clear grade')
        return
      }
      const row = { sticker_id: stickerId, grade, note: note?.trim() || null, graded_at: new Date().toISOString() }
      unwrap(await sb.from('sticker_grades').upsert(row, { onConflict: 'sticker_id' }), 'Save grade')
    },
    async list() {
      const res = await sb.from('sticker_grades').select(COLUMNS).order('graded_at').limit(5000)
      return unwrap(res, 'Load grades') as StickerGrade[]
    },
    async summary(since) {
      const res = await sb.from('sticker_grades').select('grade').gte('graded_at', since).limit(5000)
      const rows = unwrap(res, 'Load grades') as { grade: Grade }[]
      return { good: rows.filter((r) => r.grade === 'good').length, bad: rows.filter((r) => r.grade === 'bad').length }
    },
  }
}

export function demoGrades(db: DemoDb): GradesApi {
  return {
    async get(stickerId) {
      await delay(db)
      const row = db.grades.find((g) => g.sticker_id === stickerId)
      return row ? { ...row } : null
    },
    async set(stickerId, grade, note) {
      await delay(db)
      db.grades = db.grades.filter((g) => g.sticker_id !== stickerId)
      if (grade) db.grades.push({ sticker_id: stickerId, grade, note: note?.trim() || null, graded_at: new Date().toISOString() })
    },
    async list() {
      await delay(db)
      return db.grades.map((g) => ({ ...g }))
    },
    async summary(since) {
      await delay(db)
      const rows = db.grades.filter((g) => g.graded_at >= since)
      return { good: rows.filter((r) => r.grade === 'good').length, bad: rows.filter((r) => r.grade === 'bad').length }
    },
  }
}
