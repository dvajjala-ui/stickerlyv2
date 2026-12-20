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
