// The ranking signals the worker writes into source_images.prescreen (harvest.py and prescreen.py):
//   prescreen.harvest      { arm, popularity, relevance, license_risk, fit, score }   (0..1, set by the harvest collector)
//   prescreen.signal_bonus  ranking points from the harvest score and the site/topic's past yield (-1..1.5)
//   prescreen.text_bonus    ranking points for readable caption text
//   prescreen.template_of   "source:<uuid>" | "sticker:<uuid>": the near-identical picture this one is a new caption on
// Everything is read defensively: older rows have none of it, and the JSON is the worker's, not ours.

import type { Json } from '../api/types'

export interface HarvestSignals {
  score: number | null
  /** The search (topic) that found it. */
  arm: string | null
  popularity: number | null
  relevance: number | null
  licenseRisk: number | null
  fit: number | null
}

export interface TemplateOf {
  kind: 'source' | 'sticker' | 'unknown'
  id: string | null
  raw: string
}

export interface SourceSignals {
  harvest: HarvestSignals | null
  signalBonus: number | null
  textBonus: number | null
  templateOf: TemplateOf | null
}

function record(value: Json | null | undefined): Record<string, Json> | null {
  return value && typeof value === 'object' && !Array.isArray(value) ? value : null
}

function num(value: Json | undefined): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}

export function parseTemplateOf(raw: string): TemplateOf {
  const m = /^(source|sticker):(.+)$/.exec(raw)
  return m ? { kind: m[1] === 'source' ? 'source' : 'sticker', id: m[2], raw } : { kind: 'unknown', id: null, raw }
}

export function parseSignals(prescreen: Json | null | undefined): SourceSignals {
  const p = record(prescreen)
  const h = record(p?.harvest)
  const t = p?.template_of
  const template = typeof t === 'string' && t ? t : null
  return {
    harvest: h
      ? {
          score: num(h.score),
          arm: typeof h.arm === 'string' && h.arm ? h.arm : null,
          popularity: num(h.popularity),
          relevance: num(h.relevance),
          licenseRisk: num(h.license_risk),
          fit: num(h.fit),
        }
      : null,
    signalBonus: num(p?.signal_bonus),
    textBonus: num(p?.text_bonus),
    templateOf: template ? parseTemplateOf(template) : null,
  }
}

/** 0..1 signals to two decimals ("0.82"), "—" when absent. */
export function fmtSignal(n: number | null | undefined): string {
  return n === null || n === undefined ? '—' : (Math.round(n * 100) / 100).toString()
}

/** Ranking points with an explicit sign ("+0.9", "-0.3"). */
export function fmtBonus(n: number | null | undefined): string {
  if (n === null || n === undefined) return '—'
  const r = Math.round(n * 100) / 100
  return r > 0 ? `+${r}` : r.toString()
}

export type CollectorTone = 'volt' | 'info' | 'neutral'

/** How a `collector` value reads in the panel: harvest (worker), handnavigate (owner's PC), admin (uploaded here). */
export function collectorBadge(collector: string): { label: string; tone: CollectorTone; title: string } {
  if (collector === 'harvest') return { label: 'harvest', tone: 'volt', title: 'Collected by the worker\'s own harvest (Imgflip, Openverse, Wikimedia Commons)' }
  if (collector === 'handnavigate') return { label: 'handnavigate', tone: 'info', title: 'Collected by HandNavigate on the owner\'s PC' }
  if (collector === 'creator') return { label: 'user upload', tone: 'volt', title: 'Sent in by an app user, credited to their creator name' }
  if (collector === 'owner') return { label: 'pack upload', tone: 'info', title: 'Came in with a pack on the Upload packs page' }
  if (collector === 'worker-art') return { label: 'drawn', tone: 'volt', title: 'Drawn by the image model' }
  if (collector === 'admin') return { label: 'admin', tone: 'neutral', title: 'Uploaded in this panel' }
  return { label: collector || 'unknown', tone: 'neutral', title: 'Collector as reported' }
}

/** Collector filter options in the Sources page. */
export const COLLECTORS = ['creator', 'harvest', 'handnavigate', 'worker-art', 'owner', 'admin'] as const
