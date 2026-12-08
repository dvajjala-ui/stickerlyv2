package app.stickerdock.android.create

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import app.stickerdock.core.StickerRules

/** What the user chose in the creator; rendering is deterministic so preview == saved sticker. */
data class CreateRecipe(
    val caption: String = "",
    val captionAtTop: Boolean = false,
    val captionScale: Float = 1f,
    val outline: Boolean = true,
    val zoom: Float = 1f,
    val offsetX: Float = 0f, // fraction of canvas, -0.5..0.5
    val offsetY: Float = 0f,
)

/**
 * Draws a 512² sticker: the (optionally cut-out) subject fitted on a transparent canvas with a 16 px margin, a white sticker
 * outline traced from its alpha, and a bold white caption with a dark outline — the classic WhatsApp look.
 */
object StickerComposer {
    private const val SIZE = StickerRules.PIXELS

    fun render(subject: Bitmap, recipe: CreateRecipe): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Placement (the 16 px margin, room for the outline and the caption) is StickerPlacement's, where it is tested.
        val outlined = recipe.outline && subject.hasAlpha()
        val dst = StickerPlacement.place(subject.width, subject.height, recipe, outlined).let { RectF(it.left, it.top, it.right, it.bottom) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        // A zoomed or dragged subject is cut off at the safe area, so the margin WhatsApp asks for always survives.
        StickerPlacement.SAFE.let { canvas.clipRect(it.left, it.top, it.right, it.bottom) }
        if (outlined) drawOutline(canvas, subject, dst)
        canvas.drawBitmap(subject, null, dst, paint)
        canvas.restore()
        if (recipe.caption.isNotBlank()) CaptionLayer(recipe.caption, recipe.captionAtTop, recipe.captionScale).draw(canvas)
        return out
    }

    /** White border: the subject's alpha, blurred and tinted, drawn slightly larger underneath. */
    private fun drawOutline(canvas: Canvas, subject: Bitmap, dst: RectF) {
        val alpha = subject.extractAlpha()
        try {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
                maskFilter = BlurMaskFilter(StickerPlacement.OUTLINE_BLUR, BlurMaskFilter.Blur.SOLID)
            }
            val grow = StickerPlacement.OUTLINE_GROW
            for (dx in floatArrayOf(-grow, 0f, grow)) for (dy in floatArrayOf(-grow, 0f, grow)) {
                canvas.drawBitmap(alpha, null, RectF(dst.left + dx, dst.top + dy, dst.right + dx, dst.bottom + dy), stroke)
            }
        } finally {
            alpha.recycle()
        }
    }

}
