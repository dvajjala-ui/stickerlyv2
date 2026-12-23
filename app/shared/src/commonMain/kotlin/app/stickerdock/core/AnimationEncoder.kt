package app.stickerdock.core

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** An animation a platform can draw on the 512 × 512 canvas and encode, one frame at a time. */
interface StickerFrames {
    val count: Int
    fun durationMs(index: Int): Int

    /** A new pass from the first frame begins. */
    fun restart() {}

    /** Draws frame [index] and copies the canvas into [pixels] (ARGB, not premultiplied). Indexes only go up in a pass. */
    fun draw(index: Int, pixels: IntArray)

    /** Frame [index] is left out. A source whose frames build on the one before still has to decode it. */
    fun skip(index: Int) {}

    /** The last drawn frame, cut to [rect], as a still WebP of exactly that size. */
    fun encode(rect: FrameRect, quality: Int): ByteArray
}

/**
 * How far the search may go. Frames are thinned by keeping every [firstStep]-th to every [slowestStep]-th one.
 * After that a video gets shorter ([mayShorten]); an imported animation keeps its length and loses more frames.
 */
data class AnimationLimits(
    val firstStep: Int = 1,
    val slowestStep: Int = 3,
    val mayShorten: Boolean = false,
    /** Colour differences up to this (0 to 255) count as "not changed": noise in videos and lossy sources. */
    val tolerance: Int = 2,
    val passes: Int = 6,
)

sealed interface AnimationResult {
    /** [sampled] pictures were kept, [parts] of them had something new to store. [step] is the thinning settled on. */
    class Made(val bytes: ByteArray, val step: Int, val quality: Int, val sampled: Int, val parts: Int,
               val durationMs: Int, val shortened: Boolean) : AnimationResult {
        val framesPerSecond get() = sampled * 1000f / max(1, durationMs)
    }
    /** Nothing moves, so this would be a still. */
    data object Still : AnimationResult
    /** Over the size limit even at the lowest settings. */
    data object TooHeavy : AnimationResult
}

/** One way to encode an animation: WebP quality, every [step]-th frame, and only the first [frames] source frames. */
data class AnimationTrial(val quality: Int, val step: Int, val frames: Int)

/**
 * Chooses the settings of each pass. The first pass keeps the most frames and also measures what changes between
 * them ([changes], one per [firstStep] frames, null for no change). From that and the bytes a pass produced, the size
 * of every other setting can be estimated, so the search goes straight to the smoothest one expected to fit.
 */
