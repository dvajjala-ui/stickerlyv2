import { describe, expect, it } from 'vitest'
import { createDemoApi } from '../api/compose'
import { seedDemoDb } from '../api/demo/fixtures'
import { DEFAULT_SETTINGS, PACK_STATUSES, type PackStatus } from '../api/types'
import { PACK_TABS, buildProgress, packTab, splitByTab, tabOf, tabStatus } from './packTabs'
import { publishAt } from './settingsRules'

const PAGE = { offset: 0, limit: 500 }

describe('pack tabs', () => {
  it('are Active packs (published) and Building packs (draft), in that order', () => {
    expect(PACK_TABS.map((t) => [t.label, t.status])).toEqual([
      ['Active packs', 'published'],
      ['Building packs', 'draft'],
    ])
    expect(tabStatus('active')).toBe('published')
    expect(tabStatus('building')).toBe('draft')
  })

  it('read the tab from the URL, defaulting to Active packs', () => {
    expect(packTab('building')).toBe('building')
    for (const v of [undefined, null, '', 'active', 'draft', 'Building']) expect(packTab(v)).toBe('active')
  })

  it('split draft from published and leave every other status out', () => {
    const rows = PACK_STATUSES.map((status, i) => ({ id: `p${i}`, status }))
    const split = splitByTab([...rows, { id: 'd2', status: 'draft' as PackStatus }])
    expect(split.active.map((r) => r.id)).toEqual(['p1'])
    expect(split.building.map((r) => r.id)).toEqual(['p0', 'd2'])
    expect(split.active.every((r) => r.status === 'published')).toBe(true)
    expect(split.building.every((r) => r.status === 'draft')).toBe(true)
    for (const status of ['archived', 'hidden', 'taken_down'] as const) expect(tabOf(status)).toBeNull()
  })
})

describe('building progress', () => {
  it('reads "9 of 12" against the default public size', () => {
    const p = buildProgress(9, publishAt(DEFAULT_SETTINGS.packs))
    expect(p).toEqual({ text: '9 of 12', percent: 75, ready: false })
  })

  it('is ready at the public size and never draws past a full bar', () => {
    expect(buildProgress(12, 12)).toEqual({ text: '12 of 12', percent: 100, ready: true })
    expect(buildProgress(14, 12)).toEqual({ text: '14 of 12', percent: 100, ready: true })
    expect(buildProgress(0, 12)).toEqual({ text: '0 of 12', percent: 0, ready: false })
  })

  it('follows a changed public size and survives odd numbers', () => {
    expect(buildProgress(9, 10).text).toBe('9 of 10')
    expect(buildProgress(-2, 12).text).toBe('0 of 12')
    expect(buildProgress(Number.NaN, 12).text).toBe('0 of 12')
    expect(buildProgress(3, 0)).toMatchObject({ text: '3 of 1', ready: true })
  })
})

describe('pack tabs against the demo API', () => {
  it('list only published packs on Active and only draft packs on Building', async () => {
    const db = seedDemoDb({ now: new Date('2026-12-09T06:00:00Z') })
    const api = createDemoApi(db)
    const active = await api.packs.list({ status: tabStatus('active') }, PAGE)
    const building = await api.packs.list({ status: tabStatus('building') }, PAGE)
    expect(active.total).toBe(db.packs.filter((p) => p.status === 'published').length)
    expect(building.total).toBe(db.packs.filter((p) => p.status === 'draft').length)
    expect(active.total).toBeGreaterThan(0)
    expect(building.total).toBeGreaterThan(0)
    expect(active.rows.every((p) => p.status === 'published')).toBe(true)
    expect(building.rows.every((p) => p.status === 'draft')).toBe(true)
    // Archived packs are on neither tab.
    const archived = db.packs.filter((p) => p.status === 'archived').map((p) => p.id)
    expect(archived.length).toBeGreaterThan(0)
    expect([...active.rows, ...building.rows].some((p) => archived.includes(p.id))).toBe(false)
  })

  it('show a building pack with 9 published stickers as "9 of 12"', async () => {
    const db = seedDemoDb({ now: new Date('2026-12-09T06:00:00Z') })
    const api = createDemoApi(db)
    const live = db.stickers.filter((s) => s.status === 'published' && s.kind === 'static' && s.rating === 'general').slice(0, 9)
    expect(live).toHaveLength(9)
    const pack = await api.packs.create({
      title: 'Nine so far', description: null, kind: 'static', rating: 'general', category: 'office', pack_type: 'series',
      series: 'nine-so-far', volume: 1, cover_sticker_id: null,
    })
    await api.packs.setItems(pack.id, live.map((s) => s.id))
    const building = await api.packs.list({ status: tabStatus('building') }, PAGE)
    const row = building.rows.find((p) => p.id === pack.id)
    expect(row?.sticker_count).toBe(9)
    const settings = await api.settings.load()
    expect(buildProgress(row!.sticker_count, publishAt(settings.packs)).text).toBe('9 of 12')
  })
})
