package app.stickerdock.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest

/**
 * The picture at [url] for a tile. The loader plays every moving sticker it is given, and a wall holds dozens: with
 * [play] off only the first frame is read ([firstFrameOnly]), which costs one picture instead of a running animation.
 */
@Composable
internal fun rememberArt(url: String, play: Boolean): Any {
    val context = LocalPlatformContext.current
    return remember(url, play, context) { if (play) url else ImageRequest.Builder(context).data(url).firstFrameOnly().build() }
}
