import { describe, expect, it } from 'vitest'
import { ApiError } from '../api/util'
import { pageFix } from './paging'

const page = (rows: number, total: number) => ({ rows: Array.from({ length: rows }, (_, i) => i), total })

describe('pageFix (F1/R1)', () => {
  it('stays on a page that has rows, and on the first page even when it is empty', () => {
    expect(pageFix(60, 60, page(5, 65), null)).toBeNull()
    expect(pageFix(0, 60, page(0, 0), null)).toBeNull()
    expect(pageFix(0, 60, undefined, new ApiError('Load stickers: range', 'PGRST103'))).toBeNull()
  })

  it('steps back to the last page with rows when the current page was emptied', () => {
    // 61–60 of 60: the last row of page 2 was moved away
    expect(pageFix(60, 60, page(0, 60), null)).toBe(0)
    expect(pageFix(120, 60, page(0, 100), null)).toBe(60)
    expect(pageFix(120, 60, page(0, 120), null)).toBe(60)
    expect(pageFix(180, 60, page(0, 0), null)).toBe(0)
  })

  it('goes to the first page on PostgREST 416 (range past the end), and leaves other errors alone', () => {
    expect(pageFix(240, 60, undefined, new ApiError('Load stickers: Requested range not satisfiable', 'PGRST103'))).toBe(0)
    expect(pageFix(240, 60, undefined, new ApiError('Load stickers: network error', null))).toBeNull()
    expect(pageFix(240, 60, undefined, new Error('boom'))).toBeNull()
  })

  it('waits for data', () => {
    expect(pageFix(60, 60, undefined, null)).toBeNull()
  })
})
