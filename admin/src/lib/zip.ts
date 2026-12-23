// A small reader for .zip and .wastickers files (stored and deflated entries), for packs the owner uploads.
// The archive is untrusted: every entry is unpacked under a hard cap, whatever size it claims to have.

export const ZIP_MAX_BYTES = 100 * 1024 * 1024
export const ZIP_MAX_ENTRIES = 1000
/** One unpacked file. A sticker is at most 500 KB; pictures to convert may be larger. */
export const ZIP_MAX_ENTRY_BYTES = 10 * 1024 * 1024
export const ZIP_MAX_UNPACKED_BYTES = 200 * 1024 * 1024

export class ZipError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'ZipError'
  }
}

export interface ZipEntry {
  path: string
  bytes: Uint8Array<ArrayBuffer>
}

interface Listed {
  path: string
  flags: number
  method: number
  packed: number
  unpacked: number
  offset: number
}

const DAMAGED = 'This archive is damaged. Export it again and add the new file.'
const TOO_BIG = 'This archive unpacks to more than 200 MB. Split it into smaller packs.'

/** Forward slashes, or null when the path is absolute or climbs out of its folder. */
export function safePath(raw: string): string | null {
  const path = raw.replace(/\\/g, '/')
  if (/^\/|^[a-z]:|\p{Cc}/iu.test(path)) return null
  return path.split('/').includes('..') ? null : path
}

async function view(file: Blob, start: number, end: number): Promise<DataView<ArrayBuffer>> {
  if (start < 0 || end > file.size || end < start) throw new ZipError(DAMAGED)
  return new DataView(await file.slice(start, end).arrayBuffer())
}

async function directory(file: Blob): Promise<Listed[]> {
  const tailAt = Math.max(0, file.size - 65_557)
  const tail = await view(file, tailAt, file.size)
  let end = tail.byteLength - 22
  while (end >= 0 && tail.getUint32(end, true) !== 0x06054b50) end--
  if (end < 0) throw new ZipError('This is not a zip archive.')
  const count = tail.getUint16(end + 10, true)
  const size = tail.getUint32(end + 12, true)
  const at = tail.getUint32(end + 16, true)
  if (count === 0xffff || size === 0xffffffff || at === 0xffffffff) throw new ZipError('This archive is too large to read here. Split it into smaller packs.')
  if (count > ZIP_MAX_ENTRIES) throw new ZipError(`This archive holds more than ${ZIP_MAX_ENTRIES} files. Split it into smaller packs.`)
  const dir = await view(file, at, at + size)
  const out: Listed[] = []
  let o = 0
  for (let i = 0; i < count; i++) {
    if (o + 46 > dir.byteLength || dir.getUint32(o, true) !== 0x02014b50) throw new ZipError(DAMAGED)
    const nameLen = dir.getUint16(o + 28, true)
    if (o + 46 + nameLen > dir.byteLength) throw new ZipError(DAMAGED)
    out.push({
      path: new TextDecoder().decode(new Uint8Array(dir.buffer, o + 46, nameLen)),
      flags: dir.getUint16(o + 8, true),
      method: dir.getUint16(o + 10, true),
      packed: dir.getUint32(o + 20, true),
      unpacked: dir.getUint32(o + 24, true),
      offset: dir.getUint32(o + 42, true),
    })
    o += 46 + nameLen + dir.getUint16(o + 30, true) + dir.getUint16(o + 32, true)
  }
  return out
}

/** Reads a stream, giving up as soon as it passes `cap` bytes. */
async function readCapped(stream: ReadableStream<Uint8Array>, cap: number): Promise<Uint8Array<ArrayBuffer>> {
  const reader = stream.getReader()
  const parts: Uint8Array[] = []
  let total = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    total += value.byteLength
    if (total > cap) {
      await reader.cancel().catch(() => undefined)
      throw new ZipError(DAMAGED) // it unpacks to more than the size it claims
    }
    parts.push(value)
  }
  const out = new Uint8Array(total)
  let at = 0
  for (const part of parts) {
    out.set(part, at)
    at += part.byteLength
  }
  return out
}

async function unpack(file: Blob, entry: Listed): Promise<Uint8Array<ArrayBuffer>> {
  if (entry.flags & 1) throw new ZipError('This archive has a password. Export it again without one.')
  const head = await view(file, entry.offset, entry.offset + 30)
  if (head.getUint32(0, true) !== 0x04034b50) throw new ZipError(DAMAGED)
  const start = entry.offset + 30 + head.getUint16(26, true) + head.getUint16(28, true)
  if (start + entry.packed > file.size) throw new ZipError(DAMAGED)
  const packed = file.slice(start, start + entry.packed)
  let bytes: Uint8Array<ArrayBuffer>
  if (entry.method === 0) bytes = new Uint8Array(await packed.arrayBuffer())
  else if (entry.method === 8) {
    try {
      bytes = await readCapped(packed.stream().pipeThrough(new DecompressionStream('deflate-raw')), entry.unpacked)
    } catch (e) {
      throw e instanceof ZipError ? e : new ZipError(DAMAGED)
    }
  } else throw new ZipError('This archive uses a compression this page cannot read. Make a normal zip and add that.')
  if (bytes.byteLength !== entry.unpacked) throw new ZipError(DAMAGED)
  return bytes
}

/** The entries whose path `want` accepts. Entries that are skipped are named in `skipped`, never silently lost. */
export async function readZip(file: Blob, want: (path: string) => boolean): Promise<{ entries: ZipEntry[]; skipped: string[] }> {
  if (file.size > ZIP_MAX_BYTES) throw new ZipError('This archive is over 100 MB. Split it into smaller packs.')
  const entries: ZipEntry[] = []
  const skipped: string[] = []
  let total = 0
  for (const item of await directory(file)) {
    if (item.path.endsWith('/')) continue
    const path = safePath(item.path)
    if (path !== null && !want(path)) continue
    if (path === null || item.unpacked > ZIP_MAX_ENTRY_BYTES) {
      skipped.push(item.path)
      continue
    }
    total += item.unpacked
    if (total > ZIP_MAX_UNPACKED_BYTES) throw new ZipError(TOO_BIG)
    entries.push({ path, bytes: await unpack(file, item) })
  }
  return { entries, skipped }
}
