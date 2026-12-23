import { describe, expect, it } from 'vitest'
import {
  COLLECTION_KEYS,
  SOURCE_COLLECTIONS,
  activeCollection,
  collectionUpdate,
  facetsMatch,
  type CollectionKey,
} from './sourceCatalog'

/** The URL a `collectionUpdate` patch leaves behind: owned keys the patch clears are absent. */
function paramsAfter(patch: Record<string, string | null>): URLSearchParams {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(patch)) if (value !== null) params.set(key, value)
  return params
}

describe('source collections', () => {
  it('every collection has a unique id and label', () => {
    expect(new Set(SOURCE_COLLECTIONS.map((c) => c.id)).size).toBe(SOURCE_COLLECTIONS.length)
    expect(new Set(SOURCE_COLLECTIONS.map((c) => c.label)).size).toBe(SOURCE_COLLECTIONS.length)
  })

  it('keeps the three owner-named views', () => {
    const ids = SOURCE_COLLECTIONS.map((c) => c.id)
    expect(ids).toContain('baby') // wholesome baby photos
    expect(ids).toContain('clips') // moving clips
    expect(ids).toContain('srk') // film / SRK references
    const baby = SOURCE_COLLECTIONS.find((c) => c.id === 'baby')
    expect(baby?.params).toEqual({ kind: 'baby', nsfw: 'none' }) // clean, out of the adult lane
  })

  it('every collection filters only on keys the Sources list understands', () => {
    const known = new Set<string>(COLLECTION_KEYS)
    for (const c of SOURCE_COLLECTIONS) {
      expect(Object.keys(c.params).length).toBeGreaterThan(0) // never an empty (all-matching) view
      for (const key of Object.keys(c.params)) expect(known.has(key)).toBe(true)
    }
  })

  it('applying a collection clears every owned facet and paging, then sets its own', () => {
    const clips = SOURCE_COLLECTIONS.find((c) => c.id === 'clips')!
    const patch = collectionUpdate(clips)
    expect(patch.offset).toBeNull()
    expect(patch.format).toBe('video')
    for (const key of COLLECTION_KEYS as readonly CollectionKey[]) {
      if (key === 'format') continue
      expect(patch[key]).toBeNull() // kind, nsfw, q, … all reset so the view is clean
    }
  })

  it('round-trips: the params a collection sets select that same collection', () => {
    for (const c of SOURCE_COLLECTIONS) {
      expect(activeCollection(paramsAfter(collectionUpdate(c)))?.id).toBe(c.id)
    }
  })

  it('an empty filter and a superset of a collection read as a custom view', () => {
    expect(activeCollection(new URLSearchParams())).toBeNull()
    const baby = SOURCE_COLLECTIONS.find((c) => c.id === 'baby')!
    const narrowed = paramsAfter(collectionUpdate(baby))
    narrowed.set('site', 'reddit') // one extra facet → no longer exactly the collection
    expect(activeCollection(narrowed)).toBeNull()
  })
})

describe('saved views', () => {
  it('stores only the owned filter params and finds a saved view as the active collection', async () => {
    const { collectionParams, savedCollection } = await import('./sourceCatalog')
    const params = new URLSearchParams({ region: 'south_india', label: 'savage', offset: '50', sort: 'score', id: 'x' })
    expect(collectionParams(params)).toEqual({ region: 'south_india', label: 'savage' })
    const view = savedCollection({
      id: 'r1', label: 'South savage', hint: '', params: { region: 'south_india', label: 'savage', retired: 'x' },
      created_at: '2026-12-23T00:00:00Z', updated_at: '2026-12-23T00:00:00Z',
    })
    expect(view.params).toEqual({ region: 'south_india', label: 'savage' })
    expect(activeCollection(params, [view])?.id).toBe('saved:r1')
    expect(activeCollection(params)).toBeNull()
  })

  it('the content-label views filter on the exact label', () => {
    const labelled = SOURCE_COLLECTIONS.filter((c) => ['innuendo', 'romantic', 'strong-language'].includes(c.id))
    expect(labelled.map((c) => c.params)).toEqual([{ label: 'innuendo' }, { label: 'romantic' }, { label: 'profanity' }])
  })
})

describe('film filters', () => {
  it('match the words of a title, and the exact check, year and id', () => {
    const s = { analysis: { metadata: { film: 'Hera Pheri', film_check: 'found', film_year: 2000, film_id: 'Q1' } } }
    expect(facetsMatch(s, { film: 'hera' })).toBe(true)
    expect(facetsMatch(s, { film: 'sholay' })).toBe(false)
    expect(facetsMatch(s, { filmCheck: 'found', filmYear: '2000', filmId: 'q1' })).toBe(true)
    expect(facetsMatch(s, { filmCheck: 'missing' })).toBe(false)
    expect(facetsMatch({ analysis: null }, { film: 'hera' })).toBe(false)
  })
})
