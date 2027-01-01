// Row types of the platform tables listed in contracts/admin-actions.json. `embedding` and `search_text` are never selected.

import type { Cursor } from '../lib/keyset'

export type Uuid = string
export type Iso = string
export type Json = string | number | boolean | null | Json[] | { [key: string]: Json }

export interface PageReq {
  offset: number
  limit: number
  /** Start after this row instead of skipping `offset` rows (lib/keyset); `offset` then only numbers the page. */
  after?: Cursor
}
export interface Page<T> {
  rows: T[]
  total: number
  /** The cursor of the last row, for the lists that have one (sources, stickers, packs). */
  next?: Cursor
}

/** Filter for nullable booleans: any value, true, false or null. */
export type TriState = 'any' | 'yes' | 'no' | 'unknown'

// ------------------------------------------------------------------ sources

export const SOURCE_STATUSES = ['new', 'screened', 'analyzing', 'analyzed', 'used', 'rejected', 'failed', 'taken_down'] as const
export type SourceStatus = (typeof SOURCE_STATUSES)[number]
/** Not yet read by the worker: the statuses behind the Sources filter value `waiting`. */
export const WAITING_STATUSES: SourceStatus[] = ['new', 'screened', 'analyzing']
export const SOURCE_KINDS = ['meme', 'reaction', 'scene', 'cartoon', 'text_post', 'animal', 'baby', 'couple', 'other'] as const
export const SOURCE_FORMATS = ['still', 'animated', 'video'] as const
export type SourceFormat = (typeof SOURCE_FORMATS)[number]
export const SOURCE_LANGUAGES = ['en', 'hi', 'hinglish', 'other', 'none'] as const
export type SourceLanguage = (typeof SOURCE_LANGUAGES)[number]
export const NSFW_LEVELS = ['none', 'suggestive', 'explicit'] as const
export type Nsfw = (typeof NSFW_LEVELS)[number]

export interface SourceImage {
  id: Uuid
  sha256: string
  phash: string | null
  storage_path: string
  mime: string
  width: number | null
  height: number | null
  bytes: number
  frames: number
  duration_ms: number
  site: string
  source_url: string | null
  page_url: string | null
  author: string | null
  license: string | null
  collector: string
  topic_hint: string | null
  collected_at: Iso
  status: SourceStatus
  attempts: number
  locked_until: Iso | null
  last_error: string | null
  prescreen: Json | null
  prescreen_score: number | null
  ocr_text: string | null
  analysis: Json | null
  kind: string | null
  has_text: boolean | null
  language: string | null
  category: string | null
  mood: string[]
  tags: string[]
  emojis: string[]
  description: string | null
  nsfw: Nsfw | null
  minors: boolean | null
  real_person: boolean | null
  public_figure: string | null
  sticker_score: number | null
  analyzed_at: Iso | null
  created_at: Iso
  updated_at: Iso
}

export const SOURCE_COLUMNS = [
  'id', 'sha256', 'phash', 'storage_path', 'mime', 'width', 'height', 'bytes', 'frames', 'duration_ms', 'site',
  'source_url', 'page_url', 'author', 'license', 'collector', 'topic_hint', 'collected_at', 'status', 'attempts',
  'locked_until', 'last_error', 'prescreen', 'prescreen_score', 'ocr_text', 'analysis', 'kind', 'has_text', 'language',
  'category', 'mood', 'tags', 'emojis', 'description', 'nsfw', 'minors', 'real_person', 'public_figure',
  'sticker_score', 'analyzed_at', 'created_at', 'updated_at',
] as const satisfies readonly (keyof SourceImage)[]

/** Columns for grid views (no JSON blobs). */
export const SOURCE_LIST_COLUMNS = [
  'id', 'sha256', 'storage_path', 'mime', 'width', 'height', 'bytes', 'frames', 'site', 'source_url', 'author',
  'license', 'collector', 'topic_hint', 'collected_at', 'status', 'kind', 'has_text', 'category', 'tags', 'nsfw',
  'minors', 'real_person', 'public_figure', 'sticker_score', 'prescreen_score', 'description', 'analyzed_at',
  'last_error', 'page_url', 'language', 'mood',
] as const satisfies readonly (keyof SourceImage)[]
export type SourceSummary = Pick<SourceImage, (typeof SOURCE_LIST_COLUMNS)[number]>

