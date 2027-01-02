// From dropped files to packs ready to upload (Upload packs page). Pure, apart from hashing and reading the files.
// One pack per archive, folder or set of loose files; still and moving stickers in separate packs; at most 30 each.

import type { Rating, StickerKind } from '../api/types'
import { MAX_ADMIN_UPLOAD_BYTES, probeMedia, sniffMedia } from './media'
import { PACK_MAX, PACK_MIN } from './packRules'
import { sha256Hex } from './sha256'
import { cleanWebp, stickerProblem, webpFacts } from './webpFile'
import { readZip } from './zip'

/** A file as dropped; `path` keeps its folders ("Office/1.webp"). */
export interface DroppedFile {
  path: string
  file: File
}

export interface Problem {
  name: string
  reason: string
}

interface RawFile {
  name: string
  bytes: () => Promise<Uint8Array<ArrayBuffer>>
}

/** Files that belong together, before still and moving ones are separated. */
export interface FileGroup {
  /** Archive or folder name; '' for loose files, which the owner names. */
  title: string
  files: RawFile[]
}

export interface PackFile {
  name: string
  sha256: string
  kind: StickerKind
  bytes: Uint8Array<ArrayBuffer>
  /** What the browser changed before sending, if anything. */
  changed: string | null
}

export interface DraftPack {
  editorialChannelId?: string
  key: string
  title: string
  volume: number
  kind: StickerKind
  rating: Rating
  category: string
  sourceUrl: string
  aiGenerated: boolean
  files: PackFile[]
  problems: Problem[]
}

/** Converts a still picture to a sticker file; the page passes the canvas one, tests their own. */
export type Convert = (bytes: Uint8Array<ArrayBuffer>, mime: string, size: { width: number | null; height: number | null }) => Promise<Uint8Array<ArrayBuffer>>

export const MAX_DROPPED_FILES = 1000
const PICTURE = /\.(webp|png|jpe?g)$/i
const ARCHIVE = /\.(zip|wastickers)$/i
/** Files that systems and sticker apps add and nobody means to upload. */
const CLUTTER = /(^|\/)(__MACOSX\/|\.|thumbs\.db$|desktop\.ini$|tray[^/]*\.(png|webp)$)/i

const base = (path: string) => path.slice(path.lastIndexOf('/') + 1)
const folder = (path: string) => base(path.slice(0, Math.max(0, path.lastIndexOf('/'))))
const plain = (text: string) => text.replace(/\p{Cc}/gu, ' ').replace(/\s+/g, ' ').trim().slice(0, 100)
const byName = (a: { name: string }, b: { name: string }) => a.name.localeCompare(b.name, undefined, { numeric: true })
const reason = (e: unknown) => (e instanceof Error ? e.message : String(e))

async function readArchive(name: string, file: File): Promise<{ groups: FileGroup[]; problems: Problem[] }> {
  const title = plain(name.replace(ARCHIVE, ''))
  const { entries, skipped } = await readZip(file, (path) => !CLUTTER.test(path) && (PICTURE.test(path) || ARCHIVE.test(path) || /^title\.txt$/i.test(path)))
  const problems = skipped.map((path) => ({ name: base(path), reason: 'Left out: it is over 10 MB or has an unsafe path.' }))
  const titleFile = entries.find((e) => /^title\.txt$/i.test(e.path))
  const named = titleFile && titleFile.bytes.length <= 4096 ? plain(new TextDecoder().decode(titleFile.bytes)) : ''
  // As in the phone app: a .wastickers file, or a zip with its own title, is one pack whatever folders it has.
  const single = /\.wastickers$/i.test(name) || !!named
  const groups = new Map<string, FileGroup>()
  for (const e of entries) {
    if (ARCHIVE.test(e.path)) problems.push({ name: base(e.path), reason: 'An archive inside an archive is not read. Unpack it and add it on its own.' })
    if (!PICTURE.test(e.path)) continue
    const group = single ? named || title : plain(folder(e.path)) || title
    if (!groups.has(group)) groups.set(group, { title: group, files: [] })
    groups.get(group)!.files.push({ name: base(e.path), bytes: () => Promise.resolve(e.bytes) })
  }
  if (!groups.size) problems.push({ name, reason: 'No stickers found in this archive.' })
  return { groups: [...groups.values()], problems }
}

/** Sorts a drop into groups. An archive that cannot be read is a problem of its own and never stops the others. */
export async function groupDrop(dropped: DroppedFile[]): Promise<{ groups: FileGroup[]; problems: Problem[] }> {
  if (dropped.length > MAX_DROPPED_FILES) throw new Error(`That is more than ${MAX_DROPPED_FILES} files. Add them in smaller sets.`)
  const problems: Problem[] = []
  const archives: FileGroup[] = []
  const folders = new Map<string, FileGroup>()
  for (const { path, file } of dropped) {
    if (CLUTTER.test(path)) continue
    if (ARCHIVE.test(path)) {
      try {
        const read = await readArchive(base(path), file)
        archives.push(...read.groups)
        problems.push(...read.problems)
      } catch (e) {
        problems.push({ name: base(path), reason: reason(e) })
      }
    } else if (PICTURE.test(path)) {
      const title = plain(folder(path))
      if (!folders.has(title)) folders.set(title, { title, files: [] })
      folders.get(title)!.files.push({
        name: base(path),
        bytes: async () => {
          if (file.size > MAX_ADMIN_UPLOAD_BYTES) throw new Error('It is over 10 MB. Make it smaller and add it again.')
          return new Uint8Array(await file.arrayBuffer())
        },
      })
    } else {
      problems.push({ name: base(path), reason: 'Only WebP, PNG and JPG files, .wastickers and .zip packs are read here. Add clips and GIFs on the Pictures page.' })
    }
  }
  return { groups: [...archives, ...folders.values()], problems }
}

