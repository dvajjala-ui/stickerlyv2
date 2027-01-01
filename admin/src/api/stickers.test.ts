// Request shapes of the held-sticker review and the score sort, through the real supabase-js client.
// `fetch` is replaced by an in-memory fake: no network, no keys.
import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { sha256Hex } from '../lib/sha256'
import { HELD_REVIEW_BATCH, supabaseStickers } from './stickers'

interface Call {
  method: string
  url: URL
  headers: Headers
  body: unknown
}

const ids = (n: number, from = 0) =>
  Array.from({ length: n }, (_, i) => `00000000-0000-4000-8000-${String(from + i).padStart(12, '0')}`)
const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json', ...headers } })
/** The ids of a PATCH's `id=in.(…)` filter. */
const inIds = (c: Call) => (c.url.searchParams.get('id') ?? '').replace(/^in\.\(|\)$/g, '').split(',')

function fakeSupabase(respond: (call: Call) => Response) {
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
  const sb = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
    accessToken: async () => 'test-access-token', // no auth client, no storage
    global: { fetch },
  })
  return { api: supabaseStickers(sb), calls }
}

/** PostgREST twin: every id in the filter is still held unless listed in `notHeld`. */
const heldTable = (notHeld: string[] = []) => (c: Call) => json(200, inIds(c).filter((id) => !notHeld.includes(id)).map((id) => ({ id })))

describe('reviewHeld request shape (Supabase)', () => {
  it('approves with one guarded PATCH: status published, only rows still held, ids returned', async () => {
    const { api, calls } = fakeSupabase(heldTable())
    const picked = ids(3)
    const out = await api.reviewHeld(picked, 'approve')

    expect(calls).toHaveLength(1)
    const [c] = calls
    expect(c.method).toBe('PATCH')
    expect(c.url.pathname).toBe('/rest/v1/stickers')
    expect(c.url.searchParams.get('id')).toBe(`in.(${picked.join(',')})`)
    expect(c.url.searchParams.get('status')).toBe('eq.held')
    expect(c.url.searchParams.get('select')).toBe('id')
    expect(c.headers.get('prefer')).toContain('return=representation')
    // published_at is left to the stickers_search trigger, exactly like the existing Publish action
    expect(c.body).toEqual({ status: 'published' })
    expect(out).toEqual({ done: picked, notHeld: [], failed: [] })
  })

  it('rejects with the same guard and status rejected', async () => {
    const { api, calls } = fakeSupabase(heldTable())
    await api.reviewHeld(ids(2), 'reject')
    expect(calls[0].body).toEqual({ status: 'rejected' })
    expect(calls[0].url.searchParams.get('status')).toBe('eq.held')
  })

  it(`batches ${HELD_REVIEW_BATCH} ids per request, dedupes, and reports rows that were no longer held`, async () => {
    const picked = ids(HELD_REVIEW_BATCH * 2 + 20)
    const gone = [picked[3], picked[HELD_REVIEW_BATCH + 7]]
    const { api, calls } = fakeSupabase(heldTable(gone))
    const out = await api.reviewHeld([...picked, picked[0]], 'approve')

    expect(calls.map((c) => inIds(c).length)).toEqual([HELD_REVIEW_BATCH, HELD_REVIEW_BATCH, 20])
    expect(calls.flatMap(inIds)).toEqual(picked)
    expect(out.notHeld).toEqual(gone)
    expect(out.done).toEqual(picked.filter((id) => !gone.includes(id)))
    expect(out.failed).toEqual([])
  })

  it('reports a failed batch with its ids and a readable message, and still sends the other batches', async () => {
    const picked = ids(HELD_REVIEW_BATCH + 5)
    let n = 0
    const { api, calls } = fakeSupabase((c) =>
      n++ === 0 ? json(403, { code: '42501', message: 'permission denied for table stickers', details: null, hint: null }) : heldTable()(c),
    )
    const out = await api.reviewHeld(picked, 'approve')

    expect(calls).toHaveLength(2)
    expect(out.failed).toHaveLength(1)
    expect(out.failed[0].ids).toEqual(picked.slice(0, HELD_REVIEW_BATCH))
    expect(out.failed[0].message).toMatch(/^Publish held stickers: not allowed/)
    expect(out.done).toEqual(picked.slice(HELD_REVIEW_BATCH))
    expect(out.notHeld).toEqual([])
  })

  it('turns a network failure into a failed batch instead of throwing', async () => {
    const { api } = fakeSupabase(() => {
      throw new TypeError('Failed to fetch')
    })
    const out = await api.reviewHeld(ids(2), 'reject')
    expect(out.done).toEqual([])
    expect(out.failed).toEqual([{ ids: ids(2), message: expect.stringMatching(/^Reject held stickers: network error/) }])
  })

  it('sends nothing for an empty selection', async () => {
    const { api, calls } = fakeSupabase(heldTable())
    expect(await api.reviewHeld([], 'approve')).toEqual({ done: [], notHeld: [], failed: [] })
    expect(calls).toHaveLength(0)
  })
})