export type SourceSort = 'collected' | 'score' | 'analyzed'
export interface SourceFilter {
  status?: SourceStatus | 'waiting'
  site?: string
  /** harvest | handnavigate | admin | creator (the `collector` column). */
  collector?: string
  kind?: string
  format?: SourceFormat
  language?: SourceLanguage | 'unknown'
  category?: string
  topicHint?: string
  /** Exact matches on the metadata stage's facets (analysis.metadata): one region, one reaction word, one subject
   * word, one content label. Unlike `q` these never match a word that merely appears in the description. */
  region?: string
  reaction?: string
  subject?: string
  label?: string
  /** Words of the film's title, and what the Wikidata check said about it. */
  film?: string
  filmCheck?: string
  filmYear?: string
  filmId?: string
  nsfw?: Nsfw | 'unknown'
  minors?: TriState
  hasText?: TriState
  scoreMin?: number
  scoreMax?: number
  q?: string
  sort?: SourceSort
}

/** A row of public.source_collections: an admin-saved name for a set of Sources-page filter params. */
export interface SavedSourceCollection {
  id: Uuid
  label: string
  hint: string
  params: Record<string, string>
  created_at: Iso
  updated_at: Iso
}

/** A row of public.source_intake_records: how one source arrived (20261223000001_source_catalog_records.sql). */
export interface SourceIntakeRecord {
  id: Uuid
  source_id: Uuid | null
  sha256: string
  storage_bucket: string
  storage_path: string
  site: string
  collector: string
  source_url: string | null
  page_url: string | null
  author: string | null
  license: string | null
  topic_hint: string | null
  collected_at: Iso
  recorded_at: Iso
}

/** What a collected source became; the input of the per-site yield table. */
export type SourceOutcome = Pick<SourceImage, 'site' | 'collector' | 'status' | 'topic_hint' | 'collected_at'>

export type UploadOutcome =
  | { status: 'created'; id: Uuid; path: string }
  | { status: 'duplicate'; id: Uuid }
  | { status: 'blocked'; reason: string }

// ------------------------------------------------------------------ stickers

/**
 * Owner decision 9 Dec 2026: no review rounds. The worker publishes every sticker straight away, except ones its fixed
 * rules block, which stay `rejected` with the reason in `review_note`.
 * `draft` and `held` are only on older rows (held = scored below the old quality gate minimum); the admin offers
 * Publish or Take down for them, nothing else.
 * `hidden` = community moderation (20261204000001): unpublished automatically once enough distinct people reported
 * it (settings.moderation.auto_hide_reports, default 3). Only the database sets it; an admin restores it
 * (→ published) or takes it down. Since 10 Dec 2026 a sticker can also be hidden for quality: the 70 live stickers
 * the worker's "is it a sticker?" check would have kept back were hidden that day. `hidden_reason` says which.
 */
export const STICKER_STATUSES = ['draft', 'held', 'published', 'hidden', 'rejected', 'taken_down'] as const
export type StickerStatus = (typeof STICKER_STATUSES)[number]
export type StickerKind = 'static' | 'animated'
export type Rating = 'general' | 'adult'
export const RECIPES = ['direct', 'caption', 'cutout', 'motion', 'remake', 'original', 'upload'] as const
export type Recipe = (typeof RECIPES)[number]

export interface Credit {
  site?: string | null
  url?: string | null
  author?: string | null
  license?: string | null
}

/** Where a sticker comes from (20261230000002): made by us, made from a picture found on the web, or sent in by a person. */
export const ORIGINS = ['ours', 'collected', 'person'] as const
export type Origin = (typeof ORIGINS)[number]

/** Who sent in a sticker: only their made-up name, never an account. */
export interface Sender {
  pseudonym: string
  blocked: boolean
}

