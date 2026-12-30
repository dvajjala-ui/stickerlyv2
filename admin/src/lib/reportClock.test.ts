import { describe, expect, it } from 'vitest'
import type { Report } from '../api/types'
import { answerText, byUrgency, clockNote, dueAt } from './reportClock'

const NOW = Date.parse('2026-12-30T10:00:00Z')
const report = (hoursLeft: number | null, extra: Partial<Report> = {}): Report => ({
  id: 'r', target_type: 'sticker', target_id: 't', reason: 'other', details: null, status: 'open', resolved_at: null,
  created_at: new Date(NOW - 3_600_000).toISOString(), first_seen_at: null, answered_at: null,
  due_at: hoursLeft === null ? null : new Date(NOW + hoursLeft * 3_600_000).toISOString(), ...extra,
})
const seen = { first_seen_at: new Date(NOW).toISOString() }
const text = (r: Report[], hidden = false) => clockNote(r, 'pack', hidden, NOW).text

describe('the 24 hours of a report', () => {
  it('counts down to the first report that runs out', () => {
    expect(text([report(20), report(5.4)])).toBe('5 hours left')
    expect(text([report(1.2)])).toBe('1 hour left')
    expect(text([report(0.25)])).toBe('15 min left')
    expect(clockNote([report(20)], 'pack', false, NOW).tone).toBe('ok')
    expect(clockNote([report(5)], 'pack', false, NOW).tone).toBe('danger')
  })

  it('says when time is up, when it was seen, when it is down, and when there is no clock', () => {
    expect(text([report(-0.1)])).toBe('Goes down any minute')
    expect(text([report(-3)])).toBe('Over 24 hours, waits for you')
    expect(text([report(-3)], true)).toBe('Pack down')
    expect(text([report(5, seen)])).toMatch(/^Seen/)
    expect(text([report(5, seen), report(9)])).toBe('9 hours left')
    expect(text([report(null)])).toBe('No time limit')
    expect(dueAt([report(5, { status: 'dismissed' })])).toBeNull()
  })

  it('puts what runs out first on top and what is down already last', () => {
    const g = (key: string, hidden: boolean, ...reports: Report[]) => ({ key, hidden, reports })
    const order = byUrgency([g('down', true, report(-5)), g('seen', false, report(2, seen)), g('later', false, report(12)), g('soon', false, report(3))])
    expect(order.map((x) => x.key)).toEqual(['soon', 'later', 'seen', 'down'])
  })

  it('writes an answer for every action, and leaves a free answer empty', () => {
    expect(answerText('take_down', 'pack')).toMatch(/removed the pack/)
    expect(answerText('keep', 'sticker')).toMatch(/sticker follows our rules/)
    expect(answerText('answer', 'pack')).toBe('')
  })
})
