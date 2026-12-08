import { describe, expect, it } from 'vitest'
import { mergeSettings } from '../api/settings'
import { DEFAULT_SETTINGS } from '../api/types'
import {
  CATEGORIES_EMPTY_ERROR, CATEGORY_CATALOG, categoriesError, categoriesPayload, categoryRows, readRecipes,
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
  it('defaults to clips on and still-image effects off', () => {
    expect(DEFAULT_SETTINGS.recipes).toEqual({ motion: false, clip: true })
  })

  it('only treats a real boolean as on or off, otherwise the default', () => {
    expect(readRecipes({ motion: 'true', clip: 1 }, DEFAULT_SETTINGS.recipes)).toEqual({ motion: false, clip: true })
    expect(readRecipes({ clip: false, motion: true }, DEFAULT_SETTINGS.recipes)).toEqual({ motion: true, clip: false })
    expect(readRecipes(null, DEFAULT_SETTINGS.recipes)).toEqual(DEFAULT_SETTINGS.recipes)
    expect(readRecipes([true], DEFAULT_SETTINGS.recipes)).toEqual(DEFAULT_SETTINGS.recipes)
  })

  it('keeps the retired clip_review as stored, so saving the card never drops it', () => {
    expect(readRecipes({ clip: false, clip_review: 'always' }, DEFAULT_SETTINGS.recipes)).toEqual({ motion: false, clip: false, clip_review: 'always' })
  })
})

describe('mergeSettings with the generation scope rows', () => {
  const at = '2026-12-01T00:00:00.000Z'

  it('normalises a stored recipes row and keeps the missing-row defaults', () => {
    expect(mergeSettings([]).recipes).toEqual({ motion: false, clip: true })
    const merged = mergeSettings([{ key: 'recipes', value: { clip: false, motion: 'yes', clip_review: 'always' }, updated_at: at }])
    expect(merged.recipes).toEqual({ motion: false, clip: false, clip_review: 'always' })
    expect(merged.updated_at.recipes).toBe(at)
  })

  it('reads the stored categories list as is', () => {
    const merged = mergeSettings([{ key: 'categories', value: { enabled: ['funny', 'animals'] }, updated_at: at }])
    expect(merged.categories.enabled).toEqual(['funny', 'animals'])
  })
})
