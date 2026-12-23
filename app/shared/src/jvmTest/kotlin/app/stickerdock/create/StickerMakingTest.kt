package app.stickerdock.create

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.stickerdock.core.FrameRect
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image

/** Real stickers through Skia's real WebP encoder, the one the iPhone app uses, checked and decoded again. */
class StickerMakingTest {
    private val tools = SkiaTools()
    private val whole = FrameRect(0, 0, 512, 512)

    private fun cutOut(): Subject = Subject(StickerMaking.trim(assertNotNull(tools.cutOut(SkiaTools.photo()))), seeThrough = true)

    private fun pixels(image: ImageBitmap) = IntArray(image.width * image.height).also { image.readPixels(it) }

    private fun decode(webp: ByteArray) = Image.makeFromEncoded(webp).toComposeImageBitmap()

    private fun assertSticker(kind: StickerKind, bytes: ByteArray) =
        assertNull(StickerRules.problem(kind, Webp.inspect(bytes), bytes.size))

    @Test fun aCutOutWithOutlineAndCaptionIsAValidStillSticker() {
        val webp = assertNotNull(StickerMaking.still(tools, cutOut(), CreateRecipe(caption = "Kya baat hai!")))
        assertSticker(StickerKind.STATIC, webp)
        val info = assertNotNull(Webp.inspect(webp))
        assertTrue(info.hasAlpha, "the background stays clear")
        val back = decode(webp)
        SkiaTools.shot("still", back)
        val p = pixels(back)
        for (i in 0 until 512) for (edge in listOf(i, 15 * 512 + i, i * 512, i * 512 + 15, 497 * 512 + i, i * 512 + 497)) {
            assertTrue((p[edge] ushr 24) < 8, "WhatsApp's 16 px margin is clear at ${edge % 512},${edge / 512}")
        }
    }

    /** Condition for the pixels handed to Skia: soft white edges must stay white, not turn grey over a dark chat. */
    @Test fun theWhiteOutlineHasNoDarkFringe() {
        val webp = assertNotNull(StickerMaking.still(tools, cutOut(), CreateRecipe()))
        val p = pixels(decode(webp))
        val row = 200
        val edge = (0 until 512).first { (p[row * 512 + it] ushr 24) > 40 }
        val soft = (edge until edge + 8).map { p[row * 512 + it] }
        assertTrue(soft.any { (it ushr 24) < 255 } || (soft.first() ushr 24) == 255, "an edge was found")
        soft.forEach { c -> for (shift in 0..16 step 8) assertTrue(((c ushr shift) and 255) > 225, "edge colour ${c.toUInt().toString(16)}") }
    }

    /** What Skia does with quality 100 here: still lossy, so it only grows the file; the ladder starts below it. */
    @Test fun lowerQualityMeansASmallerFileAndNoProfileIsAdded() {
        val picture = StickerPainter.render(Subject(SkiaTools.photo(), false), CreateRecipe(), StickerPainter.Words(tools.measurer, CreateRecipe()))
        val sizes = listOf(100, 92, 62, 22).map { q ->
            val webp = assertNotNull(tools.encode(picture, whole, q))
            assertTrue(!webp.decodeToString(0, 4000.coerceAtMost(webp.size)).contains("ICCP"), "no colour profile at $q")
            assertTrue(webp.decodeToString(12, 16) != "VP8L", "lossy at $q")
            webp.size
        }
        assertEquals(sizes.sortedDescending(), sizes)
        println("quality 100, 92, 62, 22 → $sizes bytes")
    }

    /** The worst case, colour noise: comes back as null or fits, never as an oversized sticker. */
    @Test fun noiseIsNeverSavedOverTheLimit() {
        val random = Random(7)
        val noise = ImageBitmap(1024, 1024).also { StickerPainter.onto(it) {
            for (y in 0 until 1024 step 4) for (x in 0 until 1024 step 4)
                drawRect(Color(0xFF000000.toInt() or random.nextInt(0x1000000)), Offset(x.toFloat(), y.toFloat()), Size(4f, 4f))
        } }
        StickerMaking.still(tools, noise)?.let { assertSticker(StickerKind.STATIC, it) }
    }

    @Test fun aTextStickerAndEveryLookFit() {
        val sheet = ImageBitmap(4 * 256, 6 * 256)
        val subject = cutOut()
        val recipes = Look.ALL.map { it.applyTo(CreateRecipe()) } +
            CreateRecipe(textOnly = true, caption = "Chai peete hain yaar", stamp = "🔥", backdrop = Backdrop.SUNBURST) +
            Look.ALL.take(10).map { it.applyTo(CreateRecipe(textOnly = true, caption = "Supercalifragilistic mood")) } +
            CreateRecipe(textOnly = true, caption = "मन नहीं है", captionStyle = CaptionLook.LABEL)
        val shown = ImageBitmap(sheet.width, sheet.height)
        StickerPainter.onto(shown) {
            drawRect(Color(0xFF3A4A44))
            recipes.forEachIndexed { i, recipe ->
                val picture = StickerPainter.render(subject, recipe, StickerPainter.Words(tools.measurer, recipe), 256)
                drawImage(picture, Offset((i % 4) * 256f, (i / 4) * 256f))
            }
        }
        SkiaTools.shot("looks", shown)
        for (recipe in recipes) assertSticker(StickerKind.STATIC, assertNotNull(StickerMaking.still(tools, subject, recipe), recipe.toString()))
    }

