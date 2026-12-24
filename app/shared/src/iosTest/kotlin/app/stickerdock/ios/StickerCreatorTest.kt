package app.stickerdock.ios

import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.ios.create.AnimatedPicture
import app.stickerdock.ios.create.Pictures
import app.stickerdock.ios.create.SkiaWebpEncoder
import app.stickerdock.ios.create.StickerCreator
import app.stickerdock.ios.create.WebpEncoders
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Making stickers with the encoder inside the iPhone app, on the simulator. */
class StickerCreatorTest {
    @Test fun theBuiltInEncoderWritesWebp() {
        val rgba = ByteArray(64 * 32 * 4) { if (it % 4 == 3) 0x80.toByte() else 0xff.toByte() }
        val webp = assertNotNull(SkiaWebpEncoder.encode(rgba.toNSData(), 64, 32, quality = 80)).toByteArray()
        val info = assertNotNull(Webp.inspect(webp))
        assertEquals(64 to 32, info.width to info.height)
        assertTrue(info.hasAlpha)
        assertNull(SkiaWebpEncoder.encode(rgba.toNSData(), 65, 32, quality = 80), "wrong size: refused, not read past the end")
    }

    @Test fun aPngBecomesASticker() = runTest {
        val png = assertNotNull(Images.trayPng(realWebp)) // 96 × 96
        val sticker = assertNotNull(StickerCreator.toSticker(png))
        assertNull(StickerRules.problem(StickerKind.STATIC, Webp.inspect(sticker), sticker.size))
    }

    @Test fun aValidStickerIsLeftAloneAndRubbishIsRefused() = runTest {
        assertContentEquals(realWebp, StickerCreator.toSticker(realWebp))
        assertNull(StickerCreator.toSticker(ByteArray(64) { 1 }))
        assertNull(StickerCreator.toSticker(ByteArray(0)))
    }

    @Test fun withoutAnEncoderNothingIsMadeAndNothingCrashes() = runTest {
        val png = assertNotNull(Images.trayPng(realWebp))
        val usual = WebpEncoders.current
        WebpEncoders.current = null
        try {
            assertNull(StickerCreator.toSticker(png))
        } finally {
            WebpEncoders.current = usual
        }
    }

    /** Telegram's `.tgs`: a square that moves, gzipped. */
    @Test fun aTelegramDrawingBecomesAMovingSticker() = runTest {
        val json = """{"v":"5.5.2","fr":60,"ip":0,"op":60,"w":512,"h":512,"assets":[],"layers":[{"ty":4,"ind":1,"ip":0,"op":60,"st":0,
            "ks":{"o":{"a":0,"k":100},"r":{"a":0,"k":0},"p":{"a":1,"k":[{"t":0,"s":[100,256,0],"i":{"x":[1],"y":[1]},"o":{"x":[0],"y":[0]}},
            {"t":59,"s":[400,256,0]}]},"a":{"a":0,"k":[0,0,0]},"s":{"a":0,"k":[100,100,100]}},"shapes":[{"ty":"gr","it":[
            {"ty":"rc","p":{"a":0,"k":[0,0]},"s":{"a":0,"k":[120,120]},"r":{"a":0,"k":0}},
            {"ty":"fl","c":{"a":0,"k":[1,0,0,1]},"o":{"a":0,"k":100},"r":1},
            {"ty":"tr","p":{"a":0,"k":[0,0]},"a":{"a":0,"k":[0,0]},"s":{"a":0,"k":[100,100]},"r":{"a":0,"k":0},"o":{"a":0,"k":100}}]}]}]}"""
            .encodeToByteArray()
        fun le(value: Int, count: Int) = ByteArray(count) { (value ushr (8 * it)).toByte() }
        // One stored (uncompressed) deflate block; the checksum isn't looked at.
        val tgs = byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0, 0, 0, 0, 3) + byteArrayOf(1) + le(json.size, 2) + le(json.size.inv(), 2) + json +
            le(0, 4) + le(json.size, 4)
        val sticker = assertNotNull(StickerCreator.toSticker(tgs))
        assertNull(StickerRules.problem(StickerKind.ANIMATED, Webp.inspect(sticker), sticker.size))
        assertNull(StickerCreator.toSticker(tgs.copyOf(60)))
    }

    @Test fun aStillIsNoAnimation() {
        assertNull(AnimatedPicture.open(realWebp.toNSData()))
        assertEquals(512, Pictures.open(realWebp.toNSData())?.image?.width)
    }
}
