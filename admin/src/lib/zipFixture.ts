// Zip archives and WebP files built byte by byte, for tests only.

export interface FixtureEntry {
  path: string
  data?: Uint8Array
  /** Raw packed bytes with a claimed size, for archives that lie. */
  packed?: Uint8Array
  claims?: number
  method?: number
  flags?: number
}

export async function deflated(data: Uint8Array<ArrayBuffer>): Promise<Uint8Array<ArrayBuffer>> {
  const packed = new Blob([data]).stream().pipeThrough(new CompressionStream('deflate-raw'))
  return new Uint8Array(await new Response(packed).arrayBuffer())
}

export function makeZip(entries: FixtureEntry[]): Blob {
  const parts: Uint8Array<ArrayBuffer>[] = []
  const dir: Uint8Array<ArrayBuffer>[] = []
  let at = 0
  for (const e of entries) {
    const name = new TextEncoder().encode(e.path)
    const data = new Uint8Array(e.data ?? [])
    const packed = new Uint8Array(e.packed ?? data)
    const method = e.method ?? 0
    const local = new DataView(new ArrayBuffer(30))
    local.setUint32(0, 0x04034b50, true)
    local.setUint16(26, name.length, true)
    const central = new DataView(new ArrayBuffer(46))
    central.setUint32(0, 0x02014b50, true)
    central.setUint16(8, e.flags ?? 0, true)
    central.setUint16(10, method, true)
    central.setUint32(20, packed.length, true)
    central.setUint32(24, e.claims ?? data.length, true)
    central.setUint16(28, name.length, true)
    central.setUint32(42, at, true)
    parts.push(new Uint8Array(local.buffer), name, packed)
    dir.push(new Uint8Array(central.buffer), name)
    at += 30 + name.length + packed.length
  }
  const end = new DataView(new ArrayBuffer(22))
  end.setUint32(0, 0x06054b50, true)
  end.setUint16(10, entries.length, true)
  end.setUint32(12, dir.reduce((n, p) => n + p.length, 0), true)
  end.setUint32(16, at, true)
  return new Blob([...parts, ...dir, new Uint8Array(end.buffer)])
}

function chunk(name: string, data: Uint8Array): Uint8Array {
  const out = new Uint8Array(8 + data.length + (data.length & 1))
  out.set(new TextEncoder().encode(name))
  new DataView(out.buffer).setUint32(4, data.length, true)
  out.set(data, 8)
  return out
}

/** A WebP container with the right headers and made-up picture data: enough for everything but decoding. */
export function makeWebp({ seed = 0, side = 512, frames = [] as number[], pad = 40, exif = '' } = {}): Uint8Array<ArrayBuffer> {
  const head = new Uint8Array(10)
  head[0] = (frames.length ? 0x02 : 0) | (exif ? 0x08 : 0)
  for (const o of [4, 7]) {
    head[o] = (side - 1) & 0xff
    head[o + 1] = (side - 1) >> 8
  }
  const picture = new Uint8Array(pad).fill(seed)
  const body = [chunk('VP8X', head)]
  if (exif) body.push(chunk('EXIF', new TextEncoder().encode(exif)))
  if (!frames.length) body.push(chunk('VP8L', picture))
  for (const ms of frames) {
    const frame = new Uint8Array(16 + pad)
    frame[12] = ms & 0xff
    frame[13] = (ms >> 8) & 0xff
    frame[14] = ms >> 16
    frame.set(picture, 16)
    body.push(chunk('ANMF', frame))
  }
  const size = body.reduce((n, c) => n + c.length, 0)
  const out = new Uint8Array(12 + size)
  out.set(new TextEncoder().encode('RIFF'))
  new DataView(out.buffer).setUint32(4, 4 + size, true)
  out.set(new TextEncoder().encode('WEBP'), 8)
  let o = 12
  for (const c of body) {
    out.set(c, o)
    o += c.length
  }
  return out
}
