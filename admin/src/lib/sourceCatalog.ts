import type { Json, SourceFormat, SourceImage } from '../api/types'

// ------------------------------------------------------------------ virtual collections (#4/#11/#17/#18)
//
// The owner's "searchable views ... with virtual collections over the same records": a collection is only a named
// set of Sources-page URL params, so it is always a live view over source_images, never a copy, and it stays in step
// with the filter bar (clicking a chip sets the same params the selects read). Applying one resets the facet keys it
// owns, then sets its own, so a view is clean rather than layered over whatever was there before.

/** The Sources-page URL params a collection owns. `sort` is a view preference, not part of a collection. */
export const COLLECTION_KEYS = [
  'status', 'site', 'collector', 'kind', 'format', 'language', 'category', 'topic', 'text', 'nsfw', 'minors', 'q',
] as const
export type CollectionKey = (typeof COLLECTION_KEYS)[number]

export interface SourceCollection {
  id: string
  label: string
  hint: string
  /** A subset of COLLECTION_KEYS → value; everything else is cleared when the collection is applied. */
  params: Partial<Record<CollectionKey, string>>
}

/**
 * The starting set of collections. The owner named the first three (wholesome baby photos, moving clips, film/SRK
 * references); the rest are everyday triage views. Each maps only to facets the Sources list already filters on, so
 * a collection never promises a filter the query cannot run. Text collections (e.g. SRK) are a starting point the
 * admin refines in the search box.
 */
export const SOURCE_COLLECTIONS: readonly SourceCollection[] = [
  { id: 'baby', label: 'Wholesome baby photos', hint: 'Baby and kid pictures rated clean — kept out of every adult lane', params: { kind: 'baby', nsfw: 'none' } },
  { id: 'clips', label: 'Moving clips', hint: 'Video sources for motion stickers', params: { format: 'video' } },
  { id: 'srk', label: 'SRK & film', hint: "Searches 'srk' — edit the search for other actors or films", params: { q: 'srk' } },
  { id: 'reactions', label: 'Reaction faces', hint: 'Faces and reactions, the core of a reply pack', params: { kind: 'reaction' } },
  { id: 'couples', label: 'Couples & romance', hint: 'Couple and romance pictures', params: { kind: 'couple' } },
  { id: 'animated', label: 'Animated images', hint: 'GIF and animated-WebP sources', params: { format: 'animated' } },
  { id: 'hinglish', label: 'Hinglish text', hint: 'Pictures whose on-image text is Hinglish', params: { language: 'hinglish', text: 'yes' } },
  { id: 'adult', label: '18+ candidates', hint: 'Suggestive pictures to triage for the 18+ lane', params: { nsfw: 'suggestive' } },
  // Content-label views (owner, 20 Dec): tone labels kept separate from eligibility. A match needs the label indexed
  // on the row (ai/metadata content_labels), not an NSFW rating, so these find acceptable mature humour by its tone.
  { id: 'innuendo', label: 'Innuendo', hint: 'Double-meaning humour (a content label, not a rejection reason)', params: { q: 'innuendo' } },
  { id: 'romantic', label: 'Romantic', hint: 'Non-explicit romantic tone', params: { q: 'romantic' } },
  { id: 'strong-language', label: 'Strong language', hint: 'Profanity as humour, not a slur or explicit content', params: { q: 'profanity' } },
  { id: 'ready', label: 'Analyzed & ready', hint: 'Understood sources ready to become stickers', params: { status: 'analyzed' } },
]

/** URL-param patch that switches to a collection: clear every owned key (and paging), then set the collection's. */
export function collectionUpdate(collection: SourceCollection): Record<string, string | null> {
  const patch: Record<string, string | null> = { offset: null }
  for (const key of COLLECTION_KEYS) patch[key] = null
  return { ...patch, ...collection.params }
}

