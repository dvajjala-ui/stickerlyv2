package app.stickerdock.create

import kotlin.math.max
import kotlin.math.min

/** A centred photo opening with a border drawn inside the safe WebP area. */
enum class PhotoFrame(val cornerRatio: Float, val title: String) {
    NONE(0f, "None"),
    ROUND(.5f, "Circle"),
    ROUNDED(.17f, "Rounded square"),
}

/** Shared coordinates keep Android and iPhone previews and exports aligned. */
object PhotoFramePlacement {
    fun opening(centerY: Float, captionSpace: Float): StickerPlacement.Box {
        val half = min(168f, (StickerPlacement.SAFE.height - captionSpace) / 2f - 18f)
        val centerX = StickerPlacement.SAFE.centerX
        return StickerPlacement.Box(centerX - half, centerY - half, centerX + half, centerY + half)
    }

    fun photo(opening: StickerPlacement.Box, width: Int, height: Int, zoom: Float, x: Float, y: Float): StickerPlacement.Box {
        val scale = max(opening.width / width, opening.height / height) * zoom.coerceIn(1f, 3f)
        val w = width * scale
        val h = height * scale
        val roomX = (w - opening.width).coerceAtLeast(0f) / 2f
        val roomY = (h - opening.height).coerceAtLeast(0f) / 2f
        val dx = (x * StickerPlacement.SIZE).coerceIn(-roomX, roomX)
        val dy = (y * StickerPlacement.SIZE).coerceIn(-roomY, roomY)
        val left = opening.centerX - w / 2f + dx
        val top = opening.centerY - h / 2f + dy
        return StickerPlacement.Box(left, top, left + w, top + h)
    }
}
