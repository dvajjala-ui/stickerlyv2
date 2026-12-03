import { describe, expect, it } from 'vitest'
import type { Json } from '../api/types'
import { collectorBadge, fmtBonus, fmtSignal, parseSignals, parseTemplateOf } from './signals'

describe('parseSignals', () => {
  it('reads the harvest block, the bonuses and the template', () => {
    const s = parseSignals({
      harvest: { arm: 'masala chai', popularity: 0.9, relevance: 0.5, license_risk: 0.15, fit: 1, score: 0.81 },
      signal_bonus: 0.9,
      text_bonus: 0.4,
      template_of: 'source:abc-123',
    })
    expect(s.harvest).toEqual({ score: 0.81, arm: 'masala chai', popularity: 0.9, relevance: 0.5, licenseRisk: 0.15, fit: 1 })
    expect(s.signalBonus).toBe(0.9)
    expect(s.textBonus).toBe(0.4)
    expect(s.templateOf).toEqual({ kind: 'source', id: 'abc-123', raw: 'source:abc-123' })
  })

  it('tolerates rows without any of it, and junk values', () => {
    const empties: (Json | undefined)[] = [null, undefined, 5, 'x', [], {}]
    for (const empty of empties) {
      expect(parseSignals(empty)).toEqual({ harvest: null, signalBonus: null, textBonus: null, templateOf: null })
    }
    const s = parseSignals({ harvest: { score: 'high', arm: '' }, signal_bonus: null, template_of: 7 })
    expect(s.harvest).toEqual({ score: null, arm: null, popularity: null, relevance: null, licenseRisk: null, fit: null })
    expect(s.signalBonus).toBeNull()
    expect(s.templateOf).toBeNull()
  })
})

describe('parseTemplateOf', () => {
  it('splits source and sticker labels and keeps anything else as unknown', () => {
    expect(parseTemplateOf('sticker:9f')).toEqual({ kind: 'sticker', id: '9f', raw: 'sticker:9f' })
    expect(parseTemplateOf('whatever')).toEqual({ kind: 'unknown', id: null, raw: 'whatever' })
  })
})

describe('formatting', () => {
  it('rounds signals and signs bonuses', () => {
    expect(fmtSignal(0.8149)).toBe('0.81')
    expect(fmtSignal(null)).toBe('—')
    expect(fmtBonus(0.9)).toBe('+0.9')
    expect(fmtBonus(-0.3)).toBe('-0.3')
    expect(fmtBonus(0)).toBe('0')
    expect(fmtBonus(undefined)).toBe('—')
  })

  it('labels the known collectors and passes others through', () => {
    expect(collectorBadge('harvest').tone).toBe('volt')
    expect(collectorBadge('handnavigate').label).toBe('handnavigate')
    expect(collectorBadge('worker-reddit').label).toBe('worker-reddit')
    expect(collectorBadge('').label).toBe('unknown')
  })
})
