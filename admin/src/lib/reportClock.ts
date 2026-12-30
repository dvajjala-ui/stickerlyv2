// The 24 hours of a report (owner's task 48): how much is left, what the page says about it, and the texts sent back.
import type { Report, TargetType } from '../api/types'

export type ReportAction = 'take_down' | 'remove_sticker' | 'keep_down' | 'keep' | 'answer'

const HOUR = 3_600_000

/** When the first of these reports runs out; null when none has a clock (reports from before 30 Dec 2026) or all were seen. */
export function dueAt(reports: readonly Report[]): number | null {
  const running = reports.filter((r) => r.status === 'open' && r.due_at && !r.first_seen_at && !r.answered_at)
  return running.length ? Math.min(...running.map((r) => Date.parse(r.due_at!))) : null
}

export interface ClockNote {
  text: string
  tone: 'ok' | 'warn' | 'danger' | 'ink'
}

export function clockNote(reports: readonly Report[], type: TargetType, hidden: boolean, now = Date.now()): ClockNote {
  if (hidden) return { text: type === 'pack' ? 'Pack down' : 'Sticker down', tone: 'danger' }
  const due = dueAt(reports)
  if (due === null) {
    return reports.some((r) => r.first_seen_at) ? { text: 'Seen, stays up until you decide', tone: 'ink' } : { text: 'No time limit', tone: 'ink' }
  }
  const left = due - now
  // The database looks every 10 minutes. What is still up well after that hit the daily limit of one person's reports.
  if (left <= -HOUR / 2) return { text: 'Over 24 hours, waits for you', tone: 'danger' }
  if (left <= 0) return { text: 'Goes down any minute', tone: 'danger' }
  if (left < HOUR) return { text: `${Math.max(1, Math.round(left / 60_000))} min left`, tone: 'danger' }
  const hours = Math.floor(left / HOUR)
  return { text: `${hours} hour${hours === 1 ? '' : 's'} left`, tone: hours < 6 ? 'danger' : hours < 12 ? 'warn' : 'ok' }
}

/** What runs out first is on top; then what was seen or has no clock; what is down already can wait. */
export function byUrgency<T extends { reports: readonly Report[]; hidden: boolean }>(groups: readonly T[]): T[] {
  const rank = (g: T) => (g.hidden ? 2 : dueAt(g.reports) === null ? 1 : 0)
  const first = (g: T) => dueAt(g.reports) ?? Math.min(...g.reports.map((r) => Date.parse(r.created_at)))
  return [...groups].sort((a, b) => rank(a) - rank(b) || first(a) - first(b))
}

/** What the person who reported gets to read. The admin can change every word before it goes. */
export function answerText(action: ReportAction, type: TargetType): string {
  switch (action) {
    case 'take_down':
      return `We checked your report and removed the ${type} for everybody. Thank you for telling us.`
    case 'remove_sticker':
      return 'We checked your report and removed the sticker for everybody. The rest of the pack stays. Thank you for telling us.'
    case 'keep_down':
      return `We checked your report. The ${type} stays hidden. Thank you for telling us.`
    case 'keep':
      return `We checked your report. The ${type} follows our rules, so it stays. If we missed something, report it again and tell us more.`
    case 'answer':
      return ''
  }
}
