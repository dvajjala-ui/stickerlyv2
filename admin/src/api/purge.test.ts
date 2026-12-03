// Request shapes of "Start fresh": the guarded sticker delete, the storage removal and the pack membership read,
// through the real supabase-js client with `fetch` replaced by an in-memory fake (no network, no keys).
import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { supabasePacks } from './packs'
import { bucketFor, supabaseStickers } from './stickers'

interface Call {
  method: string
  url: URL
  headers: Headers
  body: unknown
}

const ID = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`
const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json', ...headers } })

function fake(respond: (call: Call) => Response) {
  const calls: Call[] = []
  const fetch = async (input: RequestInfo | URL, init?: RequestInit) => {
    const href = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
    const call: Call = {
      method: init?.method ?? 'GET',
      url: new URL(href),
      headers: new Headers(init?.headers),
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
    }
    calls.push(call)
    return respond(call)
  }
  const sb = createClient('https://demo-project.supabase.co', 'test-publishable-key', { accessToken: async () => 'test-access-token', global: { fetch } })
  return { sb, calls }
}

describe('stickers.purge (Supabase)', () => {
  it('deletes only the listed ids in the listed statuses, and only touches the stickers table', async () => {
    const { sb, calls } = fake((c) => json(200, (c.url.searchParams.get('id') ?? '').replace(/^in\.\(|\)$/g, '').split(',').slice(0, 2).map((id) => ({ id }))))
    const out = await supabaseStickers(sb).purge([ID(1), ID(2), ID(3)], ['published', 'draft', 'held'])
    expect(calls).toHaveLength(1)
    const [c] = calls
    expect(c.method).toBe('DELETE')
    expect(c.url.pathname).toBe('/rest/v1/stickers')
    expect(c.url.searchParams.get('id')).toBe(`in.(${ID(1)},${ID(2)},${ID(3)})`)
    expect(c.url.searchParams.get('status')).toBe('in.(published,draft,held)') // rejected / taken_down are not in it
    expect(c.url.searchParams.get('select')).toBe('id')
    expect(c.headers.get('prefer')).toContain('return=representation')
    expect(out).toEqual([ID(1), ID(2)]) // the rows really deleted, not the rows asked for
    expect(calls.some((x) => x.url.pathname.includes('takedowns'))).toBe(false)
  })

  it('sends nothing when there is nothing to delete or no status is allowed', async () => {
    const { sb, calls } = fake(() => json(200, []))
    expect(await supabaseStickers(sb).purge([], ['draft'])).toEqual([])
    expect(await supabaseStickers(sb).purge([ID(1)], [])).toEqual([])
    expect(calls).toHaveLength(0)
  })
})

describe('stickers.removeFiles (Supabase)', () => {
  it('returns only the paths storage says it removed, so a refusal is visible', async () => {
    const { sb, calls } = fake((c) => json(200, ((c.body as { prefixes: string[] }).prefixes ?? []).slice(0, 1).map((name) => ({ name }))))
    const removed = await supabaseStickers(sb).removeFiles('stickers', ['2026/12/a.webp', '2026/12/b.webp'])
    expect(calls).toHaveLength(1)
    expect(calls[0].method).toBe('DELETE')
    expect(calls[0].url.pathname).toBe('/storage/v1/object/stickers')
    expect(calls[0].body).toEqual({ prefixes: ['2026/12/a.webp', '2026/12/b.webp'] })
    expect(removed).toEqual(['2026/12/a.webp'])
  })

  it('raises a storage error instead of reporting success', async () => {
    const { sb } = fake(() => json(403, { message: 'denied', error: 'Unauthorized', statusCode: '403' }))
    await expect(supabaseStickers(sb).removeFiles('stickers', ['x.webp'])).rejects.toThrow()
  })

  it('picks the bucket from the file path: private clips are in sources, the rest in stickers', () => {
    expect(bucketFor('clip-review/a.webp')).toBe('sources')
    expect(bucketFor('2026/12/a.webp')).toBe('stickers')
    expect(bucketFor('reviewed-clip/a.webp')).toBe('stickers')
  })
})

describe('packs.links (Supabase)', () => {
  it('reads memberships in a stable order with an exact count', async () => {
    const { sb, calls } = fake(() => json(200, [{ pack_id: ID(1), sticker_id: ID(2) }], { 'content-range': '0-0/1' }))
    const page = await supabasePacks(sb).links({ offset: 0, limit: 1000 })
    expect(calls[0].url.pathname).toBe('/rest/v1/pack_items')
    expect(calls[0].url.searchParams.get('select')).toBe('pack_id,sticker_id')
    expect(calls[0].url.searchParams.get('order')).toBe('pack_id.asc,sticker_id.asc')
    expect(calls[0].headers.get('prefer')).toContain('count=exact')
    expect(page).toEqual({ rows: [{ pack_id: ID(1), sticker_id: ID(2) }], total: 1 })
  })
})