export interface Sticker extends Partial<Record<StickerDetail, string | null>> {
  id: Uuid
  /** How sure the reader was of the film, 0 to 1. Null with a film: an admin typed it, so it is certain. */
  film_confidence?: number | null
  source_id: Uuid | null
  /** Absent while its migration is not applied. */
  origin?: Origin
  recipe: Recipe
  kind: StickerKind
  rating: Rating
  category: string
  caption: string | null
  language: string | null
  tags: string[]
  emojis: string[]
  description: string | null
  file_path: string
  sha256: string
  phash: string | null
  bytes: number
  ai_generated: boolean
  credit: Credit | null
  /** AI sticker score of the source, 0–10. */
  quality: number | null
  trend_id: Uuid | null
  status: StickerStatus
  review_note: string | null
  /** Why a hidden sticker is hidden: 'reports' (community reports), or a worker reason code such as
   *  'not_a_sticker:model_skip' (hidden for quality, 10 Dec 2026). Null unless status is `hidden`. */
  hidden_reason?: string | null
  published_at: Iso | null
  created_at: Iso
  updated_at: Iso
  /** Worker quality gate, 0–100 (null: made before the gate, or not made by the worker). */
  quality_score: number | null
  /** Machine-readable gate reasons, worst first: blurry, tiny_subject, judge:<issue>, … */
  quality_reasons: string[]
  /** Gate measurements (coverage, sharpness, caption contrast, duplicate match, timing, judge). */
  quality_signals: Json | null
  /** pHash of the finished sticker's visible area (`phash` is the source's). */
  render_phash: string | null
  /** Discover rank, 0–30: 10 for words on it, 10 when the AI chose the picture, plus the AI's 0–10 sticker score
   *  (null: no score to read; Discover counts it as 15). */
  rank: number | null
  /** People who saved, added to WhatsApp or shared it in the last 7 days (anonymous; refreshed each worker run). */
  uses_7d: number
}

/** What a sticker knows about its picture (20261224000005). Absent from a row while that migration is not applied. */
export const STICKER_DETAILS = ['film', 'dialogue', 'song', 'era', 'occasion', 'reaction', 'situation', 'picture_text'] as const
export type StickerDetail = (typeof STICKER_DETAILS)[number]

/** Safety/provenance flags of a sticker's source, embedded with each sticker. */
export type SourceFlags = Pick<
  SourceImage,
  'id' | 'site' | 'source_url' | 'page_url' | 'author' | 'license' | 'nsfw' | 'minors' | 'real_person' | 'public_figure'
>
export const SOURCE_FLAG_COLUMNS = [
  'id', 'site', 'source_url', 'page_url', 'author', 'license', 'nsfw', 'minors', 'real_person', 'public_figure',
] as const satisfies readonly (keyof SourceFlags)[]

export interface StickerRow extends Sticker {
  source: SourceFlags | null
}

/** `score` = quality gate score, lowest first; every other sort is highest/newest first. */
/** `rank`: Discover's stored rank, best first (the app adds freshness and the week's uses on top). */
export type StickerSort = 'created' | 'published' | 'rank' | 'quality' | 'size' | 'score'
export interface StickerFilter {
  /** One status, or any of several (filtered by the database, so paging stays right). */
  status?: StickerStatus | StickerStatus[]
  category?: string
  rating?: Rating
  kind?: StickerKind
  recipe?: Recipe
  origin?: Origin
  excludeRecipe?: Recipe
  /** Who wrote the caption: 'gpt' (the GPT editor) or 'ai' (the worker's own writer). */
  captionBy?: 'gpt' | 'ai'
  /** Whose words are on the sticker (lib/reasons stickerWords). */
  words?: 'ours' | 'picture' | 'none'
  /** Words each of these fields must hold (a decade for `era`). */
  details?: Partial<Record<StickerDetail, string>>
  /** Has a film that counts, one the reader was unsure of, or none. */
  filmSure?: 'sure' | 'unsure' | 'none'
  q?: string
  excludeIds?: Uuid[]
  sort?: StickerSort
}

export type StickerPatch = Partial<
  Pick<Sticker, 'caption' | 'tags' | 'emojis' | 'category' | 'rating' | 'ai_generated' | 'review_note' | 'description' | 'film_confidence' | StickerDetail>
>

/** Review of held stickers: approve = publish (published_at is set on first publish), reject = rejected. */
export type HeldDecision = 'approve' | 'reject'
export const HELD_DECISION_STATUS = { approve: 'published', reject: 'rejected' } as const satisfies Record<HeldDecision, StickerStatus>

/** Per-sticker result of a held review; every requested id lands in exactly one bucket. */
export interface HeldReviewOutcome {
  /** Were held and changed. */
  done: Uuid[]
  /** No longer held when the request ran (approved, rejected or taken down elsewhere, or gone); left as they are. */
  notHeld: Uuid[]
  /** Requests that failed, with the ids each one covered (nothing changed for them). */
  failed: { ids: Uuid[]; message: string }[]
}

// ------------------------------------------------------------------ packs

export const PACK_TYPES = ['daily', 'series', 'situation', 'trend', 'manual'] as const
export type PackType = (typeof PACK_TYPES)[number]
/** `hidden`: unpublished automatically by community reports, like a hidden sticker (see STICKER_STATUSES). */
export const PACK_STATUSES = ['draft', 'published', 'archived', 'hidden', 'taken_down'] as const
export type PackStatus = (typeof PACK_STATUSES)[number]

