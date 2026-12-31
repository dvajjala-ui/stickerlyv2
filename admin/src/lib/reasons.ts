// Plain words for the reason codes the worker writes when it blocks something: source_images.last_error for a
// rejected source, stickers.review_note for a rejected sticker. Codes can be prefixed (policy:, no_sticker:,
// rejected:) and comma-joined; unknown text is shown as it is, with underscores as spaces.

const WORDS: Record<string, string> = {
  explicit: 'Sexually explicit',
  explicit_image: 'Sexually explicit picture',
  explicit_text: 'Sexually explicit text',
  explicit_caption: 'Sexually explicit caption',
  hate_or_slur: 'Hate or a slur',
  slur_text: 'Slur in the text',
  slur_caption: 'Slur in the caption',
  graphic_violence: 'Graphic violence',
  protected_person: 'Court-protected person',
  protected_person_caption: 'Names a court-protected person',
  real_person_sexualised: 'Sexualises a real person',
  minor_unsafe: 'Child in adult content',
  adult_in_general: '18+ humour in the general lane',
  minor_adult_caption: 'Adult caption on a picture of a child',
  celebrity_blocked: 'Celebrity (set to Never)',
  politics_blocked: 'Politics (set to Never)',
  politics_caption_blocked: 'Political caption (set to Never)',
  adult_lane_off: 'The 18+ lane is off',
  animal_content_off: 'Animals are switched off',
  no_visible_motion: 'Clip with no visible motion',
  animated_paused: 'Animated stickers were paused',
  too_small: 'Picture too small',
  extreme_aspect: 'Picture too long or too wide',
  blank: 'Blank picture',
  low_quality: 'Low quality picture',
  duplicate_of: 'Same as an earlier picture',
  refused_before: 'Same as a picture that was turned down before',
  unmarked_copy: 'A copy without a site or creator mark is used instead',
  player_controls: 'Shows the buttons of a video player',
  fake_transparency: 'A see-through pattern is printed into the picture',
  quality_check_failed: 'Quality check failed',
  none: 'No sticker could be made',
  // "Is it a sticker?" (worker pipeline/stickerfit.py, 10 Dec 2026): kept with its analysis, not published.
  model_skip: 'Not a sticker: the AI said to skip it (comic strip, screenshot, ad or text wall)',
  text_post: 'Not a sticker: a post to read',
  too_much_text: 'Not a sticker: too many words to read in a chat',
  low_sticker_score: 'Not a sticker: the AI scored it low',
  small_text: 'Words too small to read in a chat',
  many_words: 'Many words for a chat',
  distant_subject: 'Face or subject far away',
  several_panels: 'Several panels',
  photo_card: 'Plain photo card, not a cut-out',
  caption_safety_waiting: 'Waiting for the caption safety check',
  stock_photo: 'Not a sticker: a stock photo',
  private_child_photo: 'Photo of a private child, kept back',
  // Packs uploaded by the owner (worker owner_intake.py).
  taken_down: 'Taken down before, so it stays blocked',
  duplicate: 'Already in the library',
  damaged: 'The file arrived damaged. Add it again',
  not_read: 'The checker could not read it after several tries. Add it again',
  not_a_sticker_file: 'Not a whole WebP sticker file',
  hidden_details: 'The file still holds hidden details. Add it again on this page',
  invalid_file: 'Breaks a WhatsApp file rule',
  // A GPT caption sample of a picture that is already live (10 Dec 2026): Restore publishes it.
  model_wrote_words: 'The image model wrote words on it',
  gpt_sample: 'GPT caption sample: Restore to publish it',
  // The judge of the finished sticker at chat size (worker ai/sticker_judge.py).
  judge_waiting: 'Waiting for the sticker judge',
  judge_low_score: 'The sticker judge scored it low',
  judge_several_panels: 'Sticker judge: several panels',
  judge_small_text: 'Sticker judge: words too small to read in a chat',
  judge_too_much_text: 'Sticker judge: too many words',
  judge_screenshot_or_chart: 'Sticker judge: a screenshot or chart',
  judge_subject_too_small: 'Sticker judge: face or subject too small',
  judge_no_clear_feeling: 'Sticker judge: no clear feeling',
  judge_stock_photo: 'Sticker judge: a stock photo',
  judge_caption_does_not_fit: 'Sticker judge: the caption does not fit the picture',
  judge_caption_generic: 'Sticker judge: the caption would fit any picture',
  judge_cluttered: 'Sticker judge: cluttered',
  judge_other: 'The sticker judge would not send it',
}