/** The collection whose owned params exactly match the current URL, or null for a custom (or empty) view. */
export function activeCollection(params: URLSearchParams): SourceCollection | null {
  return (
    SOURCE_COLLECTIONS.find((c) => COLLECTION_KEYS.every((key) => (params.get(key) ?? '') === (c.params[key] ?? ''))) ??
    null
  )
}

export function sourceFormat({ mime, frames }: { mime: string; frames: number }): SourceFormat | null {
  if (mime.startsWith('video/')) return 'video'
  if (mime.startsWith('image/')) return frames > 1 ? 'animated' : 'still'
  return null
}

export const SOURCE_FORMAT_LABELS: Record<SourceFormat, string> = {
  still: 'Still image',
  animated: 'Animated image',
  video: 'Video',
}

const SOURCE_LANGUAGE_LABELS: Record<string, string> = {
  en: 'English',
  hi: 'Hindi',
  hinglish: 'Hinglish',
  other: 'Other',
  none: 'No text',
  unknown: 'Unknown',
}

export function sourceLanguageLabel(language: string): string {
  return Object.hasOwn(SOURCE_LANGUAGE_LABELS, language) ? SOURCE_LANGUAGE_LABELS[language] : language
}

function record(value: Json | undefined) {
  return value && typeof value === 'object' && !Array.isArray(value) ? value : null
}

function nonempty(value: Json | undefined): string | null {
  return typeof value === 'string' && value.trim() ? value.trim() : null
}

function indexedText(value: Json | undefined, limit: number): string | null {
  if (value === null || value === undefined) return null
  const text = typeof value === 'string' ? value : JSON.stringify(value)
  return [...text].slice(0, limit).join('')
}

/** The demo equivalent of source_search_text() in 20261220000002_source_catalog_search.sql. */
export function sourceSearchText(s: SourceImage): string {
  const analysis = record(s.analysis)
  const metadata = record(analysis?.metadata)
  return [
    s.description, s.tags.join(' '), s.mood.join(' '), s.category, s.kind, s.ocr_text, s.topic_hint,
    s.site, s.public_figure, s.author, s.license, s.collector, s.language,
    indexedText(analysis?.topic, 300), indexedText(analysis?.template, 300),
    indexedText(analysis?.reply_context, 500), indexedText(analysis?.text, 500),
    indexedText(metadata?.occasion, 300), indexedText(metadata?.situation, 500),
    indexedText(metadata?.template, 300), indexedText(metadata?.search_words, 1500),
    indexedText(metadata?.reaction, 60), indexedText(metadata?.region, 40),
    indexedText(metadata?.subject, 300), indexedText(metadata?.content_labels, 300),
  ].filter(Boolean).join(' ')
}

function joinList(value: Json | undefined): string | null {
  return Array.isArray(value) ? value.map(nonempty).filter(Boolean).join(', ') || null : null
}

/** Keep validation of stored analysis and publication decisions in the worker. */
export function sourceAnalysis(value: Json) {
  const analysis = record(value)
  const metadata = record(analysis?.metadata)
  return {
    topic: nonempty(analysis?.topic) ?? nonempty(metadata?.occasion),
    template: nonempty(analysis?.template) ?? nonempty(metadata?.template),
    replyContext: nonempty(analysis?.reply_context) ?? nonempty(metadata?.situation),
    text: nonempty(analysis?.text) ?? nonempty(metadata?.text),
    script: metadata?.text_script === 'none' ? null : nonempty(metadata?.text_script),
    searchWords: Array.isArray(metadata?.search_words)
      ? metadata.search_words.map(nonempty).filter(Boolean).join(', ') || null
      : null,
    // Descriptive catalog facets (owner, 20 Dec). Content labels are the mild-mature tones the picture carries; they
    // are shown for curation and never drive publication (the worker's policy decides that from the safety flags).
    reaction: nonempty(metadata?.reaction),
    subject: joinList(metadata?.subject),
    region: nonempty(metadata?.region),
    contentLabels: joinList(metadata?.content_labels),
  }
}
