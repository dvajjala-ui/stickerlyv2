// settings (jsonb key/value: publish_policy, budgets, categories, quality_gate, recipes, moderation, packs, …).

import type { SupabaseClient } from '@supabase/supabase-js'
import { clone, delay, type DemoDb } from './demo/db'
import { DEFAULT_SETTINGS, type Iso, type PackTheme, type SettingKey, type SettingValues, type SettingsBundle, type Switches } from './types'
import { unwrap } from './util'
import { readRecipes } from '../lib/generationScope'
import { policyChoice } from '../lib/settingsRules'

export interface SettingsApi {
  load(): Promise<SettingsBundle>
  save<K extends SettingKey>(key: K, value: SettingValues[K], expectedUpdatedAt?: Iso | null): Promise<Iso>
}

const staleSetting = () => new Error('This setting changed elsewhere. Copy your changes before refreshing Settings.')

function nextRevision(previous?: Iso | null): Iso {
  return new Date(Math.max(Date.now(), previous ? Date.parse(previous) + 1 : 0)).toISOString()
}

function isPackTheme(value: unknown): value is PackTheme {
  if (!value || typeof value !== 'object') return false
  const theme = value as Partial<PackTheme>
  return typeof theme.id === 'string' && typeof theme.category === 'string' && typeof theme.title === 'string'
    && (theme.description === undefined || typeof theme.description === 'string')
    && (theme.sticker_ids === undefined || (Array.isArray(theme.sticker_ids) && theme.sticker_ids.every((id) => typeof id === 'string')))
    && (theme.reactions === undefined || (Array.isArray(theme.reactions)
      && theme.reactions.every((slot) => Array.isArray(slot) && slot.length > 0 && slot.every((alias) => typeof alias === 'string'))))
}

/** Shown only, never saved from here. A missing row is off, which is what the factory and the database assume. */
function readSwitches(rows: { key: string; value: unknown }[]): Switches {
  const field = (key: string, name: string) => (rows.find((r) => r.key === key)?.value as Record<string, unknown> | null | undefined)?.[name]
  return {
    metadata: field('metadata', 'enabled') === true,
    embeddings: field('embeddings', 'enabled') === true,
    editor: field('editor', 'captions') === 'gpt',
    cloud_backup: field('cloud_backup', 'enabled') === true,
    stock: field('harvest', 'stock') === true,
  }
}

/**
 * Merges stored values over the defaults so a missing field never crashes the UI. Stored fields the admin does not
 * edit stay in the merged value, so saving a card writes them back unchanged. A stored "review" for celebrities or
 * politics reads as "publish" (owner decision 9 Dec 2026: no review rounds).
 */
export function mergeSettings(rows: { key: string; value: unknown; updated_at: Iso }[]): SettingsBundle {
  const out: SettingsBundle = { ...clone(DEFAULT_SETTINGS), updated_at: {}, switches: readSwitches(rows) }
  for (const r of rows) {
    if (!Object.hasOwn(DEFAULT_SETTINGS, r.key) || !r.value || typeof r.value !== 'object') continue
    const key = r.key as SettingKey
    out.updated_at[key] = r.updated_at
    if (key === 'pack_themes') {
      if (Array.isArray(r.value)) out.pack_themes = r.value.filter(isPackTheme).map((t) => ({ ...t, description: t.description ?? '' }))
    } else if (key === 'recipes') {
      out.recipes = readRecipes(r.value, DEFAULT_SETTINGS.recipes)
    } else {
      Object.assign(out[key], r.value)
    }
  }
  out.publish_policy.celebrities = policyChoice(out.publish_policy.celebrities)
  out.publish_policy.politics = policyChoice(out.publish_policy.politics)
  if (!['masked', 'short', 'off'].includes(out.publish_policy.gaali_captions)) out.publish_policy.gaali_captions = 'masked'
  if (typeof out.create_focus.topic !== 'string') out.create_focus.topic = ''
  if (out.create_focus.format !== 'static' && out.create_focus.format !== 'animated') delete out.create_focus.format
  if (out.create_focus.gaps !== true) delete out.create_focus.gaps
  return out
}

export function supabaseSettings(sb: SupabaseClient): SettingsApi {
  return {
    async load() {
      const res = await sb.from('settings').select('key,value,updated_at')
      return mergeSettings(unwrap(res, 'Load settings') as { key: string; value: unknown; updated_at: Iso }[])
    },
    async save(key, value, expectedUpdatedAt) {
      const updated_at = nextRevision(expectedUpdatedAt)
      const table = sb.from('settings')
      const row = { key, value, updated_at }
      if (expectedUpdatedAt === null) {
        const res = await table.insert(row)
        if (res.error?.code === '23505') throw staleSetting()
        unwrap(res, 'Save settings')
        return updated_at
      }
      if (expectedUpdatedAt !== undefined) {
        const res = await table.update({ value, updated_at }).eq('key', key).eq('updated_at', expectedUpdatedAt).select('key').maybeSingle()
        if (!unwrap(res, 'Save settings')) throw staleSetting()
        return updated_at
      }
      const res = await table.upsert(row, { onConflict: 'key' })
      unwrap(res, 'Save settings')
      return updated_at
    },
  }
}

export function demoSettings(db: DemoDb): SettingsApi {
  return {
    async load() {
      await delay(db)
      return mergeSettings(Object.entries(db.settings).map(([key, v]) => ({ key, value: v.value, updated_at: v.updated_at })))
    },
    async save(key, value, expectedUpdatedAt) {
      await delay(db)
      const slots = db.settings as Record<SettingKey, { value: unknown; updated_at: string }>
      if (expectedUpdatedAt !== undefined && (slots[key]?.updated_at ?? null) !== expectedUpdatedAt) throw staleSetting()
      const updated_at = nextRevision(expectedUpdatedAt)
      slots[key] = { value: clone(value), updated_at }
      return updated_at
    },
  }
}
