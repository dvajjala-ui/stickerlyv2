// Generation scope: which categories the worker may make and which animated recipes run.
// Pure helpers so the save payload shapes are unit-tested. The content-safety hard rules live in the
// worker's policy.py, not in these settings, and nothing here can weaken them.

import type { CategoriesSetting, RecipesSetting } from '../api/types'

/** Every category the worker knows, in display order. */
export const CATEGORY_CATALOG = [
  'trending', 'reactions', 'funny', 'hinglish', 'movies', 'old_movies', 'songs', 'memes', 'dark',
  'relationship', 'office', 'festivals', 'baby', 'adult', 'animals',
] as const

export const CATEGORIES_EMPTY_ERROR = 'Enable at least one category'

/** Checklist rows: the catalog first, then any other stored category so saving never drops it silently. */
export function categoryRows(...lists: (readonly string[])[]): string[] {
  const extras = [...new Set(lists.flat())].filter((c) => !(CATEGORY_CATALOG as readonly string[]).includes(c))
  return [...CATEGORY_CATALOG, ...extras]
}

/** The `categories` row to save: only the checked ones, in catalog order (unknown ones keep their relative order after). */
export function categoriesPayload(checked: readonly string[]): CategoriesSetting {
  const on = new Set(checked)
  return { enabled: categoryRows(checked).filter((c) => on.has(c)) }
}

/** null when the selection can be saved. */
export function categoriesError(checked: readonly string[]): string | null {
  return checked.length === 0 ? CATEGORIES_EMPTY_ERROR : null
}

/**
 * Stored `recipes` row merged over the defaults: a missing or wrong-typed motion/clip takes its default. Any other
 * stored key (the retired clip_review) is kept as it is, so saving the card never drops it.
 */
export function readRecipes(stored: unknown, defaults: RecipesSetting): RecipesSetting {
  const row = stored && typeof stored === 'object' && !Array.isArray(stored) ? (stored as Record<string, unknown>) : {}
  const out: RecipesSetting = {
    ...row,
    motion: typeof row.motion === 'boolean' ? row.motion : defaults.motion,
    clip: typeof row.clip === 'boolean' ? row.clip : defaults.clip,
  }
  if (row.cutout_default === true) out.cutout_default = true
  else delete out.cutout_default
  return out
}
