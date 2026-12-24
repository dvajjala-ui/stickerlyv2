package app.stickerdock.ui

import coil3.decode.SkiaImageDecoder
import coil3.request.ImageRequest

private val firstFrame = SkiaImageDecoder.Factory()

/**
 * The app registers a decoder that plays ([MovingPictures]); Coil's own stops at the first frame. As on Android, the
 * extra cache key keeps the still from being handed out for a request that wants the sticker to move.
 */
internal actual fun ImageRequest.Builder.firstFrameOnly(): ImageRequest.Builder =
    decoderFactory(firstFrame).memoryCacheKeyExtra("frame", "first")
