import { describe, expect, it } from 'vitest'
import { DEFAULT_SETTINGS } from '../api/types'
import { collectError, collectSummary, harvestError, isSlug, normaliseTopics } from './collectRules'

const harvest = () => structuredClone(DEFAULT_SETTINGS.harvest)
const collect = () => structuredClone(DEFAULT_SETTINGS.collect)

describe('normaliseTopics', () => {
  it('trims, collapses spaces, drops short and repeated topics', () => {
    expect(normaliseTopics(['  masala   chai ', 'Masala Chai', 'ox', '', 'cricket stadium crowd'])).toEqual(['masala chai', 'cricket stadium crowd'])
  })

  it('caps length and count', () => {
    expect(normaliseTopics(['x'.repeat(200)])[0]).toHaveLength(80)
    const many = Array.from({ length: 60 }, (_, i) => `topic number ${i}`)
    expect(normaliseTopics(many)).toHaveLength(40)
  })
})

describe('harvestError', () => {
  it('accepts the defaults', () => {
    expect(harvestError(harvest())).toBeNull()
  })

  it('refuses out-of-range numbers, unknown providers and short topics', () => {
    expect(harvestError({ ...harvest(), daily_images: 201 })).toMatch(/0 to 200/)
    expect(harvestError({ ...harvest(), daily_images: Number.NaN })).toMatch(/0 to 200/)
    expect(harvestError({ ...harvest(), per_run: 0 })).toMatch(/1 to 30/)
    expect(harvestError({ ...harvest(), sources: [] })).toMatch(/at least one/)
    expect(harvestError({ ...harvest(), sources: ['imgflip', 'pinterest'] })).toMatch(/Providers must be/)
    expect(harvestError({ ...harvest(), topics: ['ab'] })).toMatch(/at least 3/)
    expect(harvestError({ ...harvest(), daily_images: 0 })).toBeNull()
  })
})

describe('collectError', () => {
  it('accepts the defaults', () => {
    expect(collectError(collect())).toBeNull()
  })

  it('refuses what the worker would silently clamp', () => {
    expect(collectError({ ...collect(), daily_images: 501 })).toMatch(/0 to 500/)
    expect(collectError({ ...collect(), job_size: 0 })).toMatch(/1 to 100/)
    expect(collectError({ ...collect(), topics_per_job: 11 })).toMatch(/1 to 10/)
    expect(collectError({ ...collect(), sources: [] })).toMatch(/at least one/)
    expect(collectError({ ...collect(), sources: ['Not A Slug'] })).toMatch(/short names/)
    expect(collectError({ ...collect(), sources: Array.from({ length: 9 }, (_, i) => `s${i}`) })).toMatch(/At most 8/)
    expect(collectError({ ...collect(), owner_topics: ['hi'] })).toMatch(/at least 3/)
  })
})

describe('isSlug', () => {
  it('matches the worker slug rule', () => {
    expect(isSlug('pinterest')).toBe(true)
    expect(isSlug('imgflip-2')).toBe(true)
    expect(isSlug('---')).toBe(false)
    expect(isSlug('Has Space')).toBe(false)
  })
})

describe('collectSummary', () => {
  it('says what is switched on', () => {
    expect(collectSummary(harvest(), collect())).toBe('harvest on, up to 30/day · HandNavigate plan off')
    expect(collectSummary({ ...harvest(), enabled: false }, { ...collect(), enabled: true })).toBe('harvest off · HandNavigate plan on, up to 100/day')
  })
})