class AnimationPlan(private val usable: Int, private val maxBytes: Int, private val limits: AnimationLimits,
                    private val canvasArea: Int = StickerRules.PIXELS * StickerRules.PIXELS) {
    private val firstStep = limits.firstStep.coerceIn(1, max(1, usable - 1))
    private val slowestStep = limits.slowestStep.coerceIn(firstStep, max(firstStep, usable - 1))

    /** Best first: frame rate down to the slowest step at a good quality, then quality, then length or more frames. */
    val trials: List<AnimationTrial> = buildList {
        for (step in firstStep..slowestStep) for (q in START_QUALITY downTo GOOD_QUALITY step 5) add(AnimationTrial(q, step, usable))
        for (q in GOOD_QUALITY - 5 downTo FAIR_QUALITY step 5) add(AnimationTrial(q, slowestStep, usable))
        if (limits.mayShorten) {
            for (q in FAIR_QUALITY - 5 downTo MIN_QUALITY step 5) add(AnimationTrial(q, slowestStep, usable))
            for (share in 90 downTo 5 step 5) add(AnimationTrial(MIN_QUALITY, slowestStep, max(slowestStep + 1, usable * share / 100)))
        } else {
            var step = slowestStep
            while (step < usable - 1) {
                step = min(usable - 1, max(step + 1, step * 6 / 5))
                add(AnimationTrial(GOOD_QUALITY, step, usable))
                add(AnimationTrial(FAIR_QUALITY, step, usable))
            }
            add(AnimationTrial(MIN_QUALITY, step, usable))
        }
    }.distinct()

    private class Measured(val quality: Int, val firstBytes: Int, val restBytes: Int, val restArea: Long)

    private var changes: List<FrameRect?> = emptyList()
    private var measured: Measured? = null
    private val firstSizes = mutableMapOf<Int, Int>()
    private val tried = mutableSetOf<AnimationTrial>()
    private val tooBig = mutableListOf<AnimationTrial>()
    private val still = mutableSetOf<Int>()
    private var best: AnimationTrial? = null
    private var bestBytes = 0
    private var refined = false

    fun first(): AnimationTrial = trials.first()

    fun learnChanges(perFirstStep: List<FrameRect?>) { changes = perFirstStep }

    /**
     * What a pass came to. [firstBytes] is the first picture, [restBytes] and [restArea] the parts after it, as far as
     * the pass got before it went over. [bytes] is the size of the finished file, or null when it did not fit.
     */
    fun learn(trial: AnimationTrial, firstBytes: Int, restBytes: Int, restArea: Long, bytes: Int?) {
        tried += trial
        measured = Measured(trial.quality, firstBytes, restBytes, restArea)
        firstSizes[trial.quality] = firstBytes
        if (bytes == null) tooBig += trial else { best = trial; bestBytes = bytes } // after a fit only better ones are tried
    }

    /** Every frame this step keeps looks the same (a blink between two pictures, say): never use it. */
    fun learnStill(trial: AnimationTrial) { tried += trial; still += trial.step }

    /** The next pass worth making, or null when the search is over. */
    fun next(): AnimationTrial? {
        if (measured == null) return null
        val open = trials.filter { t ->
            t !in tried && t.step !in still && tooBig.none { it.step >= t.step && it.quality <= t.quality && it.frames <= t.frames }
        }
        val done = best
        if (done != null) {
            // It fits. One more pass only when plenty of room is left and it buys something you can see.
            if (refined || bestBytes > maxBytes * ROOM_LEFT) return null
            refined = true
            return open.takeWhile { trials.indexOf(it) < trials.indexOf(done) }
                .firstOrNull { (it.step < done.step || it.quality >= done.quality + 10) && estimate(it) <= maxBytes * TARGET }
        }
        // The first miss is only the measurement; every guess that misses after it makes the next one more careful.
        val target = maxBytes * max(0.4, TARGET - 0.07 * (tooBig.size - 1))
        return open.firstOrNull { estimate(it) <= target } ?: open.minByOrNull { estimate(it) }
    }

    /** Expected file size of [trial], from the last pass. */
    fun estimate(trial: AnimationTrial): Double {
        val m = measured ?: return 0.0
        val scale = (trial.quality.toDouble() / m.quality).pow(qualityPower())
        val perPixel = if (m.restArea > 0) m.restBytes.toDouble() / m.restArea else m.firstBytes.toDouble() / canvasArea
        return HEADER_BYTES + scale * (m.firstBytes + perPixel * storedArea(trial))
    }

    /**
     * How strongly size follows quality. It differs a lot (flat drawings about 0.35, photos about 1.2), but every pass
     * encodes the same first picture, so two passes at different qualities tell what it is for this animation.
     */
    private fun qualityPower(): Double {
        val low = firstSizes.keys.minOrNull() ?: return TYPICAL_POWER
        val high = firstSizes.keys.max()
        if (low == high) return TYPICAL_POWER
        return (ln(firstSizes.getValue(high).toDouble() / firstSizes.getValue(low)) / ln(high.toDouble() / low)).coerceIn(0.1, 2.0)
    }

    /** Pixels stored after the first picture: each kept frame covers everything that changed since the kept one before. */
    fun storedArea(trial: AnimationTrial): Long {
        var area = 0L
        var kept = trial.step
        while (kept < trial.frames) {
            var union: FrameRect? = null
            for (k in changes.indices) {
                val at = k * firstStep
                if (k > 0 && at > kept - trial.step && at - firstStep < kept) changes[k]?.let { union = union?.union(it) ?: it }
            }
            area += union?.let { FrameDelta.toStore(it).area } ?: 0
            kept += trial.step
        }
        return area
    }

    companion object {
        const val START_QUALITY = 75
        /** Frames are given up before quality goes below this. */
        const val GOOD_QUALITY = 50
        /** The least an imported animation gets, until only two pictures are left. */
        const val FAIR_QUALITY = 40
        const val MIN_QUALITY = 30
        const val HEADER_BYTES = 44
        private const val TYPICAL_POWER = 0.7
        private const val TARGET = 0.95
        private const val ROOM_LEFT = 0.85
    }
}

/**
 * Animation → WhatsApp animated sticker with as many frames as 500 KB allows. Frames after the first store only the
 * rectangle that changed, frames that change nothing lengthen the one before, and [AnimationPlan] picks frame rate and
 * quality. Keeps two canvases of pixels and the encoded parts in memory, never the frames.
 */
object AnimationEncoder {
    /** What counts as smooth. More frames a second cost bytes without looking better on a sticker. */
    const val SMOOTH_FPS = 15
    const val SLOWEST_FPS = 5

