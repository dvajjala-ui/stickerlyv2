// "Publishing mode": one preset over the existing settings rows (publish_policy, quality_gate, recipes).
// It invents no keys and never touches the content-safety hard rules, which live in the worker's policy.py.

import type { PublishPolicy, QualityGate, RecipesSetting } from '../api/types'

export interface PublishingRows {
  publish_policy: PublishPolicy
  quality_gate: QualityGate
  recipes: RecipesSetting
}

export type PublishingMode = 'hands_off' | 'review'

/** Rows the preset writes, and only these fields of them. */
export const PUBLISHING_ROW_KEYS = ['publish_policy', 'quality_gate', 'recipes'] as const

interface Rule {
  row: (typeof PUBLISHING_ROW_KEYS)[number]
  field: string
  label: string
  /** Value in each mode. `null` = the mode leaves the field as it is. */
  hands_off: unknown
  review: unknown
}

const RULES: Rule[] = [
  { row: 'publish_policy', field: 'auto_publish', label: 'Auto-publish stickers that pass every check', hands_off: true, review: false },
  { row: 'publish_policy', field: 'min_quality', label: 'Minimum quality to auto-publish (0–10)', hands_off: 0, review: 6 },
  { row: 'publish_policy', field: 'celebrities', label: 'Celebrities (not on the protected list)', hands_off: 'publish', review: 'review' },
  { row: 'publish_policy', field: 'require_review_sites', label: 'Sites that always need review', hands_off: [], review: null },
  { row: 'quality_gate', field: 'enabled', label: 'Hold stickers that score below the quality-gate minimum', hands_off: false, review: true },
  { row: 'recipes', field: 'clip_review', label: 'Clip review', hands_off: 'auto', review: 'always' },
]

export interface ModeChange {
  row: Rule['row']
  field: string
  label: string
  from: unknown
  to: unknown
}

/** Plain wording of a setting value for the preview list. */
export function showValue(value: unknown): string {
  if (value === true) return 'on'
  if (value === false) return 'off'
  if (Array.isArray(value)) return value.length ? value.join(', ') : 'none'
  return String(value)
}

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b)

function read(rows: PublishingRows, rule: Rule): unknown {
  return (rows[rule.row] as unknown as Record<string, unknown>)[rule.field]
}

/** The fields that would change if `mode` were applied now (empty = already in that mode). */
export function modeChanges(rows: PublishingRows, mode: PublishingMode): ModeChange[] {
  const out: ModeChange[] = []
  for (const rule of RULES) {
    const to = rule[mode]
    if (to === null) continue
    const from = read(rows, rule)
    if (!same(from, to)) out.push({ row: rule.row, field: rule.field, label: rule.label, from, to })
  }
  return out
}

/** Every other field of the three rows is kept exactly as it is. */
export function applyMode(rows: PublishingRows, mode: PublishingMode): PublishingRows {
  const next: PublishingRows = { publish_policy: { ...rows.publish_policy }, quality_gate: { ...rows.quality_gate }, recipes: { ...rows.recipes } }
  for (const rule of RULES) {
    const to = rule[mode]
    if (to === null) continue
    ;(next[rule.row] as unknown as Record<string, unknown>)[rule.field] = Array.isArray(to) ? [...to] : to
  }
  return next
}

/** Which rows differ between two states, so only those are written. */
export function changedRows(before: PublishingRows, after: PublishingRows): (typeof PUBLISHING_ROW_KEYS)[number][] {
  return PUBLISHING_ROW_KEYS.filter((k) => !same(before[k], after[k]))
}

export function currentMode(rows: PublishingRows): PublishingMode | 'mixed' {
  if (modeChanges(rows, 'hands_off').length === 0) return 'hands_off'
  if (modeChanges(rows, 'review').length === 0) return 'review'
  return 'mixed'
}

/** Shown next to the controls: hands-off never relaxes the hard rules. */
export const SAFETY_NOTE =
  'The content-safety rules always apply and cannot be changed here: no sexually explicit material, no sexualising real people, ' +
  'no child in 18+ content, and protected people. Rejected and taken-down stickers stay as they are; none of these controls can publish them.'