    /** A talking face, 100 ms per frame unless [still]. */
    private class FakeClip(override val durationMs: Long = 2_000, private val still: Boolean = false, private val damagedAfter: Long = Long.MAX_VALUE) : MovingClip {
        var closed = false
        override fun frame(ms: Long, side: Int, exact: Boolean): ImageBitmap? =
            if (ms >= damagedAfter) null
            else SkiaTools.photo(side * 3 / 4, side, mood = if (still) 0f else abs((ms / 100) % 10 - 5) / 5f)
        override fun close() { closed = true }
    }

    @Test fun aClipBecomesAValidMovingStickerWithItsCaptionOnEveryFrame() {
        var last = 0 to 0
        val made = assertIs<StickerFit.Moving.Made>(StickerMaking.moving(tools, FakeClip(), 0, 2_000, CreateRecipe(caption = "Bolte raho")) { done, of -> last = done to of })
        assertSticker(StickerKind.ANIMATED, made.bytes)
        val info = assertNotNull(Webp.inspect(made.bytes))
        assertEquals(2_000, info.durationMs)
        assertNull(made.note, "nothing had to be given up")
        assertEquals(20, last.second)
        // Skia reads it back as an animation, and the last frame still has the caption at the bottom.
        val codec = Codec.makeFromData(Data.makeFromBytes(made.bytes))
        assertEquals(info.frames, codec.frameCount)
        val bitmap = Bitmap().apply { allocPixels(codec.imageInfo) }
        codec.readPixels(bitmap, codec.frameCount - 1)
        val frame = Image.makeFromBitmap(bitmap).toComposeImageBitmap()
        SkiaTools.shot("moving-last-frame", frame)
        val p = pixels(frame)
        assertTrue((420 until 490).any { y -> (100 until 412).any { x -> p[y * 512 + x] == -1 || (p[y * 512 + x] and 0xF0F0F0) == 0xF0F0F0 } }, "white words")
        println("moving sticker: ${made.bytes.size} bytes, ${info.frames} frames")
    }

    @Test fun clipsThatCantWorkSayWhy() {
        val plain = CreateRecipe()
        assertIs<StickerFit.Moving.NoMotion>(StickerMaking.moving(tools, FakeClip(still = true), 0, 2_000, plain))
        assertIs<StickerFit.Moving.CantRead>(StickerMaking.moving(tools, FakeClip(damagedAfter = 0), 0, 2_000, plain))
        assertIs<StickerFit.Moving.NoEncoder>(StickerMaking.moving(SkiaTools(encoder = false), FakeClip(), 0, 2_000, plain))
        // Damaged from half way on: the last good picture stays, and the sticker is still made.
        assertIs<StickerFit.Moving.Made>(StickerMaking.moving(tools, FakeClip(damagedAfter = 1_000), 0, 2_000, plain))
    }

    @Test fun anImportedAnimationKeepsItsTiming() {
        val times = listOf(70, 130, 200, 100)
        val made = assertIs<StickerFit.Moving.Made>(StickerMaking.animation(tools, times) { SkiaTools.photo(240, 240, mood = it / 4f) })
        assertSticker(StickerKind.ANIMATED, made.bytes)
        assertEquals(500, Webp.inspect(made.bytes)?.durationMs)
    }

    @Test fun theBrushErasesAndBringsBack() {
        val photo = SkiaTools.photo(200, 200)
        val work = StickerMaking.copy(photo)
        val centre = BrushMath.Dot(100f, 100f)
        stamp(work, photo, erase = true, centre, radius = 30f)
        assertEquals(0, pixels(work)[100 * 200 + 100])
        assertEquals(pixels(photo)[10], pixels(work)[10], "outside the brush nothing changes")
        stamp(work, photo, erase = false, centre, radius = 20f)
        assertEquals(pixels(photo)[100 * 200 + 100], pixels(work)[100 * 200 + 100])
        assertEquals(0, pixels(work)[100 * 200 + 126], "only where the smaller brush went")
    }

    @Test fun trimCutsTheClearBorder() {
        val picture = ImageBitmap(100, 80).also { StickerPainter.onto(it) { drawRect(Color.Red, Offset(20f, 10f), Size(30f, 40f)) } }
        val trimmed = StickerMaking.trim(picture)
        assertEquals(30 to 40, trimmed.width to trimmed.height)
        assertTrue(pixels(trimmed).all { it == 0xFFFF0000.toInt() })
        assertNull(StickerMaking.solidBox(IntArray(16), 4, 4))
    }
}
