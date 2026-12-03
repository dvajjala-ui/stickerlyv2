import { describe, expect, it } from 'vitest'
import { mergeSettings } from '../api/settings'
import { DEFAULT_SETTINGS } from '../api/types'
import {
  CATEGORIES_EMPTY_ERROR, CATEGORY_CATALOG, categoriesError, categoriesPayload, categoryRows, normalizeClipReview, readRecipes, recipesPayload,
} from './generationScope'

describe('categories row', () => {
  it('lists the full catalog in display order', () => {
    expect([...CATEGORY_CATALOG]).toEqual([
      'trending', 'reactions', 'funny', 'hinglish', 'movies', 'old_movies', 'songs', 'memes', 'dark',
      'relationship', 'office', 'festivals', 'baby', 'adult', 'animals',
    ])
  })

  it('saves only the checked ones, in catalog order whatever order they were ticked', () => {
    expect(categoriesPayload(['memes', 'funny', 'trending', 'adult'])).toEqual({ enabled: ['trending', 'funny', 'memes', 'adult'] })
    expect(categoriesPayload([...CATEGORY_CATALOG].reverse())).toEqual({ enabled: [...CATEGORY_CATALOG] })
  })

  it('keeps an unknown stored category after the catalog ones instead of dropping it', () => {
    expect(categoryRows(['cricket', 'funny'])).toEqual([...CATEGORY_CATALOG, 'cricket'])
    expect(categoriesPayload(['cricket', 'funny'])).toEqual({ enabled: ['funny', 'cricket'] })
  })

  it('rejects an empty selection and accepts any other', () => {
    expect(categoriesError([])).toBe(CATEGORIES_EMPTY_ERROR)
    expect(categoriesError(['funny'])).toBeNull()
  })

  it('has animals off in the install defaults', () => {
    expect(DEFAULT_SETTINGS.categories.enabled).not.toContain('animals')
    expect(DEFAULT_SETTINGS.categories.enabled).toEqual(CATEGORY_CATALOG.filter((c) => c !== 'animals'))
  })
})

describe('recipes row', () => {
  it('always carries all three keys, in a fixed order', () => {
    const row = recipesPayload({ clip: true })
    expect(row).toEqual({ motion: false, clip: true, clip_review: 'auto' })
    expect(Object.keys(row)).toEqual(['motion', 'clip', 'clip_review'])
    expect(recipesPayload({})).toEqual({ motion: false, clip: false, clip_review: 'auto' })
    expect(recipesPayload({ motion: true, clip: false, clip_review: 'always' })).toEqual({ motion: true, clip: false, clip_review: 'always' })
  })

  it('only treats a real boolean true as on', () => {
    expect(recipesPayload({ motion: 'true', clip: 1 })).toMatchObject({ motion: false, clip: false })
  })

  it('normalises unknown clip_review values to auto', () => {
    for (const bad of ['sometimes', 'ALWAYS', '', null, undefined, 7, true, {}]) expect(normalizeClipReview(bad)).toBe('auto')
    expect(normalizeClipReview('always')).toBe('always')
    expect(recipesPayload({ clip_review: 'manual' }).clip_review).toBe('auto')
  })

  it('defaults to clips on, effects off, auto review', () => {
    expect(DEFAULT_SETTINGS.recipes).toEqual({ motion: false, clip: true, clip_review: 'auto' })
  })

  it('reads a legacy two-key row without losing the defaults', () => {
    expect(readRecipes({ clip: false, motion: false }, DEFAULT_SETTINGS.recipes)).toEqual({ motion: false, clip: false, clip_review: 'auto' })
    expect(readRecipes({ motion: true }, DEFAULT_SETTINGS.recipes)).toEqual({ motion: true, clip: true, clip_review: 'auto' })
    expect(readRecipes(null, DEFAULT_SETTINGS.recipes)).toEqual(DEFAULT_SETTINGS.recipes)
  })
})

describe('mergeSettings with the generation scope rows', () => {
  const at = '2026-12-01T00:00:00.000Z'

  it('normalises a stored recipes row and keeps the missing-row defaults', () => {
    expect(mergeSettings([]).recipes).toEqual({ motion: false, clip: true, clip_review: 'auto' })
    const merged = mergeSettings([{ key: 'recipes', value: { clip: false, clip_review: 'weird', extra: 1 }, updated_at: at }])
    expect(merged.recipes).toEqual({ motion: false, clip: false, clip_review: 'auto' })
    expect(merged.updated_at.recipes).toBe(at)
  })

  it('reads the stored categories list as is', () => {
    const merged = mergeSettings([{ key: 'categories', value: { enabled: ['funny', 'animals'] }, updated_at: at }])
    expect(merged.categories.enabled).toEqual(['funny', 'animals'])
  })
})
