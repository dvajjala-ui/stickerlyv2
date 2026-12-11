package app.stickerdock.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.stickerdock.core.Rating
import app.stickerdock.discover.RemoteSticker

internal fun toggleRemoteLike(app: AppModel, sticker: RemoteSticker) {
    if (sticker.adult && !app.adultEnabled) return
    app.library.toggleDiscoverLike(sticker.id, sticker.sha256, if (sticker.adult) Rating.ADULT else Rating.GENERAL)
}

@Composable
internal fun RemoteLikeButton(app: AppModel, sticker: RemoteSticker) {
    val rating = if (sticker.adult) Rating.ADULT else Rating.GENERAL
    val state by remember(app.library, sticker.id, sticker.sha256, rating) {
        app.library.discoverLikedFlow(sticker.id, sticker.sha256, rating)
    }.collectAsState(null)
    val liked = state == true
    IconToggleButton(checked = liked, enabled = state != null, onCheckedChange = { toggleRemoteLike(app, sticker) }) {
        Icon(if (liked) DockIcons.HeartFilled else DockIcons.Heart, if (liked) "Unlike sticker" else "Like sticker",
            tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
