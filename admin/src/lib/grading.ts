// The owner's one-off grading job (TODO 20 F): 20 good and 20 bad stickers, the examples the sticker judge is
// measured against. Pure helpers for the Grade page.

import type { Grade, GradeSummary, StickerGrade } from '../api/grades'
import { isPrivateClip } from './stickerRules'

/** How many of each grade the judge needs. */
export const GRADE_TARGET = 20

export function tally(grades: Iterable<Pick<StickerGrade, 'grade'>>): GradeSummary {
  const out = { good: 0, bad: 0 }
  for (const g of grades) out[g.grade]++
  return out
}

/** Stickers still to grade, in the given order; skipped ones come back last. Private clips have no picture here. */
export function gradeQueue<T extends { id: string; file_path: string }>(
  stickers: readonly T[],
  graded: ReadonlySet<string>,
  skipped: readonly string[],
): T[] {
  const open = stickers.filter((s) => !graded.has(s.id) && !isPrivateClip(s.file_path))
  const at = (s: T) => skipped.indexOf(s.id)
  return [...open.filter((s) => at(s) < 0), ...open.filter((s) => at(s) >= 0).sort((a, b) => at(a) - at(b))]
}

export type GradeAction = Grade | 'skip' | 'undo'

const KEYS: Record<string, GradeAction> = {
  g: 'good', arrowright: 'good',
  b: 'bad', arrowleft: 'bad',
  s: 'skip',
  u: 'undo', backspace: 'undo',
}

export interface KeyPress {
  key: string
  ctrlKey?: boolean
  metaKey?: boolean
  altKey?: boolean
  repeat?: boolean
  /** Focus is in a text box or a list, where letters and arrows mean something else. */
  typing?: boolean
}

/** A held key never grades a run of stickers, and browser shortcuts stay the browser's. */
export function keyAction(e: KeyPress): GradeAction | null {
  if (e.ctrlKey || e.metaKey || e.altKey || e.repeat || e.typing) return null
  const key = e.key.toLowerCase()
  return Object.hasOwn(KEYS, key) ? KEYS[key] : null
}

/** A sideways swipe on the picture: right is good, left is bad. Short or mostly vertical moves do nothing. */
export function swipeGrade(dx: number, dy: number, min = 70): Grade | null {
  if (Math.abs(dx) < min || Math.abs(dx) < 1.5 * Math.abs(dy)) return null
  return dx > 0 ? 'good' : 'bad'
}