export interface Pack {
  id: Uuid
  slug: string | null
  title: string
  description: string | null
  kind: StickerKind
  rating: Rating
  category: string | null
  pack_type: PackType
  series: string | null
  volume: number
  cover_sticker_id: Uuid | null
  /** The film of a film pack (20261224000005); absent while that migration is not applied. */
  film?: string | null
  version: number
  sticker_count: number
  status: PackStatus
  published_at: Iso | null
  created_at: Iso
  updated_at: Iso
}

export interface PackRow extends Pack {
  cover: Pick<Sticker, 'id' | 'file_path' | 'kind'> | null
  community?: boolean
}

export interface PackItemRow {
  sticker_id: Uuid
  position: number
  added_at: Iso
  sticker: StickerRow
}

export interface PackFilter {
  pack_type?: PackType
  source?: 'community' | 'stickerdock'
  /** One status, or any of several (filtered by the database, so paging stays right). */
  status?: PackStatus | PackStatus[]
  q?: string
}

export type PackInput = Pick<
  Pack,
  'title' | 'description' | 'kind' | 'rating' | 'category' | 'pack_type' | 'series' | 'volume' | 'cover_sticker_id'
>

export type PackRef = Pick<Pack, 'id' | 'title' | 'kind' | 'rating' | 'status'>

// ------------------------------------------------------------------ reports & takedowns

export const REPORT_REASONS = ['copyright', 'person', 'hate', 'sexual', 'minor', 'other'] as const
export type ReportReason = (typeof REPORT_REASONS)[number]
export type ReportStatus = 'open' | 'actioned' | 'dismissed'
export type TargetType = 'sticker' | 'pack'

export interface Report {
  id: Uuid
  target_type: TargetType
  target_id: Uuid
  reason: ReportReason
  details: string | null
  status: ReportStatus
  created_at: Iso
  resolved_at: Iso | null
  /**
   * Opaque per-target hash of who reported (20261204000001); null when the report carried no identity. Only used to
   * count distinct reporters, the same way the auto-hide trigger does. Absent before that migration is applied.
   */
  reporter?: string | null
  /** The number the person sees, such as SD-7K3QX. */
  ticket?: string | null
  /** Only if they want the answer by mail. */
  contact_email?: string | null
  first_seen_at?: Iso | null
  answered_at?: Iso | null
  /** When it goes down by itself; null on reports from before 30 Dec 2026. */
  due_at?: Iso | null
}

export interface Takedown {
  id: Uuid
  sha256: string | null
  phash: string | null
  source_url: string | null
  reason: string
  report_id: Uuid | null
  created_at: Iso
}

// ------------------------------------------------------------------ trends

export interface Trend {
  id: Uuid
  day: string
  title: string
  summary: string | null
  keywords: string[]
  category: string | null
  source: string
  source_urls: string[]
  score: number
  active: boolean
  created_at: Iso
}

export interface TrendInput {
  day: string
  title: string
  summary: string | null
  keywords: string[]
  category: string | null
  score: number
}

// ------------------------------------------------------------------ settings

/** "publish": treated like any other sticker. "block": rejected automatically. A stored "review" reads as "publish". */
export type PolicyChoice = 'publish' | 'block'

/**
 * settings.publish_policy. Owner decision 9 Dec 2026: no review rounds, so only these switches are edited. Older rows
 * also carry auto_publish, min_quality and require_review_sites (no longer used) and adult_caption_share; the admin
 * leaves them as stored and saves them back unchanged.
 */
export interface PublishPolicy {
  adult_lane: boolean
  /** Celebrities that are not on the protected list (protected people are always blocked). */
  celebrities: PolicyChoice
  /** Politicians, parties and elections, even when no face is recognised. */
  politics: PolicyChoice
  /** Gaali in the captions the worker writes for the 18+ lane (worker lexicon.GAALI_MODES). */
  gaali_captions: GaaliCaptions
}
export type GaaliCaptions = 'masked' | 'short' | 'off'

export interface Budgets {
  vision_per_day: number
  text_per_day: number
  /** Kept as stored; the worker does not read it any more (settings.art.per_day replaced it). */
  image_gen_per_day: number
  max_new_stickers_per_day: number
}

export interface CategoriesSetting {
  enabled: string[]
}

export interface PackTheme {
  id: string
  category: string
  title: string
  description: string
  sticker_ids?: Uuid[]
  reactions?: string[][]
}

