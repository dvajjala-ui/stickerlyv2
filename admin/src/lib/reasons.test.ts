import { describe, expect, it } from 'vitest'
import { captionBy, hiddenForQuality, hiddenForSafety, reasonList, reasonText } from './reasons'

describe('block reasons in plain words', () => {
  it('reads the fixed rules the worker blocks on', () => {
    expect(reasonText('explicit_image')).toBe('Sexually explicit picture')
    expect(reasonText('hate_or_slur')).toBe('Hate or a slur')
    expect(reasonText('graphic_violence')).toBe('Graphic violence')
    expect(reasonText('protected_person:Amitabh Bachchan')).toBe('Court-protected person: Amitabh Bachchan')
    expect(reasonText('real_person_sexualised')).toBe('Sexualises a real person')
    expect(reasonText('minor_unsafe')).toBe('Child in adult content')
    expect(reasonText('politics_blocked')).toBe('Politics (set to Never)')
  })

  it('drops the policy:, no_sticker: and rejected: wrappers and lists each reason once', () => {
    expect(reasonList('policy:explicit_image,minor_unsafe')).toEqual(['Sexually explicit picture', 'Child in adult content'])
    expect(reasonList('no_sticker:rejected:adult_lane_off,rejected:adult_lane_off')).toEqual(['The 18+ lane is off'])
    expect(reasonText('no_sticker:none')).toBe('No sticker could be made')
  })

  it('says why a picture was kept back as not a sticker, and what the sticker judge said', () => {
    expect(reasonText('not_a_sticker:model_skip'))
      .toBe('Not a sticker: the AI said to skip it (comic strip, screenshot, ad or text wall)')
    expect(reasonText('not_a_sticker:stock_photo')).toBe('Not a sticker: a stock photo')
    expect(reasonText('not_a_sticker:too_much_text')).toBe('Not a sticker: too many words to read in a chat')
    expect(reasonText('no_sticker:judge_small_text')).toBe('Sticker judge: words too small to read in a chat')
    expect(reasonText('judge_waiting')).toBe('Waiting for the sticker judge')
  })

  it('says why a newer version took its place', () => {
    expect(reasonText('replaced:bars')).toBe('A newer version took its place: it had black bars')
    expect(hiddenForQuality('replaced:something_new')).toBe('A newer version took its place: something new')
    expect(reasonText('replaced')).toBe('A newer version took its place')
  })

  it('tells a sticker hidden for quality from one hidden by reports', () => {
    expect(hiddenForQuality('not_a_sticker:model_skip'))
      .toBe('Not a sticker: the AI said to skip it (comic strip, screenshot, ad or text wall)')
    expect(hiddenForQuality('not_a_sticker:stock_photo')).toBe('Not a sticker: a stock photo')
    expect(hiddenForQuality('safety:real_person_sexualised')).toBe('Sexualises a real person')
    expect(hiddenForSafety('safety:real_person_sexualised')).toBe(true)
    expect(hiddenForSafety('not_a_sticker:stock_photo')).toBe(false)
    expect(hiddenForQuality('reports')).toBe('')
    expect(hiddenForQuality(null)).toBe('')
    expect(hiddenForQuality(undefined)).toBe('')
  })

  it('reads source prescreen reasons and hides ids', () => {
    expect(reasonText('too_small')).toBe('Picture too small')
    expect(reasonText('duplicate_of:3f1c2a9e-0000-4000-8000-000000000001:4')).toBe('Same as an earlier picture')
    expect(reasonText('no_visible_motion')).toBe('Clip with no visible motion')
  })

  it('shows unknown text as it is, and nothing for an empty note', () => {
    expect(reasonText('Too blurry')).toBe('Too blurry')
    expect(reasonText('prepare:cannot_decode')).toBe('prepare:cannot decode')
    expect(reasonText(null)).toBe('')
    expect(reasonText('  ,')).toBe('')
    expect(reasonList(undefined)).toEqual([])
  })
})

describe('captionBy', () => {
  it('reads who wrote the caption from quality_signals', () => {
    expect(captionBy({ caption_by: 'gpt' })).toBe('gpt')
    expect(captionBy({ caption_by: 'ai' })).toBe('ai')
    expect(captionBy(null)).toBe('')
    expect(captionBy(['gpt'])).toBe('')
    expect(captionBy({ caption_by: 3 })).toBe('')
  })
})