    /**
     * Limits for a source with frames of [durations] ms: about [SMOOTH_FPS] at most (a 20 fps GIF keeps its frames),
     * thinned to [SLOWEST_FPS] before quality suffers.
     */
    fun limitsFor(durations: List<Int>, tolerance: Int): AnimationLimits {
        val average = max(1.0, durations.average())
        val tooMany = (durations.size + AnimatedWebpMuxer.MAX_FRAMES - 1) / AnimatedWebpMuxer.MAX_FRAMES
        val first = maxOf(1, tooMany, (1000.0 / SMOOTH_FPS / average).roundToInt())
        return AnimationLimits(first, max(first, (1000.0 / SLOWEST_FPS / average + 0.05).toInt()), tolerance = tolerance)
    }

    /** How many of the first frames fit WhatsApp's 10 s. */
    fun usableFrames(count: Int, durationMs: (Int) -> Int): Int {
        var elapsed = 0
        for (i in 0 until count) {
            elapsed += durationMs(i)
            if (elapsed > StickerRules.MAX_ANIMATION_MS) return i
        }
        return count
    }

    fun encode(frames: StickerFrames, limits: AnimationLimits, maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES): AnimationResult {
        val usable = usableFrames(frames.count, frames::durationMs)
        if (usable < 2) return AnimationResult.Still
        val plan = AnimationPlan(usable, maxBytes, limits)
        val picker = FramePicker(tolerance = limits.tolerance)
        val pixels = IntArray(StickerRules.PIXELS * StickerRules.PIXELS)
        var made: AnimationResult.Made? = null
        var trial: AnimationTrial? = plan.first()
        var pass = 0
        while (trial != null && pass < limits.passes) {
            val result = attempt(frames, trial, maxBytes, picker, pixels, measureAll = pass == 0)
            if (pass++ == 0) {
                // Nothing changed in the densest pass, so nothing moves at all.
                if (result.changes.drop(1).all { it == null }) return AnimationResult.Still
                plan.learnChanges(result.changes)
            }
            if (!result.over && result.parts.size < 2) {
                plan.learnStill(trial)
            } else {
                val bytes = if (result.over) null else AnimatedWebpMuxer.muxParts(result.parts, maxBytes)
                plan.learn(trial, result.firstBytes, result.restBytes, result.restArea, bytes?.size)
                if (bytes != null) made = AnimationResult.Made(bytes, trial.step, trial.quality, result.sampled,
                    result.parts.size, result.parts.sumOf { it.durationMs }, shortened = trial.frames < usable)
            }
            trial = plan.next()
        }
        return made ?: AnimationResult.TooHeavy
    }

    private class Attempt(val parts: List<FramePart>, val changes: List<FrameRect?>, val sampled: Int, val over: Boolean,
                          val firstBytes: Int, val restBytes: Int, val restArea: Long)

    /** One pass. Stops encoding once it is over [maxBytes]; with [measureAll] it still looks at the remaining frames. */
    private fun attempt(frames: StickerFrames, trial: AnimationTrial, maxBytes: Int, picker: FramePicker, pixels: IntArray,
                        measureAll: Boolean): Attempt {
        val rects = mutableListOf<FrameRect>()
        val webps = mutableListOf<ByteArray>()
        val times = mutableListOf<Int>()
        val changes = mutableListOf<FrameRect?>()
        var total = AnimationPlan.HEADER_BYTES
        var firstBytes = 0
        var restArea = 0L
        var over = false
        picker.restart()
        frames.restart()
        for (i in 0 until trial.frames) {
            var rect: FrameRect? = null
            if (i % trial.step == 0) {
                frames.draw(i, pixels)
                rect = picker.next(pixels)
                changes += rect
            } else {
                frames.skip(i)
            }
            if (over) continue
            if (rect == null) {
                times[times.lastIndex] += frames.durationMs(i) // nothing new to show: the picture before stays longer
                continue
            }
            val webp = frames.encode(rect, trial.quality)
            val size = webp.size + AnimatedWebpMuxer.PART_OVERHEAD
            total += size
            if (rects.isEmpty()) firstBytes = size else restArea += rect.area
            rects += rect; webps += webp; times += frames.durationMs(i)
            if (total > maxBytes) {
                over = true
                if (!measureAll) break
                webps.clear() // only the measurements matter now
            }
        }
        val parts = if (over) emptyList() else rects.indices.map { FramePart(rects[it], times[it], webps[it]) }
        return Attempt(parts, changes, changes.size, over, firstBytes, total - AnimationPlan.HEADER_BYTES - firstBytes, restArea)
    }
}
