import { describe, expect, it } from 'vitest'
import type { KnownFile, OwnerPack, OwnerPackItem } from '../api/ownerPacks'
import { draftError, draftPacks, groupDrop, volumeSizes, type Convert, type DroppedFile } from './ownerPacks'
import { packState, settleKnown, waitText } from './ownerProgress'
import { cleanWebp, stickerProblem, webpFacts } from './webpFile'
import { makeWebp, makeZip } from './zipFixture'

const drop = (path: string, bytes: Uint8Array<ArrayBuffer> | Blob): DroppedFile => ({ path, file: new File([bytes], path.split('/').pop()!) })
const noConvert: Convert = () => Promise.reject(new Error('convert was asked for'))
const PNG = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 9, 0, 0, 0, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0])
const packs = async (files: DroppedFile[], convert = noConvert, seen = new Map<string, string>()) => {
  const { groups, problems } = await groupDrop(files)
  return { packs: await draftPacks(groups, { category: 'reactions' }, seen, convert), problems }
}
const stickers = (n: number, from = 0) => Array.from({ length: n }, (_, i) => ({ path: `${i + 1}.webp`, data: makeWebp({ seed: from + i }) }))

describe('sticker files', () => {
  it('removes hidden details and leaves the picture data alone', () => {
    const plain = makeWebp({ seed: 7 })
    const cleaned = cleanWebp(makeWebp({ seed: 7, exif: '{"sticker-pack-publisher":"Some Name"}' }))!
    expect(cleaned).toEqual(plain)
    expect(cleanWebp(plain)).toEqual(plain)
    expect(cleanWebp(new Uint8Array([...plain, 1, 2, 3]))).toEqual(plain)
    expect(cleanWebp(plain.slice(0, plain.length - 10))).toBeNull()
  })

  it('checks the WhatsApp file rules', () => {
    const check = (b: Uint8Array<ArrayBuffer>, side = 512) => stickerProblem(webpFacts(b, { width: side, height: side })!)
    expect(check(makeWebp())).toBeNull()
    expect(check(makeWebp({ frames: [100, 100] }))).toBeNull()
    expect(check(makeWebp({ pad: 100_000 }))).toMatch(/at most 100 KB/)
    expect(check(makeWebp({ pad: 100_000, frames: [100, 100] }))).toBeNull()
    expect(check(makeWebp({ pad: 260_000, frames: [100, 100] }))).toMatch(/at most 500 KB/)
    expect(check(makeWebp({ frames: [6000, 5000] }))).toMatch(/10 seconds/)
    expect(check(makeWebp({ frames: [100, 4] }))).toMatch(/8 milliseconds/)
    expect(check(makeWebp(), 300)).toMatch(/512 by 512/)
  })
})