/** One file, checked and ready to send, or an Error that says what to do. */
export async function prepareFile(raw: RawFile, convert: Convert): Promise<PackFile> {
  const bytes = await raw.bytes()
  const type = sniffMedia(bytes)
  if (!type || !['image/webp', 'image/png', 'image/jpeg'].includes(type.mime)) throw new Error('This is not a WebP, PNG or JPG picture, whatever its name says.')
  const size = probeMedia(bytes, type.mime)
  let out = type.mime === 'image/webp' ? cleanWebp(bytes) : null
  let changed: string | null = null
  if (type.mime === 'image/webp' && !out) throw new Error('This sticker file is damaged. Export it again.')
  let facts = out && webpFacts(out, size)
  if (!facts && size.animated) throw new Error('A moving PNG cannot be converted here. Add it as a WebP sticker.')
  const wrong = facts && stickerProblem(facts)
  if (facts?.kind === 'animated' && wrong) throw new Error(wrong)
  if (!facts || wrong || facts.oneFrameAnimation) {
    out = await convert(bytes, type.mime, size)
    facts = webpFacts(out, probeMedia(out, 'image/webp'))
    const still = facts ? stickerProblem(facts) : 'This picture could not be converted.'
    if (still) throw new Error(still)
    changed = type.mime === 'image/webp' ? 'Fitted to WhatsApp size' : 'Converted to WebP'
  }
  return { name: raw.name, sha256: await sha256Hex(out!), kind: facts!.kind, bytes: out!, changed }
}

/** How many stickers go in each volume: at most 30, and never a last volume too small to publish. */
export function volumeSizes(n: number): number[] {
  const out: number[] = []
  for (let left = n; left > 0; left -= out[out.length - 1]) {
    const rest = left - PACK_MAX
    out.push(rest > 0 && rest < PACK_MIN ? PACK_MAX - (PACK_MIN - rest) : Math.min(left, PACK_MAX))
  }
  return out
}

/**
 * The packs of a drop. `seen` holds the hashes of this and earlier drops (hash → file name) and is added to, so the
 * same picture never goes into two packs.
 */
export async function draftPacks(groups: FileGroup[], defaults: { category: string }, seen: Map<string, string>, convert: Convert): Promise<DraftPack[]> {
  const out: DraftPack[] = []
  for (const group of groups) {
    const problems: Problem[] = []
    const ready: PackFile[] = []
    for (const raw of [...group.files].sort(byName)) {
      try {
        const file = await prepareFile(raw, convert)
        const twin = seen.get(file.sha256)
        if (twin) throw new Error(`Same picture as ${twin}.`)
        seen.set(file.sha256, raw.name)
        ready.push(file)
      } catch (e) {
        problems.push({ name: raw.name, reason: reason(e) })
      }
    }
    const kinds = (['static', 'animated'] as const).map((kind) => ready.filter((f) => f.kind === kind))
    const mixed = kinds.every((k) => k.length > 0)
    let first = true
    for (const files of kinds) {
      let at = 0
      for (const [i, size] of volumeSizes(files.length).entries()) {
        out.push({
          key: crypto.randomUUID(),
          title: group.title && mixed && files[0].kind === 'animated' ? `${group.title} moving` : group.title,
          volume: i + 1,
          kind: files[0].kind,
          rating: 'general',
          category: defaults.category,
          sourceUrl: '',
          aiGenerated: false,
          files: files.slice(at, at + size),
          problems: first ? problems : [],
        })
        at += size
        first = false
      }
    }
    // Every file had a problem: keep an empty pack, so the reasons are not lost.
    if (first && problems.length) {
      out.push({ key: crypto.randomUUID(), title: group.title, volume: 1, kind: 'static', rating: 'general', category: defaults.category, sourceUrl: '', aiGenerated: false, files: [], problems })
    }
  }
  return out
}

/** What is still wrong with a pack, or null when it can be sent. */
export function draftError(p: Pick<DraftPack, 'title' | 'files' | 'sourceUrl' | 'category' | 'rating'>): string | null {
  if (p.files.length < PACK_MIN) return `A pack needs at least ${PACK_MIN} stickers. Add more files or remove this pack.`
  if (p.files.length > PACK_MAX) return `A pack holds at most ${PACK_MAX} stickers.`
  if (!p.title.trim()) return 'Give the pack a title.'
  if (p.title.trim().length > 120) return 'Keep the title under 120 characters.'
  if (!p.category) return 'Pick a category.'
  if (p.category === 'adult' && p.rating !== 'adult') return 'The adult category belongs in the 18+ lane. Change one of them.'
  const url = p.sourceUrl.trim()
  if (url && (!/^https:\/\/[^\s]+$/.test(url) || url.length > 2048 || !URL.canParse(url))) return 'The source link must start with https://'
  return null
}
