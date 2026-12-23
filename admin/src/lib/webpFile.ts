// WebP sticker files, checked in the browser against the rules the worker checks again
// (backend/worker/stickerworker/owner_intake.py check_file): WhatsApp's size, canvas and timing limits.

import type { StickerKind } from '../api/types'

/** The worker's limits (imaging/encode.py): 100 KB and 500 KB counted in thousands, a little under WhatsApp's. */
export const STILL_MAX_BYTES = 100_000
export const MOVING_MAX_BYTES = 500_000
export const STICKER_SIDE = 512
const MAX_ANIMATION_MS = 10_000
const MIN_FRAME_MS = 8

interface Chunk {
  name: string
  /** Where the chunk's data starts. */
  at: number
  size: number
}

function chunks(b: Uint8Array): Chunk[] | null {
  const v = new DataView(b.buffer, b.byteOffset, b.byteLength)
  const name = (o: number) => String.fromCharCode(b[o], b[o + 1], b[o + 2], b[o + 3])
  if (b.length < 20 || name(0) !== 'RIFF' || name(8) !== 'WEBP') return null
  const end = Math.min(b.length, v.getUint32(4, true) + 8)
  const out: Chunk[] = []
  let o = 12
  while (o + 8 <= end) {
    const size = v.getUint32(o + 4, true)
    if (o + 8 + size > b.length) return null // cut short
    out.push({ name: name(o), at: o + 8, size })
    o += 8 + size + (size & 1)
  }
  return out.length ? out : null
}

/**
 * The same sticker without the details other apps hide in it (maker and pack names, camera data) and without anything
 * after its end. The picture data is copied unchanged. Null when it is not a whole WebP file.
 */
export function cleanWebp(b: Uint8Array): Uint8Array<ArrayBuffer> | null {
  const all = chunks(b)
  if (!all) return null
  const keep = all.filter((c) => c.name !== 'EXIF' && c.name !== 'XMP ')
  const out = new Uint8Array(12 + keep.reduce((n, c) => n + 8 + c.size + (c.size & 1), 0))
  out.set(b.subarray(0, 12))
  let o = 12
  for (const c of keep) {
    out.set(b.subarray(c.at - 8, c.at + c.size), o)
    if (c.name === 'VP8X') out[o + 8] &= ~0x0c // the "has EXIF" and "has XMP" flags
    o += 8 + c.size + (c.size & 1)
  }
  new DataView(out.buffer).setUint32(4, out.length - 8, true)
  return out
}

export interface WebpFacts {
  kind: StickerKind
  /** An animation flag with a single frame: WhatsApp wants a plain still instead. */
  oneFrameAnimation: boolean
  width: number
  height: number
  bytes: number
  durationMs: number
  shortestFrameMs: number
}

export function webpFacts(b: Uint8Array, size: { width: number | null; height: number | null }): WebpFacts | null {
  const all = chunks(b)
  if (!all) return null
  const frames = all.filter((c) => c.name === 'ANMF' && c.size >= 16)
  const times = frames.map((c) => b[c.at + 12] | (b[c.at + 13] << 8) | (b[c.at + 14] << 16))
  return {
    kind: frames.length > 1 ? 'animated' : 'static',
    oneFrameAnimation: frames.length === 1,
    width: size.width ?? 0,
    height: size.height ?? 0,
    bytes: b.length,
    durationMs: times.reduce((a, t) => a + t, 0),
    shortestFrameMs: times.length ? Math.min(...times) : 0,
  }
}

/** What WhatsApp would refuse, in plain words, or null. */
export function stickerProblem(f: WebpFacts): string | null {
  if (f.width !== STICKER_SIDE || f.height !== STICKER_SIDE) return `It is ${f.width} by ${f.height} pixels. A sticker must be 512 by 512.`
  const limit = f.kind === 'animated' ? MOVING_MAX_BYTES : STILL_MAX_BYTES
  if (f.bytes > limit) return `It is ${Math.ceil(f.bytes / 1000)} KB. ${f.kind === 'animated' ? 'A moving' : 'A still'} sticker can be at most ${limit / 1000} KB.`
  if (f.kind === 'static') return null
  if (f.durationMs > MAX_ANIMATION_MS) return 'It runs longer than 10 seconds. Shorten it.'
  if (f.shortestFrameMs < MIN_FRAME_MS) return 'One of its frames is shorter than 8 milliseconds. Export it at a lower frame rate.'
  return null
}
