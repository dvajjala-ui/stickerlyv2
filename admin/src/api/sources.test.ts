import { createClient } from '@supabase/supabase-js'
import { describe, expect, it } from 'vitest'
import { sourceAnalysis, sourceSearchText } from '../lib/sourceCatalog'
import { seedDemoDb } from './demo/fixtures'
import { demoSources, supabaseSources } from './sources'

const page = { offset: 0, limit: 100 }

describe('source catalog', () => {
  it('combines language, format and moderation with the indexed search before pagination', async () => {
    const calls: URL[] = []
    const client = createClient('https://demo-project.supabase.co', 'test-publishable-key', {
      accessToken: async () => 'test-access-token',
      global: {
        async fetch(input) {
          calls.push(new URL(String(input)))
          return Response.json([], { headers: { 'content-range': '*/0' } })
        },
      },
    })
    const api = supabaseSources(client)
    await api.list(
      { kind: 'reaction', format: 'animated', language: 'hinglish', category: 'office', topicHint: 'Monday Panic',
        hasText: 'no', nsfw: 'unknown', minors: 'no', q: 'office panic' },
      { offset: 10, limit: 5 },
    )
    expect(calls).toHaveLength(1)
    const url = calls[0]
    expect(url.pathname).toBe('/rest/v1/source_images')
    expect(url.searchParams.get('kind')).toBe('eq.reaction')
    expect(url.searchParams.get('mime')).toBe('like.image/%')
    expect(url.searchParams.get('frames')).toBe('gt.1')
    expect(url.searchParams.get('language')).toBe('eq.hinglish')
    expect(url.searchParams.get('category')).toBe('eq.office')
    expect(url.searchParams.get('topic_hint')).toBe('eq.Monday Panic')
    expect(url.searchParams.get('has_text')).toBe('eq.false')
    expect(url.searchParams.get('nsfw')).toBe('is.null')
    expect(url.searchParams.get('minors')).toBe('eq.false')
    expect(url.searchParams.getAll('search_text')).toEqual(['ilike.%office%', 'ilike.%panic%'])
    expect(url.searchParams.get('order')).toBe('collected_at.desc,id.asc')
    expect(url.searchParams.get('offset')).toBe('10')
    expect(url.searchParams.get('limit')).toBe('5')
  })

  it('distinguishes a one-frame video, animated image, still image and unknown language in demo', async () => {
    const db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    const [video, animation, still] = db.sources
    db.sources = [video, animation, still]
    Object.assign(video, { mime: 'video/mp4', frames: 1, language: null })
    Object.assign(animation, { mime: 'image/webp', frames: 3, language: 'hinglish' })
    Object.assign(still, { mime: 'image/gif', frames: 1, language: 'none' })
    const api = demoSources(db)
    const cases = [
      { format: 'video', language: 'unknown', row: video },
      { format: 'animated', language: 'hinglish', row: animation },
      { format: 'still', language: 'none', row: still },
    ] as const
    for (const { format, language, row } of cases) {
      const result = await api.list({ format, language }, page)
      expect(result.total).toBe(1)
      expect(result.rows[0]).toMatchObject({ id: row.id, language: row.language, mood: row.mood })
    }
    expect((await api.list({ format: 'animated', language: 'unknown' }, page)).total).toBe(0)
  })

  it('uses available analysis on older rows and tolerates missing or malformed metadata', () => {
    expect(sourceAnalysis(null)).toMatchObject({ topic: null, template: null, searchWords: null })
    expect(sourceAnalysis({ template: 'classic', text: 'देर हो गई', metadata: ['old field'] })).toMatchObject({
      template: 'classic',
      text: 'देर हो गई',
      script: null,
    })
    expect(sourceAnalysis({
      reply_context: 'when the call runs long',
      metadata: {
        occasion: 'work call',
        situation: 'fallback',
        template: 'double take',
        text: 'अभी तक?',
        text_script: 'devanagari',
        search_words: ['meeting', null, ' ', 'kaam'],
      },
    })).toEqual({
      topic: 'work call',
      template: 'double take',
      replyContext: 'when the call runs long',
      text: 'अभी तक?',
      script: 'devanagari',
      searchWords: 'meeting, kaam',
      reaction: null,
      subject: null,
      region: null,
      contentLabels: null,
      film: null,
      filmCheck: null,
      dialogue: null,
      song: null,
      era: null,
    })
  })

  it('shows the film details with how sure the reader was and what Wikidata said', () => {
    expect(sourceAnalysis({
      metadata: { film: 'Hera Pheri', film_confidence: 0.9, film_check: 'found', film_year: 2000, film_id: 'Q123', dialogue: 'utha le re baba', song: 'Title track', era: '2000s' },
    })).toMatchObject({
      film: 'Hera Pheri (90% sure)',
      filmCheck: 'Found on Wikidata, 2000, Q123',
      dialogue: 'utha le re baba',
      song: 'Title track',
      era: '2000s',
    })
  })

  it('surfaces the descriptive catalog facets and indexes them for search', () => {
    const analysis = {
      metadata: { reaction: 'facepalm', subject: ['man', 'office'], region: 'north_india', content_labels: ['savage', 'innuendo'] },
    }
    expect(sourceAnalysis(analysis)).toMatchObject({
      reaction: 'facepalm',
      subject: 'man, office',
      region: 'north_india',
      contentLabels: 'savage, innuendo',
    })
    const db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    const text = sourceSearchText({ ...db.sources[0], analysis })
    for (const word of ['facepalm', 'office', 'north_india', 'savage', 'innuendo']) {
      expect(text).toContain(word)
    }
  })

  it('finds migrated provenance and analysis words within an exact intake topic', async () => {
    const db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    const [target, wrongTopic, wrongCategory, lettering] = db.sources
    db.sources = [target, wrongTopic, wrongCategory, lettering]
    for (const row of db.sources) {
      Object.assign(row, {
        topic_hint: 'Mumbai station',
        category: 'reactions',
        has_text: false,
        author: 'Rao',
        analysis: { reply_context: 'missed commute', metadata: { search_words: ['भागो'] } },
      })
    }
    wrongTopic.topic_hint = 'mumbai station'
    wrongCategory.category = 'office'
    lettering.has_text = true
    const api = demoSources(db)
    const result = await api.list({
      topicHint: 'Mumbai station', category: 'reactions', hasText: 'no', q: 'RAO commute भागो',
    }, page)
    expect(result.total).toBe(1)
    expect(result.rows[0].id).toBe(target.id)

    const withoutTopic = await api.list({ category: 'reactions', hasText: 'no', q: 'RAO commute भागो' }, page)
    expect(withoutTopic.rows.map((r) => r.id)).toEqual([target.id, wrongTopic.id])
  })
})

