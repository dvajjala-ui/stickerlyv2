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
  quality_check_failed: 'Quality check failed',
  none: 'No sticker could be made',
}

/** Prefixes that only say where the reason came from. */
const WRAPPERS = new Set(['policy', 'no_sticker', 'rejected'])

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
  const known = WORDS[code]
  if (!known) return rest.replace(/_/g, ' ')
  return code === 'protected_person' && detail ? `${known}: ${detail}` : known
}

/** Each reason once, in plain words. */
export function reasonList(note: string | null | undefined): string[] {
  if (!note) return []
  return [...new Set(note.split(',').map(words).filter((w): w is string => !!w))]
}

/** All reasons as one line, or '' when there is none. */
export function reasonText(note: string | null | undefined): string {
  return reasonList(note).join(', ')
}
