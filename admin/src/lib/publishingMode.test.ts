import { describe, expect, it } from 'vitest'
import { DEFAULT_SETTINGS } from '../api/types'
import { applyMode, changedRows, currentMode, modeChanges, showValue, type PublishingRows } from './publishingMode'

const review = (): PublishingRows => ({
  publish_policy: { auto_publish: false, min_quality: 6, adult_lane: false, celebrities: 'review', require_review_sites: ['pinterest'] },
  quality_gate: { enabled: true, min_score: 70, vision_judge: true, judge_band: 15 },
  recipes: { motion: true, clip: false, clip_review: 'always' },
})
const defaults = (): PublishingRows =>
  structuredClone({ publish_policy: DEFAULT_SETTINGS.publish_policy, quality_gate: DEFAULT_SETTINGS.quality_gate, recipes: DEFAULT_SETTINGS.recipes })

describe('hands-off preset', () => {
  it('writes exactly the briefed values and keeps every other field', () => {
    const out = applyMode(review(), 'hands_off')
    expect(out.publish_policy).toEqual({ auto_publish: true, min_quality: 0, adult_lane: false, celebrities: 'publish', require_review_sites: [] })
    expect(out.quality_gate).toEqual({ enabled: false, min_score: 70, vision_judge: true, judge_band: 15 })
    expect(out.recipes).toEqual({ motion: true, clip: false, clip_review: 'auto' })
  })

  it('does not mutate its input and returns fresh arrays', () => {
    const before = review()
    const out = applyMode(before, 'hands_off')
    expect(before.publish_policy.require_review_sites).toEqual(['pinterest'])
    expect(out.publish_policy.require_review_sites).not.toBe(before.publish_policy.require_review_sites)
  })

  it('lists what is out of line, with from and to, and nothing once applied', () => {
    const changes = modeChanges(review(), 'hands_off')
    expect(changes.map((c) => `${c.row}.${c.field}`)).toEqual([
      'publish_policy.auto_publish', 'publish_policy.min_quality', 'publish_policy.celebrities',
      'publish_policy.require_review_sites', 'quality_gate.enabled', 'recipes.clip_review',
    ])
    expect(changes[1]).toMatchObject({ from: 6, to: 0 })
    expect(modeChanges(applyMode(review(), 'hands_off'), 'hands_off')).toEqual([])
  })

  it('the worker defaults already are hands-off', () => {
    expect(currentMode(defaults())).toBe('hands_off')
    expect(changedRows(defaults(), applyMode(defaults(), 'hands_off'))).toEqual([])
  })

  it('only the rows that changed are written', () => {
    const rows = defaults()
    rows.quality_gate.enabled = true
    expect(changedRows(rows, applyMode(rows, 'hands_off'))).toEqual(['quality_gate'])
    expect(changedRows(review(), applyMode(review(), 'hands_off'))).toEqual(['publish_policy', 'quality_gate', 'recipes'])
  })
})

describe('review mode', () => {
  it('restores the opposite settings and leaves the site list alone', () => {
    const out = applyMode(defaults(), 'review')
    expect(out.publish_policy).toMatchObject({ auto_publish: false, min_quality: 6, celebrities: 'review', require_review_sites: [] })
    expect(out.quality_gate.enabled).toBe(true)
    expect(out.recipes.clip_review).toBe('always')
    expect(currentMode(out)).toBe('review')
    expect(applyMode(review(), 'review').publish_policy.require_review_sites).toEqual(['pinterest'])
  })

  it('a partial setup is reported as a mix', () => {
    const rows = defaults()
    rows.publish_policy.min_quality = 3
    expect(currentMode(rows)).toBe('mixed')
  })
})

describe('showValue', () => {
  it('reads plainly', () => {
    expect([showValue(true), showValue(false), showValue([]), showValue(['a', 'b']), showValue(6)]).toEqual(['on', 'off', 'none', 'a, b', '6'])
  })
})