/** Why a drawn picture was dropped (worker pipeline/artrules.py), stored as art:<code>. */
const ART_WORDS: Record<string, string> = {
  trend_is_over: 'the trend is over',
  real_person: 'looks like a real person',
  possible_child: 'may show a child',
  not_general: 'not fit for the general lane',
  unsafe_subject: 'politics, hate or violence',
  model_wrote_words: 'the image model wrote words on it',
  flagged_words: 'its description has blocked words',
  protected_person: 'names a court-protected person',
  politics: 'political',
  child: 'its description mentions a child',
  known_character_or_brand: 'a known character, brand or artist',
}

/** Why a newer version took its place (worker pipeline/remake.py), stored as replaced:<code>. */
const REPLACED_WORDS: Record<string, string> = {
  no_words: 'the picture says it without our line',
  touchy_line: 'its line joked about faith',
  player_controls: 'it showed the buttons of a video player',
  bars: 'it had black bars',
}

/** Prefixes that only say where the reason came from. */
const WRAPPERS = new Set(['policy', 'no_sticker', 'rejected', 'not_a_sticker', 'safety'])

function words(token: string): string | null {
  let rest = token.trim()
  let i = rest.indexOf(':')
  while (i > 0 && WRAPPERS.has(rest.slice(0, i))) {
    rest = rest.slice(i + 1).trim()
    i = rest.indexOf(':')
  }
  if (!rest) return null
  const code = i < 0 ? rest : rest.slice(0, i)
  const detail = i < 0 ? '' : rest.slice(i + 1).trim()
  if (code === 'art' && detail) return `Drawn picture dropped: ${ART_WORDS[detail] ?? detail.replace(/_/g, ' ')}`
  if (code === 'replaced') return `A newer version took its place${detail ? `: ${REPLACED_WORDS[detail] ?? detail.replace(/_/g, ' ')}` : ''}`
  const known = WORDS[code]
  if (!known) return rest.replace(/_/g, ' ')
  return code === 'protected_person' && detail ? `${known}: ${detail}` : known
}

/** Each reason once, in plain words. */
export function reasonList(note: string | null | undefined): string[] {
  if (!note) return []
  return [...new Set(note.split(',').map(words).filter((w): w is string => !!w))]
}

/** Hidden because of reports: three people, 24 hours without an answer, or "sexual" or "minor". */
const BY_REPORTS = new Set(['reports', 'report_24h', 'report_urgent'])

/**
 * Why a hidden sticker is hidden, in plain words, or '' when community reports hid it (stickers.hidden_reason is
 * 'reports', or empty on rows hidden before the column was read). Anything else is a worker reason code: the
 * sticker was hidden for quality, not because anyone reported it.
 */
export function hiddenForQuality(hiddenReason: string | null | undefined): string {
  const reason = (hiddenReason ?? '').trim()
  return !reason || BY_REPORTS.has(reason) ? '' : reasonText(reason)
}

/** True when a safety rule hid it (worker metadata stage: 'safety:<rule>'), so restoring it needs a real look. */
export function hiddenForSafety(hiddenReason: string | null | undefined): boolean {
  return (hiddenReason ?? '').startsWith('safety:')
}

/** Who wrote a sticker's caption (quality_signals.caption_by, worker since 10 Dec 2026): 'gpt' is the GPT editor. */
export function captionBy(signals: unknown): string {
  const by = signals && typeof signals === 'object' && !Array.isArray(signals) ? (signals as Record<string, unknown>).caption_by : null
  return typeof by === 'string' ? by : ''
}

/**
 * Whose words are on a sticker: our caption, words the collected picture already had, or none (a bare reaction).
 * The same rule as the Words filter in api/stickers.ts.
 */
export type StickerWords = 'ours' | 'picture' | 'none'
export const WORDS_LABEL: Record<StickerWords, string> = { ours: 'Our caption', picture: 'Words on picture', none: 'No words' }
export function stickerWords(s: { recipe: string; caption: string | null; ai_generated: boolean; quality_signals: unknown }): StickerWords {
  const signals = s.quality_signals && typeof s.quality_signals === 'object' ? (s.quality_signals as Record<string, unknown>) : {}
  if (signals.caption_form != null || signals.caption_by != null) return 'ours'
  if (!s.caption) return 'none'
  // Older rows carry no such signal. These recipes only run on pictures without words; a moving one made from our
  // captioned sticker is marked AI, one made from a picture used as found is not.
  return CAPTIONED_RECIPES.includes(s.recipe) || (s.recipe === 'motion' && s.ai_generated) ? 'ours' : 'picture'
}
export const CAPTIONED_RECIPES = ['caption', 'cutout', 'remake', 'original']

/** All reasons as one line, or '' when there is none. */
export function reasonText(note: string | null | undefined): string {
  return reasonList(note).join(', ')
}
