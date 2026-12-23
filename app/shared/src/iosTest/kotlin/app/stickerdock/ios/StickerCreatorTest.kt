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

    @Test fun aStillIsNoAnimation() {
        assertNull(AnimatedPicture.open(realWebp.toNSData()))
        assertEquals(512, Pictures.open(realWebp.toNSData())?.image?.width)
    }
}
