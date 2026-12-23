import { describe, expect, it } from 'vitest'
import { stickerWords } from './reasons'

describe('whose words are on a sticker', () => {
  it('tells our caption from words already on the picture and from a bare reaction', () => {
    const s = { recipe: 'direct', caption: null, ai_generated: false, quality_signals: null }
    expect(stickerWords(s)).toBe('none')
    expect(stickerWords({ ...s, caption: 'found words' })).toBe('picture')
    expect(stickerWords({ ...s, recipe: 'motion', caption: 'found words' })).toBe('picture')
    expect(stickerWords({ ...s, recipe: 'motion', caption: 'ours', ai_generated: true })).toBe('ours')
    expect(stickerWords({ ...s, recipe: 'caption', caption: 'ours' })).toBe('ours')
    expect(stickerWords({ ...s, caption: 'ours', quality_signals: { caption_form: 'bottom' } })).toBe('ours')
    expect(stickerWords({ ...s, recipe: 'cutout', ai_generated: true, quality_signals: { sharpness: 1 } })).toBe('none')
  })
})
