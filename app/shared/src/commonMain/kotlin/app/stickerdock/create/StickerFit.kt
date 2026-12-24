package app.stickerdock.create

import app.stickerdock.core.AnimationEncoder
import app.stickerdock.core.AnimationLimits
import app.stickerdock.core.AnimationResult
import app.stickerdock.core.StickerFrames
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp

/** The platform's WebP encoder gave nothing back: no sticker can be made at all, whatever the picture. */
class NoEncoderException : RuntimeException("No WebP encoder")

/** Finds the best quality that fits WhatsApp's limits. What comes back has passed [StickerRules]. */
object StickerFit {
    /** Android's ladder. It never asks for 100, which some encoders take to mean lossless. */
    val QUALITIES = listOf(92, 85, 78, 70, 62, 54, 46, 38, 30, 22)

    /**
     * A still sticker from [encode] (quality → WebP), or null when it stays over 100 KB at the lowest quality.
     * Throws [NoEncoderException] when the encoder returns nothing.
     */
    fun still(encode: (quality: Int) -> ByteArray?): ByteArray? {
        for (quality in QUALITIES) {
            val out = encode(quality) ?: throw NoEncoderException()
            if (StickerRules.problem(StickerKind.STATIC, Webp.inspect(out), out.size) == null) return out
            if (out.size <= StickerRules.STATIC_MAX_BYTES) return null // small enough yet still refused: quality won't help
        }
        return null
    }

    /** What making a moving sticker came to, so the screen can give a plain next step. */
    sealed interface Moving {
        /**
         * [lengthMs] and [fps] are what the search for 500 KB settled on; [note] says what that cost, or is null when
         * nothing visible was given up.
         */
        class Made(val bytes: ByteArray, val lengthMs: Long, val fps: Int, val note: String?) : Moving
        data object CantRead : Moving
        data object NoMotion : Moving
        data object TooHeavy : Moving
        data object NoEncoder : Moving
    }

    fun videoLimits(): AnimationLimits =
        AnimationLimits(firstStep = 1, slowestStep = ClipMath.FPS / ClipMath.MIN_FPS, mayShorten = true, tolerance = VIDEO_TOLERANCE)

    /** A GIF or animated WebP keeps its length; frames are thinned first (see [AnimationEncoder.limitsFor]). */
    fun importLimits(durations: List<Int>, tolerance: Int = IMPORT_TOLERANCE): AnimationLimits =
        AnimationEncoder.limitsFor(durations, tolerance)

    /** Encodes [frames]. [Moving.Made.fps] and the note assume frames sampled at [ClipMath.FPS], as the video creator's are. */
    fun moving(frames: StickerFrames, limits: AnimationLimits): Moving = try {
        when (val made = AnimationEncoder.encode(frames, limits)) {
            is AnimationResult.Made -> {
                val problem = StickerRules.problem(StickerKind.ANIMATED, Webp.inspect(made.bytes), made.bytes.size)
                if (problem != null) Moving.TooHeavy
                else (ClipMath.FPS / made.step).coerceAtLeast(1).let { fps ->
                    Moving.Made(made.bytes, made.durationMs.toLong(), fps, ClipMath.fitNote(made.durationMs.toLong(), fps, made.shortened))
                }
            }
            AnimationResult.Still -> Moving.NoMotion
            AnimationResult.TooHeavy -> Moving.TooHeavy
        }
    } catch (_: NoEncoderException) {
        Moving.NoEncoder
    } catch (_: UnreadableFrameException) {
        Moving.CantRead
    }

    // Colour noise a camera or a lossy source makes between two frames of a picture that isn't moving; Android's values.
    private const val VIDEO_TOLERANCE = 8
    private const val IMPORT_TOLERANCE = 6
}

/** Not even the first frame of the clip can be decoded. */
class UnreadableFrameException : RuntimeException("No decodable frame")
