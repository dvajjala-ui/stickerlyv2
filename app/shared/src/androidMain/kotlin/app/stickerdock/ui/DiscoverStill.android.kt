package app.stickerdock.ui

import coil3.decode.BitmapFactoryDecoder
import coil3.decode.Decoder

/** Android's plain bitmap reader takes the first frame of a moving WebP and stops there. */
internal actual fun stillDecoder(): Decoder.Factory? = BitmapFactoryDecoder.Factory()