/**
 * settings.recipes. Older rows also carry `clip_review`, which no longer does anything (owner decision 9 Dec 2026:
 * no clip review); it is saved back as stored.
 */
export interface RecipesSetting {
  motion: boolean
  clip: boolean
  /** TODO 20 (B): cut out a single face or character with a white outline (worker pipeline/recipes.py). */
  cutout_default?: boolean
}

/**
 * settings.screening (worker prescreen, pipeline/prescreen.py). The non-safety reasons a collected picture is
 * dropped, each with an off switch so it is let through to analysis instead. `scan` is the master — off skips every
 * gate below. These never switch off a takedown or the content hard rules (explicit, minors, slurs, protected
 * people); those always run. Mirrors the Screening dataclass in settings.py.
 */
export interface ScreeningSetting {
  /** Master: off lets every collected picture through to analysis (takedowns and the safety rules still apply). */
  scan: boolean
  /** Drop a near-duplicate of a picture already in the catalog. */
  duplicates: boolean
  /** Drop a picture too small, too long/thin, or blank to become a 512px sticker. */
  quality: boolean
  /** Drop a GIF/video "clip" that does not actually move. */
  motion: boolean
}

/**
 * settings.quality_gate (worker stage 3). Scores and the band are whole numbers 0–100. Owner decision 9 Dec 2026:
 * the score never holds a sticker back any more.
 */
export interface QualityGate {
  /** The gate's on/off. Before 9 Dec it also held low scores; the vision judge only runs while it is on. */
  enabled: boolean
  /** Scores below this show as low in the admin; the vision judge looks at stickers near it. */
  min_score: number
  /** Ask Groq vision about borderline stickers; one image of budgets.vision_per_day each. */
  vision_judge: boolean
  /** The judge sees stickers scoring in [min_score − band, min_score + band) without a hard problem. */
  judge_band: number
}

/** settings.harvest (the worker's own collector: Imgflip, Openverse, Wikimedia Commons). */
export interface HarvestSetting {
  enabled: boolean
  /** Images per IST day, 0–200. */
  daily_images: number
  /** Images per worker run, 1–30. */
  per_run: number
  /** Provider slugs: imgflip | openverse | wikimedia. */
  sources: string[]
  /** The owner's own searches, tried before the built-in themes. */
  topics: string[]
  /** Wikimedia Commons short clips for the clip recipe. Read from the worker's defaults when a row omits it. */
  video?: boolean
  /** Take-risk lane providers (imgur | reddit | giphy). Not edited here; stored values are preserved on save. */
  risk_sources?: string[]
}

/** settings.collect (the daily plan that queues HandNavigate jobs). */
export interface CollectSetting {
  enabled: boolean
  daily_images: number
  job_size: number
  topics_per_job: number
  sources: string[]
  owner_topics: string[]
}

/** settings.moderation, read by the database's auto-hide trigger (moderation_threshold(), 20261204000001). */
export interface ModerationSetting {
  /** Reports from this many different people hide a sticker or pack from everyone (status hidden). 0 turns it off. */
  auto_hide_reports: number
}

/**
 * settings.packs. A pack in status `draft` is a building pack: it goes public (`published`) at `publish_at` stickers
 * and takes at most `max_size`. With `weekly` on, a weekly release also publishes building packs that have at least
 * `weekly_min` stickers. Older rows also carry `series_min`, saved back as stored.
 */
export interface PacksSetting {
  publish_at: number
  max_size: number
  weekly: boolean
  weekly_min: number
}

/** settings.sticker_fit ("is it a sticker?", worker pipeline/stickerfit.py). A picture that fails is kept, not published. */
export interface StickerFitSetting {
  enabled: boolean
  /** The vision model's sticker score a picture needs, 0–10. */
  min_score: number
  /** Most words already on the picture, 1–200. */
  max_words: number
  /** The score a stock-library photo needs, 0–10. */
  stock_min_score: number
  /** Letter height in pixels at chat size (140 px wide) below which the words are too small to read, 0–20. 0 = off. */
  min_letters: number
}

/** settings.owner_packs: packs uploaded on the Upload packs page (worker owner_intake.py). Off until switched on. */
export interface OwnerPacksSetting {
  enabled: boolean
  /** Uploads read per day at most; the rest of the day's picture readings are for collected pictures. 0 to 1000. */
  reads_per_day: number
}

/** settings.film (worker pipeline/details.py): film details on stickers, and packs of one film. */
export interface FilmSetting {
  fields: boolean
  wikidata: boolean
  packs: boolean
  /** 0.5 to 1. */
  min_confidence: number
}

