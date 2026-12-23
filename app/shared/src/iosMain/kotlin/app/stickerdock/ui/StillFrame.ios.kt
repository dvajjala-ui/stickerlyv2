package app.stickerdock.ui

import coil3.request.ImageRequest

/** Coil draws only the first frame here already. */
internal actual fun ImageRequest.Builder.firstFrameOnly(): ImageRequest.Builder = this
