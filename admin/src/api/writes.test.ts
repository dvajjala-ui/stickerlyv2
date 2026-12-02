// Request shapes of source actions, take-downs and pack status changes, through the real supabase-js client.
// `fetch` is replaced by an in-memory fake: no network, no keys.
import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { supabasePacks } from './packs'
import { supabaseSources } from './sources'
import { supabaseStickers } from './stickers'
import { supabaseTakedowns } from './takedowns'

interface Call {
  method: string
  url: URL
  body: unknown
}

const ID = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`
const json = (status: number, body: unknown) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })

function fakeClient(respond: (call: Call, n: number) => Response) {
  const calls: Call[] = []
  const fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
    const href = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
    const call: Call = { method: init?.method ?? 'GET', url: new URL(href), body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined }
    calls.push(call)
    return respond(call, calls.length - 1)
  }
  const sb = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
    accessToken: async () => 'test-access-token', // no auth client, no storage
    global: { fetch },
  })
  return { sb, calls }
}

describe('sources.apply (Supabase)', () => {
  it('leaves taken-down rows and rows under a live worker lease alone, and returns what changed (W5, F3)', async () => {
    const picked = [ID(1), ID(2), ID(3)]
    const { sb, calls } = fakeClient(() => json(200, [{ id: ID(1) }, { id: ID(3) }]))
    const changed = await supabaseSources(sb).apply(picked, 'reanalyze')

    expect(calls).toHaveLength(1)
    const [c] = calls
    expect(c.method).toBe('PATCH')
    expect(c.url.pathname).toBe('/rest/v1/source_images')
    expect(c.url.searchParams.get('id')).toBe(`in.(${picked.join(',')})`)
    expect(c.url.searchParams.get('status')).toBe('neq.taken_down')
    // same lease test as claim_sources: free when never leased or the lease has run out
    expect(c.url.searchParams.get('or')).toMatch(/^\(locked_until\.is\.null,locked_until\.lt\.\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z\)$/)
    expect(c.url.searchParams.get('select')).toBe('id')
    expect(c.body).toEqual({ status: 'screened', attempts: 0, last_error: null, locked_until: null })
    expect(changed).toEqual([ID(1), ID(3)])
  })

  it('rejects with the same guards', async () => {
    const { sb, calls } = fakeClient(() => json(200, []))
    expect(await supabaseSources(sb).apply([ID(1)], 'reject')).toEqual([])
    expect(calls[0].body).toEqual({ status: 'rejected', locked_until: null })
    expect(calls[0].url.searchParams.get('or')).toMatch(/^\(locked_until\.is\.null,locked_until\.lt\./)
  })
})

describe('takedowns.takeDown (Supabase)', () => {
  it('is one RPC call: no pack_items re-touch on top of the RPC and trigger bumps (N1)', async () => {
    const { sb, calls } = fakeClient(() => new Response(null, { status: 204 }))
    await supabaseTakedowns(sb).takeDown('sticker', ID(7), 'admin:copyright')
    expect(calls).toHaveLength(1)
    expect(calls[0].method).toBe('POST')
    expect(calls[0].url.pathname).toBe('/rest/v1/rpc/take_down')
    expect(calls[0].body).toEqual({ p_type: 'sticker', p_id: ID(7), p_reason: 'admin:copyright', p_report: null })
  })
})

describe('packs.setStatus (Supabase)', () => {
  it('publishes without re-touching pack_items (N1)', async () => {
    const pack = { id: ID(9), status: 'published', published_at: '2026-12-02T10:00:00.000Z' }
    const { sb, calls } = fakeClient((c, n) => {
      if (c.method === 'PATCH') return new Response(null, { status: 204 })
      return n === 0 ? json(200, { status: 'draft', published_at: null }) : json(200, [pack])
    })
    const row = await supabasePacks(sb).setStatus(ID(9), 'published')

    expect(calls.map((c) => `${c.method} ${c.url.pathname}`)).toEqual(['GET /rest/v1/packs', 'PATCH /rest/v1/packs', 'GET /rest/v1/packs'])
    expect(calls[1].url.searchParams.get('id')).toBe(`eq.${ID(9)}`)
    expect(calls[1].body).toMatchObject({ status: 'published' })
    expect(row).toMatchObject({ id: ID(9), status: 'published' })
  })
})

describe('bulk catalogue writes (Supabase)', () => {
  it('stickers.deleteMany deletes only rows that are not taken down and returns the ids that went', async () => {
    const { sb, calls } = fakeClient(() => json(200, [{ id: ID(1) }, { id: ID(3) }]))
    const gone = await supabaseStickers(sb).deleteMany([ID(1), ID(2), ID(3)])

    expect(calls).toHaveLength(1)
    expect(calls[0].method).toBe('DELETE')
    expect(calls[0].url.pathname).toBe('/rest/v1/stickers')
    expect(calls[0].url.searchParams.get('id')).toBe(`in.(${[ID(1), ID(2), ID(3)].join(',')})`)
    expect(calls[0].url.searchParams.get('status')).toBe('neq.taken_down')
    expect(calls[0].url.searchParams.get('select')).toBe('id')
    expect(gone).toEqual([ID(1), ID(3)])
  })

  it('packs.deleteMany has the same guard', async () => {
    const { sb, calls } = fakeClient(() => json(200, [{ id: ID(5) }]))
    expect(await supabasePacks(sb).deleteMany([ID(5), ID(6)])).toEqual([ID(5)])
    expect(calls[0].method).toBe('DELETE')
    expect(calls[0].url.pathname).toBe('/rest/v1/packs')
    expect(calls[0].url.searchParams.get('status')).toBe('neq.taken_down')
  })

  it('packs.setStatusMany archives in one guarded PATCH', async () => {
    const { sb, calls } = fakeClient(() => json(200, [{ id: ID(5) }, { id: ID(6) }]))
    expect(await supabasePacks(sb).setStatusMany([ID(5), ID(6), ID(7)], 'archived')).toEqual([ID(5), ID(6)])
    expect(calls).toHaveLength(1)
    expect(calls[0].method).toBe('PATCH')
    expect(calls[0].url.searchParams.get('id')).toBe(`in.(${[ID(5), ID(6), ID(7)].join(',')})`)
    expect(calls[0].url.searchParams.get('status')).toBe('neq.taken_down')
    expect(calls[0].body).toEqual({ status: 'archived' })
  })

  it('packs.setStatusMany stamps published_at only on packs that were never published', async () => {
    const { sb, calls } = fakeClient((c) => json(200, c.url.searchParams.get('published_at') === 'is.null' ? [{ id: ID(5) }] : [{ id: ID(6) }]))
    expect(await supabasePacks(sb).setStatusMany([ID(5), ID(6)], 'published')).toEqual([ID(5), ID(6)])
    expect(calls).toHaveLength(2)
    expect(calls[0].url.searchParams.get('published_at')).toBe('is.null')
    expect(calls[0].body).toMatchObject({ status: 'published', published_at: expect.stringMatching(/^\d{4}-\d\d-\d\dT/) })
    expect(calls[1].url.searchParams.get('published_at')).toBe('not.is.null')
    expect(calls[1].body).toEqual({ status: 'published' })
  })

  it('an empty id list makes no request', async () => {
    const { sb, calls } = fakeClient(() => json(200, []))
    expect(await supabaseStickers(sb).deleteMany([])).toEqual([])
    expect(await supabasePacks(sb).setStatusMany([], 'draft')).toEqual([])
    expect(await supabasePacks(sb).deleteMany([])).toEqual([])
    expect(calls).toHaveLength(0)
  })
})
