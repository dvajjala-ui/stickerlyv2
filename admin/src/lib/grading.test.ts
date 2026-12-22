import { describe, expect, it } from 'vitest'
import { gradeQueue, keyAction, swipeGrade, tally } from './grading'

const s = (id: string, file_path = `direct/${id}.webp`) => ({ id, file_path })

describe('grading', () => {
  it('counts good and bad', () => {
    expect(tally([{ grade: 'good' }, { grade: 'bad' }, { grade: 'good' }])).toEqual({ good: 2, bad: 1 })
    expect(tally([])).toEqual({ good: 0, bad: 0 })
  })

  it('leaves out graded stickers and puts skipped ones last, in the order skipped', () => {
    const queue = gradeQueue([s('a'), s('b'), s('c'), s('d')], new Set(['b']), ['c', 'a'])
    expect(queue.map((x) => x.id)).toEqual(['d', 'c', 'a'])
  })

  it('maps keys, and ignores held keys, shortcuts and typing', () => {
    expect(keyAction({ key: 'G' })).toBe('good')
    expect(keyAction({ key: 'ArrowLeft' })).toBe('bad')
    expect(keyAction({ key: 's' })).toBe('skip')
    expect(keyAction({ key: 'Backspace' })).toBe('undo')
    expect(keyAction({ key: 'x' })).toBeNull()
    expect(keyAction({ key: 'g', repeat: true })).toBeNull()
    expect(keyAction({ key: 'b', ctrlKey: true })).toBeNull()
    expect(keyAction({ key: 'b', typing: true })).toBeNull()
  })

  it('grades only a clear sideways swipe', () => {
    expect(swipeGrade(120, 10)).toBe('good')
    expect(swipeGrade(-120, 10)).toBe('bad')
    expect(swipeGrade(40, 0)).toBeNull()
    expect(swipeGrade(100, 90)).toBeNull()
  })
})
