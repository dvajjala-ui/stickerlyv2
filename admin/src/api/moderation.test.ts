// Community moderation (backend/supabase/migrations/20261204000001_community_moderation.sql): the admin side of
// stickers and packs that reports hid automatically. Restore request shape through the real supabase-js client with
// an in-memory fetch (no network, no keys), and the demo store mirroring restore_hidden().
import { createClient } from '@supabase/supabase-js'
import { beforeEach, describe, expect, it } from 'vitest'
import { createDemoApi, type Api } from './compose'
import type { DemoDb } from './demo/db'
import { seedDemoDb } from './demo/fixtures'
import { distinctReporters, supabaseReports } from './reports'
import { PACK_STATUSES, STICKER_STATUSES, type Report } from './types'

const ID = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`

function fakeClient(body: unknown) {
  const calls: { method: string; url: URL; body: unknown }[] = []
  const fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
    const href = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
    calls.push({ method: init?.method ?? 'GET', url: new URL(href), body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined })
    return new Response(JSON.stringify(body), { status: 200, headers: { 'content-type': 'application/json' } })
  }
  const sb = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
    accessToken: async () => 'test-access-token',
    global: { fetch },
  })
  return { sb, calls }
}

describe('hidden status', () => {
  it('exists for stickers and packs, as in the migration', () => {
    expect(STICKER_STATUSES).toContain('hidden')
    expect(PACK_STATUSES).toContain('hidden')
  })

  it('counts distinct reporters the way the trigger does (no identity counts once each)', () => {
    const r = (reporter: string | null | undefined): Pick<Report, 'reporter'> => ({ reporter })
    expect(distinctReporters([])).toBe(0)
    expect(distinctReporters([r('a'), r('a'), r('b'), r(null), r(undefined), r('a')])).toBe(4)
  })
})

describe('reports.restore (Supabase)', () => {
  it('is one restore_hidden RPC call and reports whether anything changed', async () => {
    const yes = fakeClient(true)
    expect(await supabaseReports(yes.sb).restore('sticker', ID(4))).toBe(true)
    expect(yes.calls).toHaveLength(1)
    expect(yes.calls[0].method).toBe('POST')
    expect(yes.calls[0].url.pathname).toBe('/rest/v1/rpc/restore_hidden')
    expect(yes.calls[0].body).toEqual({ p_type: 'sticker', p_id: ID(4) })

    const no = fakeClient(false)
    expect(await supabaseReports(no.sb).restore('pack', ID(5))).toBe(false)
    expect(no.calls[0].body).toEqual({ p_type: 'pack', p_id: ID(5) })
  })
})

describe('reports.restore (demo)', () => {
  let db: DemoDb
  let api: Api
  beforeEach(() => {
    db = seedDemoDb({ now: new Date('2026-12-04T09:30:00Z') })
    api = createDemoApi(db)
  })

  const hideWithReports = (type: 'sticker' | 'pack', id: string, n: number) => {
    for (let i = 0; i < n; i++) {
      db.reports.push({
        id: ID(900 + db.reports.length), target_type: type, target_id: id, reason: 'other', details: null, status: 'open',
        created_at: new Date().toISOString(), resolved_at: null, reporter: `${i}`.padStart(64, 'a'),
      })
    }
  }

  it('republishes a hidden sticker, recounts its packs and dismisses its open reports', async () => {
    const item = db.packItems.find((i) => db.stickers.find((s) => s.id === i.sticker_id)?.status === 'published')!
    const sticker = db.stickers.find((s) => s.id === item.sticker_id)!
    const pack = db.packs.find((p) => p.id === item.pack_id)!
    const count = pack.sticker_count
    sticker.status = 'hidden'
    pack.sticker_count = count - 1
    hideWithReports('sticker', sticker.id, 5)

    expect(await api.reports.restore('sticker', sticker.id)).toBe(true)
    expect(sticker.status).toBe('published')
    expect(pack.sticker_count).toBe(count)
    const mine = db.reports.filter((r) => r.target_id === sticker.id)
    expect(mine.every((r) => r.status === 'dismissed' && r.resolved_at)).toBe(true)
    expect(await api.reports.restore('sticker', sticker.id)).toBe(false) // no longer hidden: nothing changes
  })

  it('restores packs, never touches taken-down items, and rejects a bad target', async () => {
    const pack = db.packs.find((p) => p.status === 'published')!
    const version = pack.version
    pack.status = 'hidden'
    hideWithReports('pack', pack.id, 5)
    expect(await api.reports.restore('pack', pack.id)).toBe(true)
    expect(pack.status).toBe('published')
    expect(pack.version).toBeGreaterThan(version)

    const down = db.stickers.find((s) => s.status === 'taken_down')!
    expect(await api.reports.restore('sticker', down.id)).toBe(false)
    expect(down.status).toBe('taken_down')
    await expect(api.reports.restore('bogus' as 'pack', pack.id)).rejects.toThrow(/bad target/)
  })
})
