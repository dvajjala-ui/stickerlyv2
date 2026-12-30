// Answering reports (database 20261230000001): what is sent to the database and storage, and the demo store doing the same.
import { createClient } from '@supabase/supabase-js'
import { beforeEach, describe, expect, it } from 'vitest'
import { createDemoApi, type Api } from './compose'
import type { DemoDb } from './demo/db'
import { seedDemoDb } from './demo/fixtures'
import { supabaseReports } from './reports'
import { supabaseTakedowns } from './takedowns'

function client(answer: (path: string) => unknown) {
  const calls: { path: string; body: unknown }[] = []
  const fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(input instanceof Request ? input.url : String(input)).pathname
    calls.push({ path, body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined })
    return new Response(JSON.stringify(answer(path)), { status: 200, headers: { 'content-type': 'application/json' } })
  }
  return { calls, sb: createClient('https://demo-project.supabase.co', 'test-publishable-key', { accessToken: async () => 'token', global: { fetch } }) }
}

describe('answering reports (Supabase)', () => {
  it('asks for one named action and says how many mails go out', async () => {
    const { sb, calls } = client(() => 2)
    expect(await supabaseReports(sb).answer('r1', 'remove_sticker', 'Gone.', 's1')).toBe(2)
    expect(calls).toEqual([{ path: '/rest/v1/rpc/answer_report', body: { p_report: 'r1', p_action: 'remove_sticker', p_message: 'Gone.', p_sticker: 's1' } }])
  })

  it('deletes the files of what was taken down per bucket, and counts what stayed', async () => {
    const files = [{ bucket: 'stickers', name: 'a.webp' }, { bucket: 'sounds', name: 'a.ogg' }, { bucket: 'stickers', name: 'b.webp' }]
    const { sb, calls } = client((path) => (path.includes('/rpc/') ? files : path.endsWith('/stickers') ? [{ name: 'a.webp' }] : [{ name: 'a.ogg' }]))
    expect(await supabaseTakedowns(sb).removeFiles()).toBe(1)
    expect(calls.slice(1)).toEqual([
      { path: '/storage/v1/object/stickers', body: { prefixes: ['a.webp', 'b.webp'] } },
      { path: '/storage/v1/object/sounds', body: { prefixes: ['a.ogg'] } },
    ])
  })
})

describe('answering reports (demo)', () => {
  let db: DemoDb
  let api: Api
  beforeEach(() => {
    db = seedDemoDb({ now: new Date('2026-12-30T09:30:00Z') })
    api = createDemoApi(db)
  })
  const open = (type: 'sticker' | 'pack') => db.reports.find((r) => r.status === 'open' && r.target_type === type)!

  it('seen stops the clock and closes nothing', async () => {
    const r = open('sticker')
    await api.reports.markSeen([r.id])
    expect(r.first_seen_at).toBeTruthy()
    expect(r.status).toBe('open')
  })

  it('removes one sticker out of a reported pack everywhere', async () => {
    const r = db.reports.find((x) => x.status === 'open' && x.target_type === 'pack' && db.packItems.filter((i) => i.pack_id === x.target_id).length > 3)!
    const bad = db.packItems.find((i) => i.pack_id === r.target_id)!.sticker_id
    await expect(api.reports.answer(r.id, 'remove_sticker', '', 'nope')).rejects.toThrow(/not in the reported pack/)
    await api.reports.answer(r.id, 'remove_sticker', '', bad)
    expect(db.stickers.find((s) => s.id === bad)!.status).toBe('taken_down')
    expect(db.packs.find((p) => p.id === r.target_id)!.status).not.toBe('taken_down')
    expect(db.reports.filter((x) => x.target_id === r.target_id).every((x) => x.status === 'actioned')).toBe(true)
    await expect(api.reports.answer(r.id, 'keep', '')).rejects.toThrow(/closed already/)
  })

  it('puts back a pack that is down, and mails only who left an address', async () => {
    const pack = db.packs.find((p) => p.status === 'hidden')!
    const about = db.reports.filter((r) => r.target_id === pack.id)
    about[0].contact_email = 'a@example.test'
    expect(await api.reports.answer(about[1].id, 'keep', 'It stays.')).toBe(1)
    expect(pack.status).toBe('published')
    expect(about.every((r) => r.status === 'dismissed')).toBe(true)
  })
})
