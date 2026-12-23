@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios.create

import androidx.compose.ui.graphics.ImageBitmap
import app.stickerdock.create.ClipLoad
import app.stickerdock.create.ClipMath
import app.stickerdock.create.CreateText
import app.stickerdock.create.MovingClip
import app.stickerdock.create.StickerWork
import app.stickerdock.ios.Dirs
import kotlin.concurrent.Volatile
import kotlinx.cinterop.CValue
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.readValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.tracksWithMediaType
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.kCMTimePositiveInfinity
import platform.CoreMedia.kCMTimeZero
import platform.Foundation.NSData
import platform.Foundation.NSURL

/** A video file the app owns a copy of; the copy goes when the creator closes. */
internal class VideoClip private constructor(asset: AVURLAsset, override val durationMs: Long, private val folder: String) : MovingClip {
    private val generator = AVAssetImageGenerator(asset = asset).apply { appliesPreferredTrackTransform = true } // upright, as filmed
    @Volatile private var open = true

    override fun frame(ms: Long, side: Int, exact: Boolean): ImageBitmap? = if (!open) null else autoreleasepool {
        val slack: CValue<CMTime> = if (exact) kCMTimeZero.readValue() else kCMTimePositiveInfinity.readValue()
        generator.requestedTimeToleranceBefore = slack
        generator.requestedTimeToleranceAfter = slack
        generator.maximumSize = CGSizeMake(side.toDouble(), side.toDouble())
        val image = generator.copyCGImageAtTime(CMTimeMake(ms, 1000), actualTime = null, error = null) ?: return@autoreleasepool null
        try { Pictures.picture(image, side) } finally { CGImageRelease(image) }
    }

    override fun close() {
        open = false
        Dirs.remove(folder)
    }

    companion object {
        fun open(url: NSURL, folder: String): ClipLoad {
            val asset = AVURLAsset(uRL = url, options = null)
            val seconds = CMTimeGetSeconds(asset.duration)
            val durationMs = if (seconds.isFinite()) (seconds * 1000).toLong() else 0L
            if (durationMs <= 0 || asset.tracksWithMediaType(AVMediaTypeVideo).isEmpty()) return ClipLoad.Failed(CreateText.CANT_OPEN_CLIP)
            return checked(VideoClip(asset, durationMs, folder))
        }
    }
}

/** A GIF or animated WebP in the video creator: the frame showing at a moment is its picture for that moment. */
internal class GifClip(private val animation: AnimatedPicture) : MovingClip {
    override val durationMs = animation.durations.sumOf { it.toLong() }
    override fun frame(ms: Long, side: Int, exact: Boolean) = animation.frame(ClipMath.frameAt(ms, animation.durations), side)

    /** Closed on the thread the frames are read on, so never while one is being decoded. */
    override fun close() {
        CoroutineScope(StickerWork).launch { animation.close() }
    }

    companion object {
        fun open(data: NSData): ClipLoad {
            val animation = AnimatedPicture.open(data) ?: return ClipLoad.Failed("That picture doesn't move. Pick a GIF or a video.")
            return checked(GifClip(animation))
        }
    }
}

/** Catches a clip that is too short or can't be decoded before the editor opens. */
private fun checked(clip: MovingClip): ClipLoad = when {
    clip.durationMs < ClipMath.MIN_CLIP_MS -> ClipLoad.Failed("This clip is too short for a moving sticker. Try a longer one.")
    clip.frame(0, 64, exact = false) == null -> ClipLoad.Failed(CreateText.CANT_OPEN_CLIP)
    else -> ClipLoad.Ready(clip)
}.also { if (it is ClipLoad.Failed) clip.close() }
