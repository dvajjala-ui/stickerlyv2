package app.stickerdock.ui

import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest

/** One decoder for the whole app: each holds the limit on how many pictures are decoded side by side. */
private val firstFrame = BitmapFactoryDecoder.Factory()

/**
 * The app registers a decoder that plays; Android's plain bitmap decoder stops at the first frame. The extra cache key
 * matters: without it the still could be handed out later for a request that wants the sticker to move.
 */
internal actual fun ImageRequest.Builder.firstFrameOnly(): ImageRequest.Builder =
    decoderFactory(firstFrame).memoryCacheKeyExtra("frame", "first")
