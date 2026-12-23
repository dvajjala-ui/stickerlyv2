package app.stickerdock.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.compose.LocalPlatformContext
import coil3.decode.Decoder
import coil3.request.ImageRequest

/** Decodes only the first picture of a moving sticker; null where the platform's loader shows moving ones still anyway. */
internal expect fun stillDecoder(): Decoder.Factory?

private const val STILL = "still"

/**
 * The picture at [url] for a tile. The loader plays every moving sticker it is given, and a wall holds dozens: with
 * [play] off only the first frame is read, which costs one picture instead of a running animation. The still has its own
 * place in the memory cache, so a sticker that plays elsewhere is never handed the still, nor the other way round.
 */
@Composable
internal fun rememberArt(url: String, play: Boolean): Any {
    val context = LocalPlatformContext.current
    return remember(url, play, context) {
        val decoder = if (play) null else stillDecoder()
        if (decoder == null) url
        else ImageRequest.Builder(context).data(url).decoderFactory(decoder).memoryCacheKeyExtra(STILL, "1").build()
    }
}