describe('exact facet filters and saved collections (23 Dec)', () => {
  function recordingClient(calls: URL[], body: unknown = []) {
    return createClient('https://demo-project.supabase.co', 'test-publishable-key', {
      accessToken: async () => 'test-access-token',
      global: {
        async fetch(input) {
          calls.push(new URL(String(input)))
          return Response.json(body, { headers: { 'content-range': '*/0' } })
        },
      },
    })
  }

  it('sends region, reaction, subject and content label as exact metadata filters', async () => {
    const calls: URL[] = []
    await supabaseSources(recordingClient(calls)).list(
      { region: 'south_india', reaction: '  Face Palm ', subject: 'Baby', label: 'innuendo' },
      { offset: 0, limit: 5 },
    )
    const url = calls[0]
    expect(url.searchParams.get('analysis->metadata->>region')).toBe('eq.south_india')
    expect(url.searchParams.get('analysis->metadata->>reaction')).toBe('eq.face palm')
    expect(url.searchParams.get('analysis->metadata->subject')).toBe('cs.["baby"]')
    expect(url.searchParams.get('analysis->metadata->content_labels')).toBe('cs.["innuendo"]')
    expect(url.searchParams.getAll('search_text')).toEqual([]) // exact, not a text search
  })

  it('matches facets exactly in demo, never by a word in the description', async () => {
    const db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    const [a, b] = db.sources
    db.sources = [a, b]
    a.analysis = { description: 'plain', metadata: { region: 'south_india', reaction: 'facepalm', subject: ['baby'], content_labels: ['savage'] } }
    b.analysis = { description: 'romantic innuendo south_india facepalm baby' }
    const api = demoSources(db)
    const ids = async (f: Parameters<typeof api.list>[0]) => (await api.list(f, { offset: 0, limit: 10 })).rows.map((r) => r.id)
    expect(await ids({ region: 'south_india' })).toEqual([a.id])
    expect(await ids({ reaction: 'FacePalm' })).toEqual([a.id])
    expect(await ids({ subject: 'baby' })).toEqual([a.id])
    expect(await ids({ label: 'savage' })).toEqual([a.id])
    expect(await ids({ label: 'innuendo' })).toEqual([])
  })

  it('saves, lists and removes a named view in demo; a repeated name is refused', async () => {
    const db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    const api = demoSources(db)
    const row = await api.saveCollection('  South   facepalms ', { region: 'south_india', reaction: 'facepalm' })
    expect(row.label).toBe('South facepalms')
    await expect(api.saveCollection('south FACEPALMS', {})).rejects.toThrow(/already exists/)
    await expect(api.saveCollection('   ', {})).rejects.toThrow(/name/)
    expect((await api.savedCollections()).map((c) => c.params)).toEqual([{ region: 'south_india', reaction: 'facepalm' }])
    await api.deleteCollection(row.id)
    expect(await api.savedCollections()).toEqual([])
  })

  it('reads a source intake record in demo from how the row arrived', async () => {
    const db = seedDemoDb({ now: new Date('2026-11-05T09:30:00Z') })
    const [s] = db.sources
    const [record] = await demoSources(db).intakeRecords(s.id)
    expect(record).toMatchObject({ source_id: s.id, storage_bucket: 'sources', storage_path: s.storage_path, site: s.site })
    expect(await demoSources(db).intakeRecords('missing')).toEqual([])
  })
})