describe('grouping a drop into packs', () => {
  it('makes one pack per archive or folder, and one unnamed pack of loose files', async () => {
    const wa = makeZip([{ path: 'title.txt', data: new TextEncoder().encode(' Chai  break\n') }, { path: 'author.txt', data: new TextEncoder().encode('Some Name') },
      { path: 'tray.png', data: PNG }, ...stickers(3).map((f) => ({ ...f, path: `x/${f.path}` }))])
    const zip = makeZip([...stickers(3, 10).map((f) => ({ ...f, path: `Office/${f.path}` })), ...stickers(3, 20).map((f) => ({ ...f, path: `Monday/${f.path}` })), { path: '__MACOSX/a.webp', data: PNG }])
    const { packs: made, problems } = await packs([drop('chai.wastickers', wa), drop('all.zip', zip), drop('Folder/b.webp', makeWebp({ seed: 30 })), drop('loose.webp', makeWebp({ seed: 31 })), drop('clip.mp4', PNG), drop('.DS_Store', PNG)])
    expect(made.map((p) => [p.title, p.files.length])).toEqual([['Chai break', 3], ['Office', 3], ['Monday', 3], ['Folder', 1], ['', 1]])
    expect(problems.map((p) => p.name)).toEqual(['clip.mp4'])
    expect(JSON.stringify(made)).not.toContain('Some Name')
  })

  it('never mixes still and moving, splits after 30 and never leaves a tiny last volume', async () => {
    expect([3, 30, 31, 32, 33, 62, 91].map(volumeSizes)).toEqual([[3], [30], [28, 3], [29, 3], [30, 3], [30, 29, 3], [30, 30, 28, 3]])
    const files = [...Array.from({ length: 31 }, (_, i) => drop(`Office/${i + 1}.webp`, makeWebp({ seed: i }))),
      ...[1, 2, 3].map((i) => drop(`Office/m${i}.webp`, makeWebp({ seed: i, frames: [80, 80] })))]
    const { packs: made } = await packs(files)
    expect(made.map((p) => [p.title, p.volume, p.kind, p.files.length])).toEqual([['Office', 1, 'static', 28], ['Office', 2, 'static', 3], ['Office moving', 1, 'animated', 3]])
    expect(made[0].files.slice(0, 3).map((f) => f.name)).toEqual(['1.webp', '2.webp', '3.webp']) // 2 before 10
  })

  it('lists what is wrong with each file, converts pictures and refuses repeats', async () => {
    const converted = makeWebp({ seed: 99 })
    const seen = new Map<string, string>()
    const files = [drop('a.webp', makeWebp({ seed: 1 })), drop('b.webp', makeWebp({ seed: 1 })), drop('c.png', PNG), drop('d.webp', new Uint8Array(PNG.slice(0, 5))),
      drop('e.webp', makeWebp({ seed: 5, side: 300, frames: [80, 80] }))]
    const { packs: [made] } = await packs(files, () => Promise.resolve(converted), seen)
    expect(made.files.map((f) => [f.name, f.changed])).toEqual([['a.webp', null], ['c.png', 'Converted to WebP']])
    expect(made.problems.map((p) => p.name)).toEqual(['b.webp', 'd.webp', 'e.webp'])
    expect(made.problems[0].reason).toBe('Same picture as a.webp.')
    const again = await packs([files[0]], noConvert, seen)
    expect(again.packs[0].files).toEqual([]) // the reason is kept, not the file
    const { problems } = await packs([drop('bad.zip', PNG)])
    expect(problems[0].reason).toMatch(/not a zip/)
  })

  it('says what a pack still needs', async () => {
    const { packs: [p] } = await packs([1, 2, 3].map((i) => drop(`${i}.webp`, makeWebp({ seed: i }))))
    expect(draftError(p)).toMatch(/title/)
    const ok = { ...p, title: 'Office' }
    expect(draftError(ok)).toBeNull()
    expect(draftError({ ...ok, files: ok.files.slice(1) })).toMatch(/at least 3/)
    expect(draftError({ ...ok, sourceUrl: 'http://x.example' })).toMatch(/https/)
    expect(draftError({ ...ok, category: 'adult' })).toMatch(/18\+ lane/)
    expect(draftError({ ...ok, category: 'adult', rating: 'adult' })).toBeNull()
  })
})

describe('progress', () => {
  it('sends missing files to the pack they belong to and lists the known ones', async () => {
    const { packs: made } = await packs([1, 2, 3, 4].map((i) => drop(`${i}.webp`, makeWebp({ seed: i }))))
    const sha = made[0].files.map((f) => f.sha256)
    const known: KnownFile[] = [
      { sha256: sha[0], state: 'resume', item_id: 'i1', reason: null },
      { sha256: sha[1], state: 'refused', item_id: 'i2', reason: 'policy:slur_text' },
      { sha256: sha[2], state: 'known', item_id: null, reason: null },
    ]
    const { packs: left, resume } = settleKnown(made, known)
    expect(resume.map((r) => r.id)).toEqual(['i1'])
    expect(left[0].files.map((f) => f.name)).toEqual(['4.webp'])
    expect(left[0].problems.map((p) => p.reason)).toEqual(['Refused before: Slur in the text.', 'Already in the library.'])
    expect(settleKnown(made, sha.map((s) => ({ sha256: s, state: 'resume', item_id: s, reason: null }))).packs).toEqual([])
  })

  it('names the state of a pack and how long the queue takes', () => {
    const item = (state: OwnerPackItem['state'], sent = true) => ({ state, sent }) as OwnerPackItem
    const state = (items: OwnerPackItem[], more: Partial<OwnerPack> = {}) => packState({ state: 'open', note: null, items, ...more })
    expect(state([item('pending')])).toBe('waiting')
    expect(state([item('pending'), item('public')])).toBe('checking')
    expect(state([item('pending', false), item('public')])).toBe('unsent')
    expect(state([item('public')], { note: 'title_blocked' })).toBe('title')
    expect(state([], { state: 'refused' })).toBe('refused')
    const on = { enabled: true, reads_per_day: 20 }
    expect(waitText(41, 3, on)).toBe('41 stickers waiting. 3 checked today. At 20 a day that takes at least 3 days.')
    expect(waitText(1, 0, { ...on, enabled: false })).toMatch(/off/)
    expect(waitText(1, 0, { ...on, reads_per_day: 0 })).toMatch(/none/)
    expect(waitText(0, 0, on)).toBe('No uploads waiting. 0 checked today.')
  })
})
