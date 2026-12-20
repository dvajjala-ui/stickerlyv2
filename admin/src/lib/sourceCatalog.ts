import type { Json, SourceFormat, SourceImage } from '../api/types'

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
  ].filter(Boolean).join(' ')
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
  }
}
