import { describe, expect, it } from 'vitest'
import type { HoldingPack } from '../api/packs'
import { removeEverywhereText } from './removeEverywhere'

const pack = (title: string, sticker_count: number, status: HoldingPack['status'] = 'published'): HoldingPack => ({ id: title, title, status, sticker_count })

describe('removeEverywhereText', () => {
  it('says how many packs hold it', () => {
    expect(removeEverywhereText([pack('A', 9)], true)).toBe('Remove it from every pack, Discover and search, for good? It is in 1 pack.')
    expect(removeEverywhereText([pack('A', 9), pack('B', 4, 'draft')], true)).toContain('It is in 2 packs.')
  })
  it('names a public pack that would be hidden', () => {
    expect(removeEverywhereText([pack('A', 9), pack('B', 3)], true)).toContain('“B” would have fewer than 3 stickers left, so that pack is hidden.')
    expect(removeEverywhereText([pack('A', 3), pack('B', 3)], true)).toContain('“A”, “B” would have fewer than 3 stickers left, so those packs are hidden.')
  })
  it('does not warn about a draft pack, or a sticker nobody sees', () => {
    expect(removeEverywhereText([pack('B', 3, 'draft')], true)).not.toContain('hidden')
    expect(removeEverywhereText([pack('B', 3)], false)).not.toContain('hidden')
  })
})
