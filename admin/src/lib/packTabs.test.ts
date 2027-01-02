import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { createDemoApi } from '../api/compose'
import { seedDemoDb } from '../api/demo/fixtures'
import { supabasePacks } from '../api/packs'
import { DEFAULT_SETTINGS, PACK_STATUSES, PACK_TYPES, type PackStatus } from '../api/types'
import {
  ARCHIVED_TAB_STATUSES, PACK_TABS, PUBLISH_YOURSELF, buildProgress, draftProgress, packNote, packPill, packTab, splitByTab,
  tabOf, tabStatus,
} from './packTabs'
import { publishAt } from './settingsRules'

const PAGE = { offset: 0, limit: 500 }
const NOW = new Date('2026-12-09T06:00:00Z')

describe('pack tabs', () => {
  it('are Active packs (published), Building packs (draft) and Archived and down (the rest), in that order', () => {
    expect(PACK_TABS.map((t) => [t.label, t.status])).toEqual([
      ['Active packs', 'published'],
      ['Building packs', 'draft'],
      ['Archived and down', ['archived', 'taken_down', 'hidden']],
    ])
    expect(tabStatus('active')).toBe('published')
    expect(tabStatus('building')).toBe('draft')
    expect(tabStatus('archived')).toEqual(ARCHIVED_TAB_STATUSES)
  })

  it('read the tab from the URL, defaulting to Active packs', () => {
    expect(packTab('building')).toBe('building')
    expect(packTab('archived')).toBe('archived')
    for (const v of [undefined, null, '', 'active', 'draft', 'Building', 'hidden', 'taken_down']) expect(packTab(v)).toBe('active')
  })

  it('put every status on exactly one tab, so no pack is reachable only by its URL', () => {
    const rows = PACK_STATUSES.map((status, i) => ({ id: `p${i}`, status }))
    const split = splitByTab([...rows, { id: 'd2', status: 'draft' as PackStatus }])
    expect(split.active.map((r) => r.id)).toEqual(['p1'])
    expect(split.building.map((r) => r.id)).toEqual(['p0', 'd2'])
    expect(split.archived.map((r) => r.status)).toEqual(['archived', 'hidden', 'taken_down'])
    for (const status of PACK_STATUSES) {
      // The tab that lists a status in the database is the tab the status belongs on, and it is the only one.
      expect(PACK_TABS.filter((t) => [t.status].flat().includes(status)).map((t) => t.value)).toEqual([tabOf(status)])
    }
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

describe('building packs label', () => {
  const at = publishAt(DEFAULT_SETTINGS.packs)

  it('shows "N of 12" and when it goes public only for a series draft', () => {
    expect(draftProgress({ pack_type: 'series', sticker_count: 9 }, at)).toEqual({ text: '9 of 12', percent: 75, ready: false, hint: 'Goes public at 12 stickers' })
    expect(draftProgress({ pack_type: 'series', sticker_count: 12 }, at)).toMatchObject({ text: '12 of 12', ready: true, hint: 'Enough stickers: it goes public on the next automatic run' })
    expect(packNote({ status: 'draft', pack_type: 'series' })).toBeNull()
    expect(packPill({ status: 'draft', pack_type: 'series' })).toEqual({ label: 'Building', tone: 'warn' })
  })

  it('tells you to publish a draft of any other type yourself, with no progress, however full it is', () => {
    const others = PACK_TYPES.filter((t) => t !== 'series')
    expect(others).toEqual(['daily', 'situation', 'trend', 'manual'])
    for (const pack_type of others) {
      expect(draftProgress({ pack_type, sticker_count: 14 }, at)).toBeNull()
      expect(packNote({ status: 'draft', pack_type })).toBe('Publish it yourself: only series packs go public by themselves')
      expect(packPill({ status: 'draft', pack_type })).toEqual({ label: 'Draft', tone: 'warn' })
    }
  })
})

describe('pack row status', () => {
  it('names every status in sentence case and sends hidden packs to Reports', () => {
    expect(PACK_STATUSES.map((status) => packPill({ status, pack_type: 'series' }).label)).toEqual(['Building', 'Active', 'Archived', 'Hidden', 'Taken down'])
    expect(packPill({ status: 'taken_down', pack_type: 'manual' }).tone).toBe('danger')
    expect(packNote({ status: 'hidden', pack_type: 'series' })).toBe('Hidden by reports: restore it from Reports')
    for (const status of ['published', 'archived', 'taken_down'] as const) expect(packNote({ status, pack_type: 'manual' })).toBeNull()
  })
})

describe('pack tabs against the demo API', () => {
  it('list published packs on Active, drafts on Building and every other pack on Archived and down', async () => {
    const db = seedDemoDb({ now: NOW })
    const api = createDemoApi(db)
    const active = await api.packs.list({ status: tabStatus('active') }, PAGE)
    const building = await api.packs.list({ status: tabStatus('building') }, PAGE)
    const archived = await api.packs.list({ status: tabStatus('archived') }, PAGE)
    expect(active.total).toBe(db.packs.filter((p) => p.status === 'published').length)
    expect(building.total).toBe(db.packs.filter((p) => p.status === 'draft').length)
    expect(active.total + building.total + archived.total).toBe(db.packs.length)
    expect(active.rows.every((p) => p.status === 'published')).toBe(true)
    expect(building.rows.every((p) => p.status === 'draft')).toBe(true)
    expect(new Set(archived.rows.map((p) => p.status))).toEqual(new Set(['archived', 'taken_down', 'hidden']))
  })

  it('page, search and filter Archived and down by type, like the other tabs', async () => {
    const db = seedDemoDb({ now: NOW })
    const api = createDemoApi(db)
    const status = tabStatus('archived')
    const manual = await api.packs.list({ status, pack_type: 'manual' }, PAGE)
    expect(manual.rows.map((p) => [p.title, p.status])).toEqual([['Comic Panels', 'taken_down'], ['Monday Blues (2025)', 'archived']])
    // Savage After Dark is published, so only the hidden pack matches here.
    expect((await api.packs.list({ status, q: 'savage' }, PAGE)).rows.map((p) => [p.title, p.status])).toEqual([['Savage Replies', 'hidden']])
    const first = await api.packs.list({ status }, { offset: 0, limit: 1 })
    const second = await api.packs.list({ status }, { offset: 1, limit: 1 })
    expect(first.total).toBe(3)
    expect(second.total).toBe(3)
    expect(first.rows[0].id).not.toBe(second.rows[0].id)
  })

  it('show a building series pack with 9 published stickers as "9 of 12", and a manual draft without progress', async () => {
    const db = seedDemoDb({ now: NOW })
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
    expect(draftProgress(row!, publishAt(settings.packs))?.text).toBe('9 of 12')
    const manual = building.rows.find((p) => p.pack_type === 'manual')!
    expect(draftProgress(manual, publishAt(settings.packs))).toBeNull()
    expect(packNote(manual)).toBe(PUBLISH_YOURSELF)
  })

  it('finds community packs before pagination, using the approved proposal instead of the series name', async () => {
    const db = seedDemoDb({ now: NOW })
    const api = createDemoApi(db)
    const draft = db.packs.find((pack) => pack.status === 'draft')!
    draft.series = 'renamed-later'
    db.creatorProposals.push({
      id: draft.id, creator_id: draft.id, submitted_at: draft.created_at, title: draft.title,
      kind: draft.kind, rating: draft.rating, sticker_ids: [],
      review: { decision: 'approved', pack_id: draft.id, title: draft.title, note: null, reviewed_at: draft.created_at },
    })
    const community = await api.packs.list({ status: 'draft', source: 'community' }, { offset: 0, limit: 1 })
    expect(community.total).toBe(1)
    expect(community.rows.map((pack) => [pack.id, pack.community])).toEqual([[draft.id, true]])
    const stickerdock = await api.packs.list({ status: 'draft', source: 'stickerdock' }, PAGE)
    expect(stickerdock.total).toBe(db.packs.filter((pack) => pack.status === 'draft').length - 1)
    expect(stickerdock.rows.every((pack) => pack.id !== draft.id)).toBe(true)
  })
})

describe('Archived and down request shape (Supabase)', () => {
  it('filters the three statuses in the database, before the page limit, with the type filter and search', async () => {
    const urls: URL[] = []
    const fetch = async (input: RequestInfo | URL) => {
      urls.push(new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url))
      return new Response('[]', { status: 200, headers: { 'content-type': 'application/json', 'content-range': '*/0' } })
    }
    const sb = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
      accessToken: async () => 'test-access-token', // no auth client, no storage
      global: { fetch },
    })
    await supabasePacks(sb).list({ status: tabStatus('archived'), pack_type: 'series', q: 'mood' }, { offset: 50, limit: 50 })
    expect(urls).toHaveLength(1)
    expect(urls[0].pathname).toBe('/rest/v1/packs')
    expect(urls[0].searchParams.get('status')).toBe('in.(archived,taken_down,hidden)')
    expect(urls[0].searchParams.get('pack_type')).toBe('eq.series')
    expect(urls[0].searchParams.get('title')).toBe('ilike.%mood%')
    expect([urls[0].searchParams.get('offset'), urls[0].searchParams.get('limit')]).toEqual(['50', '50'])

    await supabasePacks(sb).list({ status: tabStatus('building') }, { offset: 0, limit: 50 })
    expect(urls[1].searchParams.get('status')).toBe('eq.draft')

    await supabasePacks(sb).list({ source: 'community' }, { offset: 50, limit: 50 })
    expect(urls[2].searchParams.get('select')).toContain('community_reviews:creator_pack_reviews!creator_pack_reviews_pack_id_fkey')
    expect(urls[2].searchParams.get('community_reviews')).toBe('not.is.null')
    expect(urls[2].searchParams.get('offset')).toBe('50')
    await supabasePacks(sb).list({ source: 'stickerdock' }, { offset: 0, limit: 50 })
    expect(urls[3].searchParams.get('community_reviews')).toBe('is.null')
  })
})
