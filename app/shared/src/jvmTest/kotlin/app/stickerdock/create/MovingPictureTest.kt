package app.stickerdock.create

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import app.stickerdock.core.Gzip
import app.stickerdock.core.LottieJson
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.ui.MovingImage
import app.stickerdock.ui.MovingPictures
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.Buffer
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas

/** What plays and draws moving stickers on iPhone, run with the PC's Skia. */
class MovingPictureTest {
    private val tools = SkiaTools()

    /** A blue square that jumps right in three steps, on a clear canvas. */
    private fun jumping(): ByteArray {
        val pictures = (0..2).map { i -> ImageBitmap(512, 512).also { image ->
            StickerPainter.onto(image) { drawRect(Color.Blue, Offset(i * 170f + 20f, 200f), Size(100f, 100f)) }
        } }
        return assertIs<StickerFit.Moving.Made>(StickerMaking.animation(tools, listOf(120, 120, 120)) { pictures[it] }).bytes
    }

    private fun drawn(image: MovingImage) = Bitmap().apply { allocN32Pixels(512, 512); erase(0); image.draw(Canvas(this)) }
    /** Which of the three places the square is in; every other place must be clear, or an old frame was left behind. */
    private fun place(shot: Bitmap): Int = (0..2).filter { shot.getColor(it * 170 + 70, 250) ushr 24 > 200 }.single()

    @Test fun aMovingStickerPlaysInOrderAndStartsOver() {
        val image = assertNotNull(MovingImage.open(jumping()))
        val seen = mutableListOf(place(drawn(image)))
        val end = System.nanoTime() + 10_000_000_000
        while (seen.size < 7 && System.nanoTime() < end) {
            Thread.sleep(10)
            place(drawn(image)).let { if (it != seen.last()) seen += it }
        }
        assertEquals(listOf(0, 1, 2, 0, 1, 2, 0), seen)
        assertFalse(image.shareable)
    }

    @Test fun onlyWhatMovesIsPlayed() {
        fun moves(bytes: ByteArray) = MovingPictures.mayMove(Buffer().write(bytes))
        val still = assertNotNull(StickerMaking.still(tools, SkiaTools.photo()))
        assertTrue(moves(jumping()))
        assertFalse(moves(still))
        assertFalse(moves(ByteArray(3)))
        assertNull(MovingImage.open(still))
    }

    private fun lottie(layerType: Int = 4, endX: Int = 400, assets: String = "") = """{"v":"5.5.2","fr":60,"ip":0,"op":60,"w":512,"h":512,
        "assets":[$assets],"layers":[{"ty":$layerType,"ind":1,"ip":0,"op":60,"st":0,"ks":{"o":{"a":0,"k":100},"r":{"a":0,"k":0},
        "p":{"a":1,"k":[{"t":0,"s":[100,256,0],"i":{"x":[1],"y":[1]},"o":{"x":[0],"y":[0]}},{"t":59,"s":[$endX,256,0]}]},
        "a":{"a":0,"k":[0,0,0]},"s":{"a":0,"k":[100,100,100]}},"shapes":[{"ty":"gr","it":[
        {"ty":"rc","p":{"a":0,"k":[0,0]},"s":{"a":0,"k":[120,120]},"r":{"a":0,"k":0}},
        {"ty":"fl","c":{"a":0,"k":[1,0,0,1]},"o":{"a":0,"k":100},"r":1},
        {"ty":"tr","p":{"a":0,"k":[0,0]},"a":{"a":0,"k":[0,0]},"s":{"a":0,"k":[100,100]},"r":{"a":0,"k":0},"o":{"a":0,"k":100}}]}]}]}"""

    @Test fun aDrawnStickerBecomesAMovingWhatsAppSticker() {
        val sticker = assertNotNull(LottieDrawing.sticker(tools, lottie()))
        val info = assertNotNull(Webp.inspect(sticker))
        assertTrue(info.animated)
        assertNull(StickerRules.problem(StickerKind.ANIMATED, info, sticker.size))
        val first = drawn(assertNotNull(MovingImage.open(sticker)))
        assertTrue(first.getColor(100, 256) ushr 24 > 200, "the square is drawn where it starts")
        assertEquals(0, first.getColor(400, 256) ushr 24, "and the rest is clear")
    }

    @Test fun aDrawingThatStandsStillBecomesAStill() {
        val sticker = assertNotNull(LottieDrawing.sticker(tools, lottie(endX = 100)))
        assertNull(StickerRules.problem(StickerKind.STATIC, Webp.inspect(sticker), sticker.size))
    }

    @Test fun drawingsThatWouldComeOutWithHolesAreRefused() {
        assertTrue(LottieJson.drawable(lottie()))
        assertFalse(LottieJson.drawable(lottie(layerType = 5)))
        assertFalse(LottieJson.drawable(lottie(assets = """{"id":"a","layers":[{"ty":2,"refId":"b"}]}""")))
        assertFalse(LottieJson.drawable("""{"layers":[${"[".repeat(5_000)}${"]".repeat(5_000)}]}"""))
        assertFalse(LottieJson.drawable("not json"))
        assertFalse(LottieJson.drawable("[]"))
    }

    @Test fun gzipIsOpenedWithinItsLimit() {
        val inflate = { packed: ByteArray, size: Int -> ByteArray(size).also { out ->
            Inflater(true).run { setInput(packed); check(inflate(out) == size); end() }
        } }
        val text = lottie().encodeToByteArray()
        val file = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text) } }.toByteArray()
        assertContentEquals(text, Gzip.unpack(file, 100_000, inflate))
        assertNull(Gzip.unpack(file, 100, inflate))
        assertNull(Gzip.unpack(text, 100_000, inflate))
        // The same file with a name written in it, as the gzip command does.
        val named = file.copyOf(10).also { it[3] = 8 } + "a.json".encodeToByteArray() + 0 + file.copyOfRange(10, file.size)
        assertContentEquals(text, Gzip.unpack(named, 100_000, inflate))
        for (cut in 0..30) runCatching { Gzip.unpack(named.copyOf(cut), 100_000, inflate) }.onFailure { assertIs<IllegalStateException>(it) }
    }
}