describe('Discover rank sort (Supabase)', () => {
  it('orders by the stored rank, best first and unranked last, then newest', async () => {
    const { api, calls } = fakeSupabase(() => json(200, [], { 'content-range': '*/0' }))
    await api.list({ status: 'published', sort: 'rank' }, { offset: 0, limit: 60 })
    expect(calls[0].url.searchParams.get('order')).toBe('rank.desc.nullslast,created_at.desc,id.asc')
  })
})

describe('where a sticker comes from (Supabase)', () => {
  it('filters by origin, and asks about a sender without changing anything', async () => {
    const { api, calls } = fakeSupabase((call) =>
      call.url.pathname.endsWith('/rpc/block_sender') ? json(200, { pseudonym: 'maker_1', blocked: false }) : json(200, [], { 'content-range': '*/0' }))
    await api.list({ origin: 'person' }, { offset: 0, limit: 60 })
    expect(calls[0].url.searchParams.get('origin')).toBe('eq.person')
    expect(await api.sender(ids(1)[0])).toEqual({ pseudonym: 'maker_1', blocked: false })
    await api.sender(ids(1)[0], true)
    expect(calls.slice(1).map((c) => (c.body as { p_on: boolean | null }).p_on)).toEqual([null, true])
  })
})

describe('words filter (Supabase)', () => {
  it('asks the database for our captions, or for stickers without one, with or without words on the picture', async () => {
    const { api, calls } = fakeSupabase(() => json(200, [], { 'content-range': '*/0' }))
    for (const words of ['ours', 'picture', 'none'] as const) await api.list({ words }, { offset: 0, limit: 60 })
    const [ours, picture, none] = calls.map((c) => c.url.searchParams)
    expect(ours.get('or')).toBe('(quality_signals->>caption_form.not.is.null,quality_signals->>caption_by.not.is.null,and(caption.not.is.null,recipe.in.(caption,cutout,remake,original)),and(caption.not.is.null,recipe.eq.motion,ai_generated.is.true))')
    for (const q of [picture, none]) {
      expect(q.get('quality_signals->>caption_form')).toBe('is.null')
      expect(q.get('quality_signals->>caption_by')).toBe('is.null')
    }
    expect(picture.get('caption')).toBe('not.is.null')
    expect(picture.get('recipe')).toBe('not.in.(caption,cutout,remake,original)')
    expect(picture.get('or')).toBe('(recipe.neq.motion,ai_generated.is.false)')
    expect(none.get('caption')).toBe('is.null')
  })
})

describe('held list request shape (Supabase)', () => {
  it('filters on held, selects every column and sorts by gate score lowest first', async () => {
    const { api, calls } = fakeSupabase(() => json(200, [], { 'content-range': '*/0' }))
    await api.list({ status: 'held', sort: 'score' }, { offset: 0, limit: 60 })

    const [c] = calls
    expect(c.method).toBe('GET')
    expect(c.url.searchParams.get('status')).toBe('eq.held')
    expect(c.url.searchParams.get('order')).toBe('quality_score.asc.nullslast,created_at.desc,id.asc')
    const select = c.url.searchParams.get('select') ?? ''
    // `*` carries the quality columns. Naming columns would fail the whole page while a migration is not applied.
    expect(select.startsWith('*,source:source_images(')).toBe(true)
  })

  it('keeps newest first as the default order of the held queue', async () => {
    const { api, calls } = fakeSupabase(() => json(200, [], { 'content-range': '*/0' }))
    await api.list({ status: 'held', sort: 'created' }, { offset: 0, limit: 60 })
    expect(calls[0].url.searchParams.get('order')).toBe('created_at.desc,id.asc')
  })
})

describe('setStatus request shape (Supabase)', () => {
  it('skips taken-down rows, returns the ids that changed and writes nothing else (N1, F3)', async () => {
    const picked = ids(3)
    const { api, calls } = fakeSupabase(() => json(200, [{ id: picked[0] }, { id: picked[2] }]))
    const done = await api.setStatus(picked, 'published')

    expect(calls).toHaveLength(1) // no pack_items re-touch: stickers_status_recount recounts and bumps the packs
    const [c] = calls
    expect(c.method).toBe('PATCH')
    expect(c.url.pathname).toBe('/rest/v1/stickers')
    expect(c.url.searchParams.get('id')).toBe(`in.(${picked.join(',')})`)
    expect(c.url.searchParams.get('status')).toBe('neq.taken_down')
    expect(c.url.searchParams.get('select')).toBe('id')
    expect(c.body).toEqual({ status: 'published' })
    expect(done).toEqual([picked[0], picked[2]])
  })

  it('sends nothing for an empty selection', async () => {
    const { api, calls } = fakeSupabase(() => json(200, []))
    expect(await api.setStatus([], 'draft')).toEqual([])
    expect(calls).toHaveLength(0)
  })
})

