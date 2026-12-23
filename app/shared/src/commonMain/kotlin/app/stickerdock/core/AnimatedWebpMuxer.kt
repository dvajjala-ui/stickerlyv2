package app.stickerdock.core

/**
 * Builds animated WebP files on a 512² canvas from still WebP images that a platform encoder produced (Android
 * Bitmap.compress, iOS SDWebImage). [mux] takes whole pictures; [muxParts] takes only what changed after the first
 * one, which holds more frames in the same size ([AnimationEncoder] makes such parts). Ported from v1.
 */
object AnimatedWebpMuxer {
    /** 10 s at 15 frames a second. */
    const val MAX_FRAMES = 150

    /** Bytes a part adds to its still WebP: the frame header, less the file header that is dropped. */
    const val PART_OVERHEAD = 12

    fun mux(frames: List<ByteArray>, frameMs: Int, maximumBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray =
        mux(frames, List(frames.size) { frameMs }, maximumBytes)

    /** Per-frame durations (ms); each ≥8, total ≤10 s. */
    fun mux(frames: List<ByteArray>, durations: List<Int>, maximumBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray {
        require(frames.size in 2..120) { "Use 2 to 120 frames" }
        require(durations.size == frames.size && durations.all { it in StickerRules.MIN_FRAME_MS..65_535 } &&
            durations.sum() <= StickerRules.MAX_ANIMATION_MS) { "Choose a shorter moving clip" }
        val whole = FrameDelta.whole()
        return build(frames.mapIndexed { i, frame -> FramePart(whole, durations[i], imageChunks(frame, whole)) }, maximumBytes)
    }

    /**
     * Each part replaces its rectangle of the picture before it, clear pixels included. The first part covers the
     * canvas; offsets are even, because WebP stores them halved. Times as in [mux].
     */
    fun muxParts(parts: List<FramePart>, maximumBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray {
        require(parts.size in 2..MAX_FRAMES) { "Use 2 to $MAX_FRAMES frames" }
        require(parts.all { it.durationMs in StickerRules.MIN_FRAME_MS..65_535 } &&
            parts.sumOf { it.durationMs } <= StickerRules.MAX_ANIMATION_MS) { "Choose a shorter moving clip" }
        require(parts.first().rect == FrameDelta.whole()) { "The first frame must fill the canvas" }
        require(parts.map { it.rect }.all {
            it.x >= 0 && it.y >= 0 && it.x % 2 == 0 && it.y % 2 == 0 && it.width > 0 && it.height > 0 &&
                it.right <= StickerRules.PIXELS && it.bottom <= StickerRules.PIXELS
        }) { "Parts must lie inside the canvas at even offsets" }
        return build(parts.map { FramePart(it.rect, it.durationMs, imageChunks(it.webp, it.rect)) }, maximumBytes)
    }

    /** [parts] hold bare image chunks here, not whole WebP files. */
    private fun build(parts: List<FramePart>, maximumBytes: Int): ByteArray {
        val first = parts.first()
        require(parts.drop(1).any { it.rect != first.rect || !it.webp.contentEquals(first.webp) }) { "No visible motion in this section" }
        val body = ByteWriter()
        body.write("WEBP".encodeToByteArray())
        body.chunk("VP8X", ByteWriter().apply {
            write(byteArrayOf(0x12, 0, 0, 0)) // alpha + animation
            uint(StickerRules.PIXELS - 1, 3); uint(StickerRules.PIXELS - 1, 3)
        }.toByteArray())
        body.chunk("ANIM", ByteArray(6)) // transparent background, loop forever
        parts.forEach { part ->
            body.chunk("ANMF", ByteWriter().apply {
                uint(part.rect.x / 2, 3); uint(part.rect.y / 2, 3); uint(part.rect.width - 1, 3); uint(part.rect.height - 1, 3)
                uint(part.durationMs, 3); write(2) // dispose none, do not blend: the part replaces what was there
                write(part.webp)
            }.toByteArray())
            require(body.size() + 8 <= maximumBytes) { "Animation is too detailed. Shorten it or lower the frame rate." }
        }
        val out = ByteWriter().apply { write("RIFF".encodeToByteArray()); uint(body.size(), 4); write(body.toByteArray()) }
            .toByteArray()
        check(Webp.inspect(out)?.frames == parts.size) { "Could not validate animation" }
        return out
    }

    /** Wraps a simple static WebP in a VP8X container (some decoders insist on it). */
    fun extendedStatic(bytes: ByteArray): ByteArray {
        val image = imageChunks(bytes, FrameDelta.whole())
        val tag = image.decodeToString(0, 4)
        val alpha = tag == "ALPH" || (tag == "VP8L" && image.size >= 13 && (image[12].toInt() and 0x10) != 0)
        val body = ByteWriter().apply {
            write("WEBP".encodeToByteArray())
            chunk("VP8X", byteArrayOf(if (alpha) 0x10 else 0, 0, 0, 0, 0xff.toByte(), 1, 0, 0xff.toByte(), 1, 0))
            write(image)
        }.toByteArray()
        return ByteWriter().apply { write("RIFF".encodeToByteArray()); uint(body.size, 4); write(body) }.toByteArray()
    }

    /** Extracts ALPH + VP8/VP8L chunks of a single static frame the size of [rect]. */
    private fun imageChunks(bytes: ByteArray, rect: FrameRect): ByteArray {
        val info = Webp.inspect(bytes)
        require(info != null && !info.animated && info.width == rect.width && info.height == rect.height) {
            "Frames must be static ${rect.width} × ${rect.height} WebP images"
        }
        var offset = 12
        val result = ByteWriter()
        val end = (Webp.u32(bytes, 4) + 8).toInt()
        while (offset + 8 <= end) {
            val tag = Webp.ascii(bytes, offset, 4)
            val length = Webp.u32(bytes, offset + 4).toInt()
            val total = 8 + length + (length and 1)
            if (tag == "ALPH" || tag == "VP8 " || tag == "VP8L") result.write(bytes, offset, minOf(total, end - offset))
            offset += total
        }
        return result.toByteArray()
    }
}