/** settings.art (worker pipeline/art.py): pictures drawn by the image model. Both kinds are off by default. */
export interface ArtSetting {
  restyle: boolean
  trending: boolean
  /** 0 to 90. */
  per_day: number
  /** 0 to 10,000. */
  neurons_per_day: number
}

export interface SettingValues {
  publish_policy: PublishPolicy
  budgets: Budgets
  categories: CategoriesSetting
  quality_gate: QualityGate
  screening: ScreeningSetting
  pack_themes: PackTheme[]
  /** gaps: make sources that fill a curated theme's missing reactions first (worker pipeline/theme_gaps.py). */
  create_focus: { topic: string; format?: 'any' | 'static' | 'animated'; gaps?: boolean }
  recipes: RecipesSetting
  harvest: HarvestSetting
  collect: CollectSetting
  moderation: ModerationSetting
  packs: PacksSetting
  sticker_fit: StickerFitSetting
  owner_packs: OwnerPacksSetting
  film: FilmSetting
  art: ArtSetting
}
export type SettingKey = keyof SettingValues

/** Switches the panel only shows: rows `metadata`, `embeddings`, `editor`, `cloud_backup` and `harvest.stock`. */
export interface Switches {
  metadata: boolean
  embeddings: boolean
  editor: boolean
  cloud_backup: boolean
  stock: boolean
}

export interface SettingsBundle extends SettingValues {
  switches: Switches
  updated_at: Partial<Record<SettingKey, Iso>>
}

/**
 * Used when a row is missing. The same defaults the sticker factory uses: a fresh install
 * publishes every safe sticker with no hold. `categories` differs on purpose (no "animals"). The owner decisions of
 * 9 Dec 2026 set politics "publish", moderation 3 reports and packs 12 / 15 / weekly off / 6; the worker and the
 * database's moderation_threshold() must use the same defaults.
 */
export const DEFAULT_SETTINGS: SettingValues = {
  publish_policy: { adult_lane: true, celebrities: 'publish', politics: 'publish', gaali_captions: 'masked' },
  budgets: { vision_per_day: 60, text_per_day: 400, image_gen_per_day: 0, max_new_stickers_per_day: 120 },
  categories: {
    enabled: [
      'trending', 'reactions', 'funny', 'hinglish', 'movies', 'old_movies', 'songs', 'memes', 'dark', 'relationship',
      'office', 'festivals', 'baby', 'adult',
    ],
  },
  quality_gate: { enabled: false, min_score: 60, vision_judge: false, judge_band: 20 },
  screening: { scan: true, duplicates: true, quality: true, motion: true },
  pack_themes: [],
  create_focus: { topic: '' },
  recipes: { motion: false, clip: true },
  // Mirrors the migrations: harvest runs by default, the HandNavigate plan stays off until pointed at this project.
  harvest: { enabled: true, daily_images: 30, per_run: 6, sources: ['imgflip', 'openverse', 'wikimedia'], topics: [], video: true, risk_sources: ['imgur'] },
  collect: { enabled: false, daily_images: 100, job_size: 25, topics_per_job: 3, sources: ['pinterest', 'reddit', 'imgflip', 'flickr'], owner_topics: [] },
  moderation: { auto_hide_reports: 3 },
  packs: { publish_at: 12, max_size: 15, weekly: false, weekly_min: 6 },
  sticker_fit: { enabled: true, min_score: 5, max_words: 12, stock_min_score: 8, min_letters: 5 },
  owner_packs: { enabled: false, reads_per_day: 20 },
  film: { fields: false, wikidata: false, packs: false, min_confidence: 0.8 },
  art: { restyle: false, trending: false, per_day: 10, neurons_per_day: 5000 },
}

export interface ProtectedPerson {
  name: string
  note: string | null
  created_at: Iso
}

// ------------------------------------------------------------------ AI usage & worker runs

/** ai_calls.purpose values counted against each daily budget. Everything else is "text". */
export const VISION_PURPOSES = ['analyze'] as const
export const IMAGE_PURPOSES = ['image'] as const

export interface AiUsage {
  vision: number
  text: number
  image: number
  failed: number
  total: number
}

export interface WorkerRun {
  id: number
  started_at: Iso
  finished_at: Iso | null
  stage: string
  ok: boolean | null
  summary: Json | null
}

// ------------------------------------------------------------------ auth

export interface SessionUser {
  id: Uuid
  email: string | null
}