describe('list with several statuses (Supabase)', () => {
  it('filters the statuses in the database, before the page limit (W7)', async () => {
    const { api, calls } = fakeSupabase(() => json(200, [], { 'content-range': '*/0' }))
    await api.list({ status: ['published', 'draft'], kind: 'static', sort: 'quality' }, { offset: 0, limit: 24 })
    expect(calls[0].url.searchParams.get('status')).toBe('in.(published,draft)')
    expect(calls[0].url.searchParams.get('kind')).toBe('eq.static')
    expect(calls[0].url.searchParams.has('recipe')).toBe(false)
  })

  it('filters one recipe in the database', async () => {
    const { api, calls } = fakeSupabase(() => json(200, [], { 'content-range': '*/0' }))
    await api.list({ recipe: 'cutout' }, { offset: 0, limit: 60 })
    expect(calls[0].url.searchParams.get('recipe')).toBe('eq.cutout')
    expect(calls[0].url.searchParams.has('status')).toBe(false)
  })
})

describe('approveClip (Supabase)', () => {
  async function fixture() {
    const [id] = ids(1)
    const bytes = new Uint8Array([82, 73, 70, 70])
    const sticker = { id, status: 'draft' as const, file_path: `clip-review/${id}.webp`,
      sha256: await sha256Hex(bytes), updated_at: '2026-12-02T10:00:00Z', review_note: 'quality:low,clip_review_required' }
    return { sticker, bytes }
  }

  it('copies the private bytes and guards publication with the reviewed revision', async () => {
    const { sticker, bytes } = await fixture()
    const { api, calls } = fakeSupabase((c) => {
      if (c.method === 'GET' && c.url.pathname.includes('/sources/')) return new Response(bytes)
      if (c.method === 'POST') return json(200, { Key: c.url.pathname })
      return json(200, [{ id: sticker.id }])
    })
    await api.approveClip(sticker)
    expect(calls.map((c) => c.method)).toEqual(['GET', 'POST', 'PATCH'])
    expect(calls[0].url.pathname).toContain(`/sources/${sticker.file_path}`)
    expect(calls[1].url.pathname).toMatch(/\/stickers\/reviewed-clip\/[a-f0-9-]+\.webp$/)
    expect(calls[2].url.searchParams.get('status')).toBe('eq.draft')
    expect(calls[2].url.searchParams.get('file_path')).toBe(`eq.${sticker.file_path}`)
    expect(calls[2].url.searchParams.get('updated_at')).toBe(`eq.${sticker.updated_at}`)
    expect(calls[2].body).toEqual({ status: 'published', file_path: calls[1].url.pathname.split('/stickers/')[1], review_note: 'quality:low,clip_reviewed' })
  })

  it('leaves a concurrent edit untouched and removes the unreferenced copy', async () => {
    const { sticker, bytes } = await fixture()
    const { api, calls } = fakeSupabase((c) => {
      if (c.url.pathname.includes('/sources/')) return new Response(bytes)
      if (c.method === 'GET') return json(200, [{ file_path: sticker.file_path }])
      if (c.method === 'POST') return json(200, { Key: c.url.pathname })
      return json(200, [])
    })
    await expect(api.approveClip(sticker)).rejects.toThrow('changed elsewhere')
    expect(calls.map((c) => c.method)).toEqual(['GET', 'POST', 'PATCH', 'GET', 'DELETE'])
    const copy = calls[1].url.pathname.split('/stickers/')[1]
    expect(calls[4].body).toEqual({ prefixes: [copy] })
  })

  it('rejects mismatched private bytes before uploading', async () => {
    const { sticker } = await fixture()
    const { api, calls } = fakeSupabase(() => new Response('different bytes'))
    await expect(api.approveClip(sticker)).rejects.toThrow('integrity check')
    expect(calls.map((c) => c.method)).toEqual(['GET'])
  })

  it('keeps the published copy when the database committed before the response was lost', async () => {
    const { sticker, bytes } = await fixture()
    let publishedPath: string | undefined
    const { api, calls } = fakeSupabase((c) => {
      if (c.url.pathname.includes('/sources/')) return new Response(bytes)
      if (c.method === 'POST') return json(200, { Key: c.url.pathname })
      if (c.method === 'PATCH') {
        publishedPath = (c.body as { file_path: string }).file_path
        throw new TypeError('Failed to fetch')
      }
      return json(200, [{ file_path: publishedPath }])
    })
    await api.approveClip(sticker)
    expect(calls.map((c) => c.method)).toEqual(['GET', 'POST', 'PATCH', 'GET'])
  })
})
