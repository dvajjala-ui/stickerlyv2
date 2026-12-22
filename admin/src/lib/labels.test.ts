import { describe, expect, it } from 'vitest'
import { SOURCE_STATUSES, STICKER_STATUSES } from '../api/types'
import { nsfwLabel, recipeLabel, reportReasonLabel, stageLabel, statusLabel } from './labels'

describe('plain labels', () => {
  it('has words for every status, without database spellings', () => {
    for (const s of [...SOURCE_STATUSES, ...STICKER_STATUSES]) {
      expect(statusLabel(s)).toMatch(/^[A-Z]/)
      expect(statusLabel(s)).not.toContain('_')
    }
    expect(statusLabel('analyzed')).toBe('Ready to make')
  })

  it('falls back to the value itself for anything unknown', () => {
    expect(statusLabel('brand_new_state')).toBe('brand new state')
    expect(stageLabel('constructor')).toBe('constructor')
    expect(recipeLabel('cutout')).toBe('Cut-out')
    expect(reportReasonLabel('minor')).toBe('Involves a child')
    expect(nsfwLabel('none')).toBe('Clean')
  })
})
