// Turns a still picture into a WhatsApp sticker file in the browser: whole picture, centred on a clear 512 square.

import { STICKER_SIDE, STILL_MAX_BYTES } from './webpFile'

const QUALITIES = [0.92, 0.85, 0.75, 0.6, 0.45, 0.3]
const MAX_PIXELS = 40_000_000

export async function toStillSticker(bytes: Uint8Array<ArrayBuffer>, mime: string, size: { width: number | null; height: number | null }): Promise<Uint8Array<ArrayBuffer>> {
  if (!size.width || !size.height || size.width * size.height > MAX_PIXELS) throw new Error('This picture is too large to convert. Make it smaller and add it again.')
  const picture = await createImageBitmap(new Blob([bytes], { type: mime })).catch(() => {
    throw new Error('This picture could not be opened. Save it again and add the new file.')
  })
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = STICKER_SIDE
  const paint = canvas.getContext('2d')
  if (!paint) throw new Error('This browser cannot convert pictures. Use Chrome or Edge.')
  const scale = STICKER_SIDE / Math.max(picture.width, picture.height)
  const w = picture.width * scale
  const h = picture.height * scale
  paint.imageSmoothingQuality = 'high'
  paint.drawImage(picture, (STICKER_SIDE - w) / 2, (STICKER_SIDE - h) / 2, w, h)
  picture.close()
  for (const quality of QUALITIES) {
    const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, 'image/webp', quality))
    if (blob?.type !== 'image/webp') throw new Error('This browser cannot make WebP files. Use Chrome or Edge, or add WebP files.')
    if (blob.size <= STILL_MAX_BYTES) return new Uint8Array(await blob.arrayBuffer())
  }
  throw new Error('This picture stays over 100 KB as a sticker. Use a simpler picture.')
}
