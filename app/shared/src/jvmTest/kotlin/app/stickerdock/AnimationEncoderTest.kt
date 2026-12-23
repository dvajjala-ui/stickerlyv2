package app.stickerdock

import app.stickerdock.core.AnimatedWebpFixer
import app.stickerdock.core.AnimatedWebpMuxer
import app.stickerdock.core.AnimationEncoder
import app.stickerdock.core.AnimationLimits
import app.stickerdock.core.AnimationPlan
import app.stickerdock.core.AnimationResult
import app.stickerdock.core.FrameDelta
import app.stickerdock.core.FramePart
import app.stickerdock.core.FramePicker
import app.stickerdock.core.FrameRect
import app.stickerdock.core.StickerFrames
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.IRect
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Changed-rectangle frames: finding them, choosing the settings, and what a real WebP decoder shows afterwards. */
class AnimationEncoderTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()

    private fun picture(vararg spots: Pair<Int, Int>, size: Int = 16) = IntArray(size * size).also { p -> spots.forEach { (i, c) -> p[i] = c } }

    // --- The change rectangle -------------------------------------------------------------------------------------

    @Test fun theChangeIsTheSmallestRectangleAroundEveryDifferentPixel() {
        val before = picture()
        assertNull(FrameDelta.changed(before, before.copyOf(), 16, 16))
        assertEquals(FrameRect(5, 3, 1, 1), FrameDelta.changed(before, picture(3 * 16 + 5 to red), 16, 16))
        assertEquals(FrameRect(2, 3, 12, 8), FrameDelta.changed(before, picture(3 * 16 + 5 to red, 7 * 16 + 13 to red, 10 * 16 + 2 to blue), 16, 16))
        assertEquals(FrameRect(0, 0, 16, 16), FrameDelta.changed(before, picture(0 to red, 255 to red), 16, 16))
    }

    @Test fun aPixelThatTurnsClearIsAChangeButTheColourUnderAClearPixelIsNot() {
        assertEquals(FrameRect(4, 0, 1, 1), FrameDelta.changed(picture(4 to red), picture(), 16, 16))
        assertNull(FrameDelta.changed(picture(4 to 0x00FF0000), picture(4 to 0x000000FF), 16, 16))
    }

    @Test fun smallNoiseIsIgnoredButFaintTransparencyIsNot() {
        val base = 0xFF808080.toInt()
        assertNull(FrameDelta.changed(picture(9 to base), picture(9 to 0xFF848480.toInt()), 16, 16, tolerance = 6))
        assertNotNull(FrameDelta.changed(picture(9 to base), picture(9 to 0xFF888080.toInt()), 16, 16, tolerance = 6))
        assertNotNull(FrameDelta.changed(picture(9 to 0x05808080), picture(), 16, 16, tolerance = 6))
    }

    @Test fun storedPartsHaveEvenEdgesInsideTheCanvas() {
        assertEquals(FrameRect(4, 2, 4, 4), FrameDelta.even(FrameRect(5, 3, 2, 2), 16, 16))
        assertEquals(FrameRect(14, 14, 2, 2), FrameDelta.even(FrameRect(15, 15, 1, 1), 16, 16))
        assertEquals(FrameRect(2, 2, 2, 2), FrameDelta.even(FrameRect(2, 2, 2, 2), 16, 16))
        val random = Random(7)
        repeat(200) {
            val x = random.nextInt(512); val y = random.nextInt(512)
            val rect = FrameRect(x, y, 1 + random.nextInt(512 - x), 1 + random.nextInt(512 - y))
            val even = FrameDelta.even(rect)
            assertTrue(even.x % 2 == 0 && even.y % 2 == 0 && even.width % 2 == 0 && even.height % 2 == 0)
            assertEquals(even, even.union(rect), "covers the change")
            assertTrue(even.right <= 512 && even.bottom <= 512)
        }
    }

    @Test fun theWholePictureIsStoredWhenMostOfItChanged() {
        assertEquals(FrameDelta.whole(), FrameDelta.toStore(FrameRect(10, 10, 480, 480)))
        assertEquals(FrameRect(10, 10, 300, 480), FrameDelta.toStore(FrameRect(10, 10, 300, 480)))
    }

    @Test fun partsPutTogetherGiveBackEveryOriginalFrame() {
        val random = Random(42)
        val size = 32
        var frame = IntArray(size * size) { if (random.nextInt(3) == 0) 0 else random.nextInt() or (0xFF shl 24) }
        val picker = FramePicker(size, size)
        val canvas = IntArray(size * size)
        repeat(60) { i ->
            if (i % 4 != 3) { // every fourth frame repeats the one before
                frame = frame.copyOf()
                val x = random.nextInt(size); val y = random.nextInt(size)
                for (yy in y until minOf(size, y + 1 + random.nextInt(12))) for (xx in x until minOf(size, x + 1 + random.nextInt(12)))
                    frame[yy * size + xx] = if (random.nextBoolean()) 0 else random.nextInt() or (0xFF shl 24)
            }
            val rect = picker.next(frame)
            if (i == 0) assertEquals(FrameDelta.whole(size, size), rect)
            if (i % 4 == 3) assertNull(rect)
            if (rect != null) for (yy in rect.y until rect.bottom) for (xx in rect.x until rect.right) canvas[yy * size + xx] = frame[yy * size + xx]
            assertContentEquals(frame, canvas, "frame $i")
        }
    }

    @Test fun aSlowFadeBelowTheToleranceIsStillPickedUp() {
        val picker = FramePicker(16, 16, tolerance = 6)
        fun grey(v: Int) = IntArray(256) { (0xFF shl 24) or (v * 0x010101) }
        val stored = (0..40).count { picker.next(grey(100 + it)) != null }
        assertEquals(6, stored) // the first, then each time seven steps have added up
    }

    // --- The container -------------------------------------------------------------------------------------------

    @Test fun partsAreWrittenWithHalvedOffsetsAndPassOurOwnChecks() {
        val parts = listOf(FramePart(FrameDelta.whole(), 100, TestWebp.vp8()),
            FramePart(FrameRect(20, 44, 100, 60), 250, TestWebp.vp8(100, 60, salt = 1)))
        val out = AnimatedWebpMuxer.muxParts(parts)
        val info = assertNotNull(Webp.inspect(out))
        assertEquals(2, info.frames); assertEquals(350, info.durationMs)
        assertNull(StickerRules.problem(StickerKind.ANIMATED, info, out.size))
        val second = String(out, Charsets.ISO_8859_1).lastIndexOf("ANMF") + 8
        fun u24(at: Int) = (0..2).sumOf { (out[second + at + it].toInt() and 255) shl (8 * it) }
        assertEquals(listOf(10, 22, 99, 59, 250), listOf(u24(0), u24(3), u24(6), u24(9), u24(12)))
        assertEquals(2, out[second + 15].toInt()) // replace, keep afterwards
        // The container repair leaves such a file alone.
        assertContentEquals(out, AnimatedWebpFixer.fix(out))
    }

    @Test fun partsThatWouldBreakTheFileAreRefused() {
        val first = FramePart(FrameDelta.whole(), 100, TestWebp.vp8())
        fun refuses(vararg parts: FramePart) = assertFailsWith<IllegalArgumentException> { AnimatedWebpMuxer.muxParts(parts.toList()) }
        refuses(first)
        refuses(first, FramePart(FrameRect(21, 44, 100, 60), 100, TestWebp.vp8(100, 60)))
        refuses(first, FramePart(FrameRect(420, 44, 100, 60), 100, TestWebp.vp8(100, 60)))
        refuses(first, FramePart(FrameRect(20, 44, 100, 60), 100, TestWebp.vp8(90, 60)))
        refuses(first, FramePart(FrameRect(20, 44, 100, 60), 7, TestWebp.vp8(100, 60)))
        refuses(FramePart(FrameRect(0, 0, 100, 60), 100, TestWebp.vp8(100, 60)), first)
    }

    // --- The search ---------------------------------------------------------------------------------------------

    @Test fun limitsStartNearFifteenFramesASecondAndStopAtFive() {
        fun steps(ms: Int, count: Int) = AnimationEncoder.limitsFor(List(count) { ms }, 0).let { it.firstStep to it.slowestStep }
        assertEquals(1 to 3, steps(66, 60))
        assertEquals(1 to 4, steps(50, 60))
        assertEquals(2 to 5, steps(40, 60))
        assertEquals(1 to 2, steps(100, 60))
        assertEquals(1 to 1, steps(400, 20))
        assertEquals(4 to 12, AnimationEncoder.limitsFor(List(600) { if (it % 3 == 0) 16 else 17 }, 0).let { it.firstStep to it.slowestStep })
        assertTrue(1000 / AnimationEncoder.limitsFor(List(1000) { 10 }, 0).firstStep <= AnimatedWebpMuxer.MAX_FRAMES)
    }

    @Test fun onlyTheFirstTenSecondsAreUsed() {
        assertEquals(100, AnimationEncoder.usableFrames(300) { 100 })
        assertEquals(30, AnimationEncoder.usableFrames(30) { 100 })
        assertEquals(0, AnimationEncoder.usableFrames(3) { 11_000 })
    }

    @Test fun whatASlowerRateStoresCoversEverythingInBetween() {
        val plan = AnimationPlan(6, 500_000, AnimationLimits(1, 3))
        plan.learnChanges(listOf(FrameDelta.whole(), FrameRect(0, 0, 10, 10), FrameRect(20, 0, 10, 10), null, FrameRect(0, 0, 10, 10), null))
        fun area(step: Int) = plan.storedArea(app.stickerdock.core.AnimationTrial(75, step, 6))
        assertEquals(300, area(1))
        assertEquals(300 + 100, area(2)) // 0–30 × 10 up to frame 2, then frame 4
        assertEquals(300, area(3))
    }

    @Test fun framesAreKeptBeforeQualityAndVideosAreShortenedLast() {
        val video = AnimationPlan(90, 500_000, AnimationLimits(2, 6, mayShorten = true)).trials
        assertEquals(app.stickerdock.core.AnimationTrial(75, 2, 90), video.first())
        val firstSlower = video.indexOfFirst { it.step > 2 }
        assertTrue(video.take(firstSlower).last().quality == AnimationPlan.GOOD_QUALITY)
        assertTrue(video.all { it.step <= 6 })
        assertTrue(video.filter { it.frames < 90 }.all { it.quality == AnimationPlan.MIN_QUALITY && it.step == 6 && it.frames > 6 })
        val import = AnimationPlan(90, 500_000, AnimationLimits(1, 3)).trials
        assertTrue(import.all { it.frames == 90 })
        assertEquals(89, import.last().step) // two pictures left
    }

    @Test fun anythingFromTinyToHugeEndsWithinThePasses() {
        for (bytesPerFrame in listOf(500, 4_000, 9_000, 30_000, 70_000, 150_000)) {
            val source = FakeFrames(150, bytesPerFrame)
            val made = AnimationEncoder.encode(source, AnimationLimits(1, 3))
            assertIs<AnimationResult.Made>(made, "$bytesPerFrame bytes a frame")
            assertTrue(made.bytes.size <= 500_000)
            assertTrue(source.passes <= 6)
            if (bytesPerFrame <= 4_000) assertEquals(1, made.step)
        }
        assertIs<AnimationResult.TooHeavy>(AnimationEncoder.encode(FakeFrames(150, 600_000), AnimationLimits(1, 3)))
        val short = AnimationEncoder.encode(FakeFrames(50, 70_000), AnimationLimits(1, 2, mayShorten = true, passes = 8))
        assertIs<AnimationResult.Made>(short)
        assertTrue(short.shortened && short.step == 2)
    }

    @Test fun aStillAndABlinkAreHandled() {
        assertIs<AnimationResult.Still>(AnimationEncoder.encode(FakeFrames(20, 1_000) { 0 }, AnimationLimits()))
        // Two pictures in turn: every second frame alone would be a still, so an odd step is used instead.
        val blink = AnimationEncoder.encode(FakeFrames(60, 30_000) { it % 2 }, AnimationLimits(1, 3))
        assertIs<AnimationResult.Made>(blink)
        assertTrue(blink.step % 2 == 1)
    }

    /** Whole-picture changes with a size that follows quality; [look] names the picture, so repeats can be made. */
    private class FakeFrames(override val count: Int, private val bytes: Int, private val look: (Int) -> Int = { it }) : StickerFrames {
        var passes = 0
        private var shown = 0
        override fun durationMs(index: Int) = 66
        override fun restart() { passes++ }
        override fun draw(index: Int, pixels: IntArray) { shown = look(index); pixels.fill((0xFF shl 24) or shown * 0x000305 or 0x400000) }
        override fun encode(rect: FrameRect, quality: Int) =
            TestWebp.vp8(rect.width, rect.height, salt = shown, extraBytes = (bytes * (0.4 + 0.6 * quality / 75)).toInt())
    }

    // --- With a real WebP encoder and decoder --------------------------------------------------------------------

    @Test fun aRealDecoderShowsTheOriginalsAgainIncludingClearAreas() {
        val source = SkiaFrames(12, 80) { canvas, i ->
            // A card with a hole that travels: pixels turn clear and back again.
            canvas.drawRect(Rect.makeXYWH(60f, 60f, 390f, 390f), Paint().apply { color = 0xFFFFC020.toInt() })
            canvas.drawRect(Rect.makeXYWH(101f + 17 * i, 151f, 45f, 63f), Paint().apply { blendMode = org.jetbrains.skia.BlendMode.CLEAR })
            canvas.drawCircle(250f, 330f, 20f + 3 * (i / 2), Paint().apply { color = 0xFF2040C0.toInt() })
        }
        val picker = FramePicker()
        val pixels = IntArray(512 * 512)
        val originals = mutableListOf<IntArray>()
        val parts = (0 until source.count).map { i ->
            source.draw(i, pixels)
            originals += pixels.copyOf()
            val rect = assertNotNull(picker.next(pixels))
            assertTrue(i == 0 || rect.area < 512 * 512 / 2)
            FramePart(rect, 80, source.encode(rect, 100))
        }
        val decoded = decode(AnimatedWebpMuxer.muxParts(parts))
        assertEquals(originals.size, decoded.size)
        originals.forEachIndexed { i, original ->
            // Skia's WebP is lossy even at quality 100, so colours are only close; which pixels are clear, half clear or solid has to be exact.
            assertTrue(original.indices.all { original[it] ushr 24 == decoded[i][it] ushr 24 }, "clear areas of frame $i")
            assertTrue(meanDifference(original, decoded[i]) < 1.0, "frame $i is off by ${meanDifference(original, decoded[i])}")
        }
    }

    @Test fun aLongAnimationKeepsManyMoreFramesThanWithWholePictures() {
        val source = busyAnimation(seconds = 8)
        val limits = AnimationEncoder.limitsFor(List(source.count, source::durationMs), 2)
        val made = AnimationEncoder.encode(source, limits)
        assertIs<AnimationResult.Made>(made)
        val info = assertNotNull(Webp.inspect(made.bytes))
        assertNull(StickerRules.problem(StickerKind.ANIMATED, info, made.bytes.size))
        assertEquals(8_000, info.durationMs)

        // The same settings with whole pictures, as it was done before.
        val pixels = IntArray(512 * 512)
        val whole = (0 until source.count step made.step).sumOf { source.draw(it, pixels); source.encode(FrameDelta.whole(), made.quality).size }
        println("parts: ${made.bytes.size} bytes, ${made.framesPerSecond} fps, quality ${made.quality}, ${made.parts} parts; whole pictures: $whole bytes")
        assertTrue(whole > made.bytes.size * 2, "whole pictures $whole, parts ${made.bytes.size}")
        assertTrue(made.framesPerSecond > 10f, "${made.framesPerSecond} fps")

        // Lossy, but every shown frame still looks like its original.
        val decoded = decode(made.bytes)
        assertEquals(info.frames, decoded.size)
        source.draw((source.count - 1) / made.step * made.step, pixels)
        assertTrue(meanDifference(pixels, decoded.last()) < 6.0, "off by ${meanDifference(pixels, decoded.last())}")
    }

    private fun busyAnimation(seconds: Int) = SkiaFrames(seconds * 60, 0) { canvas, i ->
        val random = Random(3)
        val paint = Paint()
        paint.color = 0xFFF2B632.toInt(); canvas.drawCircle(256f, 256f, 240f, paint)
        repeat(500) { // a detailed drawing that stands still
            paint.color = random.nextInt() or (0xFF shl 24)
            canvas.drawCircle(80f + random.nextInt(350), 80f + random.nextInt(350), 3f + random.nextInt(9), paint)
        }
        val swing = 60 * sin(i / 14.0).toFloat() // an arm and a face that move
        paint.color = 0xFF703010.toInt(); canvas.drawRRect(org.jetbrains.skia.RRect.makeXYWH(300f, 180f + swing, 130f, 60f, 24f), paint)
        paint.color = Color.WHITE; canvas.drawCircle(200f, 200f, 36f, paint)
        paint.color = Color.BLACK; canvas.drawCircle(200f + swing / 4, 200f, 14f, paint)
    }

    /** Frames drawn with Skia, which encodes WebP with the same library as Android. 60 a second when [frameMs] is 0. */
    private class SkiaFrames(override val count: Int, private val frameMs: Int, private val paint: (org.jetbrains.skia.Canvas, Int) -> Unit) : StickerFrames {
        private val surface = Surface.makeRasterN32Premul(512, 512)
        private val copy = Bitmap().apply { allocPixels(PIXELS) }
        override fun durationMs(index: Int) = if (frameMs > 0) frameMs else (index + 1) * 1000 / 60 - index * 1000 / 60
        override fun draw(index: Int, pixels: IntArray) {
            surface.canvas.clear(Color.TRANSPARENT)
            paint(surface.canvas, index)
            check(surface.readPixels(copy, 0, 0))
            copy.copyInto(pixels)
        }
        override fun encode(rect: FrameRect, quality: Int): ByteArray =
            surface.makeImageSnapshot(IRect.makeXYWH(rect.x, rect.y, rect.width, rect.height))!!
                .encodeToData(EncodedImageFormat.WEBP, quality)!!.bytes
    }

    private fun decode(webp: ByteArray): List<IntArray> {
        val codec = Codec.makeFromData(Data.makeFromBytes(webp))
        return (0 until codec.frameCount).map { i ->
            val bitmap = Bitmap().apply { allocPixels(PIXELS) }
            codec.readPixels(bitmap, i)
            IntArray(512 * 512).also { bitmap.copyInto(it) }
        }
    }

    /** Over what can be seen: the colour stored under a fully clear pixel is the encoder's own business. */
    private fun meanDifference(a: IntArray, b: IntArray): Double = a.indices.filter { a[it] ushr 24 != 0 || b[it] ushr 24 != 0 }.sumOf { i ->
        (0..24 step 8).sumOf { abs(((a[i] ushr it) and 255) - ((b[i] ushr it) and 255)) }
    } / (a.size * 4.0)

    private companion object {
        val PIXELS = ImageInfo(512, 512, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
        fun Bitmap.copyInto(target: IntArray) {
            ByteBuffer.wrap(readPixels(PIXELS)!!).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(target)
        }
    }
}
