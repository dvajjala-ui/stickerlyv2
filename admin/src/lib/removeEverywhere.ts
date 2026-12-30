// The question before one sticker is removed for everybody (task 49).

import type { HoldingPack } from '../api/packs'
import { PACK_MIN } from './packRules'

/** `published`: only a sticker people can see counts towards a pack's number of stickers. */
export function removeEverywhereText(packs: HoldingPack[], published: boolean): string {
  const live = packs.filter((p) => p.status === 'published')
  const where = packs.length === 1 ? 'It is in 1 pack.' : `It is in ${packs.length} packs.`
  const falls = published ? live.filter((p) => p.sticker_count - 1 < PACK_MIN) : []
  const names = falls.map((p) => `“${p.title}”`).join(', ')
  const hidden = falls.length ? ` ${names} would have fewer than ${PACK_MIN} stickers left, so ${falls.length === 1 ? 'that pack is' : 'those packs are'} hidden.` : ''
  return `Remove it from every pack, Discover and search, for good? ${where}${hidden}`
}
