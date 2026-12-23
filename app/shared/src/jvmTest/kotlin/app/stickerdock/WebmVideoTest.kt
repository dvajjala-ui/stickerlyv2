package app.stickerdock

import app.stickerdock.core.ByteSpan
import app.stickerdock.core.WebmVideo
import app.stickerdock.core.YuvMatrix
import app.stickerdock.core.YuvPlane
import app.stickerdock.core.YuvToArgb
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebmVideoTest {
    // A tiny WebM writer: enough to put blocks, sizes and lies where a test wants them.
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun el(id: String, body: ByteArray, size: Int = body.size) =
        hex(id) + byteArrayOf(0x08.toByte(), (size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()) + body
    private fun el(id: String, vararg parts: ByteArray) = el(id, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun num(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())

    /** The first bytes of a VP9 key picture. */
    private fun key(width: Int = 512, height: Int = 512, space: Int = 1, full: Int = 0): ByteArray {
        val bits = "10000010" + "010010011000001101000010" + space.toString(2).padStart(3, '0') + full +
            (width - 1).toString(2).padStart(16, '0') + (height - 1).toString(2).padStart(16, '0')
        return bits.padEnd(96, '0').chunked(8).map { it.toInt(2).toByte() }.toByteArray()
    }
    private val later = byteArrayOf(0x86.toByte(), 1, 2, 3)

    private fun block(ms: Int, data: ByteArray, flags: Int = 0, track: Int = 1) = byteArrayOf((0x80 or track).toByte()) + num(ms) + flags.toByte() + data
    private fun simple(ms: Int, data: ByteArray, flags: Int = 0, track: Int = 1) = el("A3", block(ms, data, flags, track))
    private fun group(ms: Int, data: ByteArray, alpha: ByteArray?, id: Int = 1) = el("A0", el("A1", block(ms, data)),
        alpha?.let { el("75A1", el("A6", el("EE", byteArrayOf(id.toByte())), el("A5", it))) } ?: ByteArray(0))

    private fun file(vararg blocks: ByteArray, alpha: Boolean = false, codec: String = "V_VP9", extraTrack: ByteArray = ByteArray(0),
                     clusterSize: Int? = null, info: ByteArray = ByteArray(0)): ByteArray {
        val track = el("AE", el("D7", byteArrayOf(1)), el("86", codec.encodeToByteArray()), extraTrack,
            el("E0", el("53C0", byteArrayOf(if (alpha) 1 else 0))))
        val cluster = el("E7", byteArrayOf(0)) + blocks.fold(ByteArray(0)) { a, b -> a + b }
        return el("1A45DFA3", ByteArray(4)) + el("18538067", info + el("1654AE6B", track) + el("1F43B675", cluster, clusterSize ?: cluster.size))
    }

    private fun bytes(file: ByteArray, s: ByteSpan) = file.copyOfRange(s.start, s.end)

    @Test fun ffmpegsSeeThroughVideoGivesBothPicturesOfEachFrame() {
        val video = assertNotNull(WebmVideo.read(TestWebm.seeThrough))
        assertTrue(video.seeThrough)
        assertEquals(16 to 16, video.width to video.height)
        assertEquals(listOf(0, 100), video.frames.map { it.timeMs })
        assertEquals(200, video.durationMs)
        val solid = assertNotNull(WebmVideo.read(TestWebm.solid))
        assertFalse(solid.seeThrough)
        assertEquals(2, solid.frames.size)
    }

    @Test fun colorsAndTransparencyArePairedByBlock() {
        val f = file(group(0, key(), key(space = 0)), group(33, later, byteArrayOf(0x86.toByte(), 9)), alpha = true)
        val video = assertNotNull(WebmVideo.read(f))
        assertContentEquals(key(), bytes(f, video.frames[0].color))
        assertContentEquals(key(space = 0), bytes(f, assertNotNull(video.frames[0].alpha)))
        assertContentEquals(byteArrayOf(0x86.toByte(), 9), bytes(f, assertNotNull(video.frames[1].alpha)))
        assertEquals(listOf(33, 33), video.durations)
        assertEquals(YuvMatrix.BT601, video.matrix)
    }

    @Test fun transparencyMissingForAPictureIsNotUsable() {
        assertNull(WebmVideo.read(file(group(0, key(), key()), group(33, later, null), alpha = true)))
        assertNull(WebmVideo.read(file(group(0, key(), null), group(33, later, key()), alpha = true)))
        assertNull(WebmVideo.read(file(group(0, key(), key(256, 256)), alpha = true)), "the two pictures differ in size")
    }

    @Test fun additionsThatAreNotTransparencyAreIgnored() {
        assertFalse(assertNotNull(WebmVideo.read(file(group(0, key(), key()), alpha = false))).seeThrough)
        assertFalse(assertNotNull(WebmVideo.read(file(group(0, key(), key(), id = 4), alpha = true))).seeThrough)
    }

    @Test fun whatTheFileSaysAboutItsLengthIsNotBelieved() {
        val duration = el("1549A966", el("2AD7B1", hex("0F4240")), el("4489", ByteArray(4)))
        assertEquals(3000, assertNotNull(WebmVideo.read(file(simple(0, key()), simple(1000, later), simple(2000, later), info = duration))).durationMs)
    }

    @Test fun limitsHold() {
        assertNull(WebmVideo.read(file(simple(0, key(4000, 100)))), "too wide")
        assertNull(WebmVideo.read(file(simple(0, key()), simple(33, key(256, 512)))), "grows or shrinks on the way")
        assertNull(WebmVideo.read(file(simple(0, key()), codec = "V_VP8")))
        assertNull(WebmVideo.read(file(simple(0, key()), extraTrack = el("6D80", ByteArray(3)))), "packed pictures")
        assertNull(WebmVideo.read(file(simple(0, later))), "doesn't start with a key picture")
        assertNull(WebmVideo.read(file(simple(0, key(), flags = 0x02))), "several pictures in one block")
        assertNull(WebmVideo.read(file(simple(0, key(), track = 2))), "sound or another track")
        val many = assertNotNull(WebmVideo.read(file(simple(0, key()), *Array(2000) { simple(it, later) })))
        assertEquals(WebmVideo.MAX_FRAMES, many.frames.size)
        val long = assertNotNull(WebmVideo.read(file(simple(0, key()), simple(9000, later), simple(11_000, later))))
        assertEquals(2, long.frames.size)
    }

    @Test fun aWrongClusterSizeAndACutOffEndKeepThePicturesThatAreThere() {
        val blocks = arrayOf(simple(0, key()), simple(33, later), simple(66, later))
        for (size in listOf(0, 7, 100_000)) assertEquals(3, assertNotNull(WebmVideo.read(file(*blocks, clusterSize = size))).frames.size)
        val whole = file(*blocks)
        assertEquals(2, assertNotNull(WebmVideo.read(whole.copyOf(whole.size - 1))).frames.size)
    }

    @Test fun strayBytesBetweenThePartsAreSteppedOver() {
        val stray = el("EC", ByteArray(20)) + byteArrayOf(0)
        val video = assertNotNull(WebmVideo.read(file(simple(0, key()), simple(33, later), info = stray)))
        assertEquals(2, video.frames.size)
        // Seen in a real Telegram sticker: a part one byte too long, so that the tracks after it are missed.
        val index = el("114D9B74", el("53AB", hex("1654AE6B")))
        val greedy = index + el("1549A966", ByteArray(3), size = 4)
        assertEquals(2, assertNotNull(WebmVideo.read(file(simple(0, key()), simple(33, later), info = greedy))).frames.size)
    }

    @Test fun damagedFilesNeverCrash() {
        assertNull(WebmVideo.read(ByteArray(0)))
        assertNull(WebmVideo.read(TestWebp.vp8()))
        val samples = listOf(TestWebm.seeThrough, TestWebm.solid, file(group(0, key(), key()), group(33, later, later), alpha = true))
        val random = Random(1)
        for (sample in samples) {
            for (n in sample.indices) WebmVideo.read(sample.copyOf(n))
            for (n in sample.indices) for (v in listOf(0, 1, 0x7f, 0x80, 0xff)) WebmVideo.read(sample.copyOf().also { it[n] = v.toByte() })
            repeat(5_000) {
                val broken = sample.copyOf()
                repeat(8) { broken[random.nextInt(broken.size)] = random.nextInt().toByte() }
                WebmVideo.read(broken)?.frames?.forEach { f -> bytes(broken, f.color); f.alpha?.let { bytes(broken, it) } }
            }
        }
    }

    private fun plane(vararg v: Int, row: Int = v.size, step: Int = 1) = YuvPlane(ByteArray(v.size) { v[it].toByte() }, row, step)

    @Test fun picturesBecomeColorsWithTheirTransparency() {
        val out = IntArray(4)
        // Black, white, and red as BT.601 has it, clear and half clear; U and V lie interleaved as phones hand them out.
        val y = plane(16, 235, 81, 81, row = 4); val uv = byteArrayOf(128.toByte(), 128.toByte(), 90, 240.toByte())
        YuvToArgb(YuvMatrix.BT601, false).convert(4, 1, y, YuvPlane(uv, 4, 2), YuvPlane(uv, 4, 2, 1), plane(255, 253, 2, 128), out)
        assertEquals("ff000000", out[0].toUInt().toString(16))
        assertEquals("ffffffff", out[1].toUInt().toString(16))
        assertEquals(0, out[2], "nearly clear is clear")
        assertEquals(128, out[3] ushr 24)
        assertTrue((out[3] shr 16 and 255) >= 253 && (out[3] shr 8 and 255) <= 2 && (out[3] and 255) <= 2, out[3].toUInt().toString(16))
    }
}
