package app.stickerdock.android.create

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.text.TextPaint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import app.stickerdock.core.StickerRules
import app.stickerdock.create.PhotoFrame
import app.stickerdock.create.PhotoFramePlacement

/** What the user chose in the creator; rendering is deterministic so preview == saved sticker. */
data class CreateRecipe(
    val caption: String = "",
    val captionAtTop: Boolean = false,
    val captionScale: Float = 1f,
    val outline: Boolean = true,
    val zoom: Float = 1f,
    val offsetX: Float = 0f, // fraction of canvas, -0.5..0.5
    val offsetY: Float = 0f,
    /** [CaptionLayer.CLASSIC], [CaptionLayer.MEME_YELLOW] or [CaptionLayer.LABEL]. */
    val captionStyle: Int = CaptionLayer.CLASSIC,
    /** [Backdrop] index: none, or a coloured card behind the subject (Sticker.ly's "Highlight" templates). */
    val backdrop: Int = Backdrop.NONE,
    /** An emoji stamped on the subject's chest ("Emotion" templates); empty for none. */
    val stamp: String = "",
    /** A text sticker: no photo, the caption large in the middle (and the stamp above it). */
    val textOnly: Boolean = false,
    val frame: PhotoFrame = PhotoFrame.NONE,
)

/** Coloured cards drawn behind the subject, inside WhatsApp's 16 px margin. */
object Backdrop {
    const val NONE = 0
    const val SUNBURST = 1
    const val PINK_BURST = 2
    const val SKY = 3
    const val NIGHT = 4
    val labels = listOf("None", "Sunburst", "Pink burst", "Sky", "Night")
}

/**
 * Draws a 512² sticker: the (optionally cut-out) subject fitted on a transparent canvas with a 16 px margin, a white sticker
 * outline traced from its alpha, and a bold white caption with a dark outline — the classic WhatsApp look.
 */
object StickerComposer {
    private const val SIZE = StickerRules.PIXELS

    /** A small copy of [render], for the creator's strip of looks. */
    fun thumbnail(subject: Bitmap, recipe: CreateRecipe, size: Int = 192): Bitmap {
        val full = render(subject, recipe)
        return Bitmap.createScaledBitmap(full, size, size, true).also { if (it !== full) full.recycle() }
    }

    fun render(subject: Bitmap, recipe: CreateRecipe): Bitmap {
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (recipe.textOnly) return out.also { drawText(canvas, recipe) }
        // Placement (the 16 px margin, room for the outline and the caption) is StickerPlacement's, where it is tested.
        val outlined = recipe.outline && subject.hasAlpha()
        val dst = StickerPlacement.place(subject.width, subject.height, recipe, outlined).let { RectF(it.left, it.top, it.right, it.bottom) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        drawBackdrop(canvas, recipe.backdrop)
        canvas.save()
        // A zoomed or dragged subject is cut off at the safe area, so the margin WhatsApp asks for always survives.
        StickerPlacement.SAFE.let { canvas.clipRect(it.left, it.top, it.right, it.bottom) }
        if (recipe.frame == PhotoFrame.NONE) {
            if (outlined) drawOutline(canvas, subject, dst)
            canvas.drawBitmap(subject, null, dst, paint)
            if (recipe.stamp.isNotBlank()) drawStamp(canvas, recipe.stamp, dst)
        } else {
            drawFramedPhoto(canvas, subject, recipe, paint)
        }
        canvas.restore()
        if (recipe.caption.isNotBlank()) CaptionLayer(recipe.caption, recipe.captionAtTop, recipe.captionScale, recipe.captionStyle).draw(canvas)
        return out
    }

    private fun drawFramedPhoto(canvas: Canvas, subject: Bitmap, recipe: CreateRecipe, paint: Paint) {
        val opening = PhotoFramePlacement.opening(StickerPlacement.fitBox(recipe, false).centerY, StickerPlacement.captionSpace(recipe))
        val rect = RectF(opening.left, opening.top, opening.right, opening.bottom)
        val radius = rect.width() * recipe.frame.cornerRatio
        val photo = PhotoFramePlacement.photo(opening, subject.width, subject.height, recipe.zoom, recipe.offsetX, recipe.offsetY)
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawPath(path, border)
        canvas.save()
        canvas.clipPath(path)
        canvas.drawBitmap(subject, null, RectF(photo.left, photo.top, photo.right, photo.bottom), paint)
        canvas.restore()
        border.style = Paint.Style.STROKE
        border.strokeWidth = 8f
        canvas.drawPath(path, border)
        if (recipe.stamp.isNotBlank()) drawEmoji(canvas, recipe.stamp, rect.right - 24f, rect.bottom - 24f, 80f)
    }

    /** A rounded card filling the safe area: rays from the centre (sunburst) or a soft gradient. */
    private fun drawBackdrop(canvas: Canvas, backdrop: Int) {
        if (backdrop == Backdrop.NONE) return
        val safe = StickerPlacement.SAFE
        val card = RectF(safe.left, safe.top, safe.right, safe.bottom)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(card, CARD_RADIUS, CARD_RADIUS, Path.Direction.CW) })
        val cx = card.centerX(); val cy = card.centerY()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (backdrop) {
            Backdrop.SUNBURST, Backdrop.PINK_BURST -> {
                val sun = backdrop == Backdrop.SUNBURST
                canvas.drawColor(Color.parseColor(if (sun) "#FFB300" else "#FF5FA2"))
                paint.color = Color.parseColor(if (sun) "#FFE066" else "#FFA8CF")
                val reach = card.width()
                val step = 360.0 / RAYS
                for (i in 0 until RAYS step 2) {
                    val a0 = Math.toRadians(i * step); val a1 = Math.toRadians((i + 1) * step)
                    canvas.drawPath(Path().apply {
                        moveTo(cx, cy)
                        lineTo(cx + reach * Math.cos(a0).toFloat(), cy + reach * Math.sin(a0).toFloat())
                        lineTo(cx + reach * Math.cos(a1).toFloat(), cy + reach * Math.sin(a1).toFloat())
                        close()
                    }, paint)
                }
                // A soft glow in the middle so the subject stands out from the rays.
                paint.shader = RadialGradient(cx, cy, card.width() * 0.45f, Color.argb(150, 255, 255, 255),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawRect(card, paint)
            }
            Backdrop.SKY -> {
                paint.shader = LinearGradient(0f, card.top, 0f, card.bottom, Color.parseColor("#4FC3F7"),
                    Color.parseColor("#E1F5FE"), Shader.TileMode.CLAMP)
                canvas.drawRect(card, paint)
            }
            Backdrop.NIGHT -> {
                paint.shader = LinearGradient(card.left, card.top, card.right, card.bottom, Color.parseColor("#2B1055"),
                    Color.parseColor("#7597DE"), Shader.TileMode.CLAMP)
                canvas.drawRect(card, paint)
            }
        }
        canvas.restore()
    }

    /** The emoji sits on the chest: centred, about three quarters of the way down the subject. */
    private fun drawStamp(canvas: Canvas, emoji: String, dst: RectF) =
        drawEmoji(canvas, emoji, dst.centerX(), dst.top + dst.height() * 0.74f, (dst.width() * 0.3f).coerceIn(56f, 160f))

    private fun drawEmoji(canvas: Canvas, emoji: String, x: Float, centreY: Float, size: Float) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; textAlign = Paint.Align.CENTER }
        canvas.drawText(emoji, x, centreY - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    /**
     * A text sticker: the backdrop, the stamp large at the top when there is one, and the caption sized to fill the
     * rest of the safe area, centred. Nothing is drawn outside WhatsApp's 16 px margin.
     */
    private fun drawText(canvas: Canvas, recipe: CreateRecipe) {
        drawBackdrop(canvas, recipe.backdrop)
        val safe = StickerPlacement.SAFE
        var top = safe.top + TEXT_PAD
        if (recipe.stamp.isNotBlank()) {
            drawEmoji(canvas, recipe.stamp, safe.centerX, top + TEXT_STAMP / 2f, TEXT_STAMP * 0.8f)
            top += TEXT_STAMP
        }
        if (recipe.caption.isNotBlank()) {
            CaptionLayer(recipe.caption, scale = recipe.captionScale, look = recipe.captionStyle, band = top..(safe.bottom - TEXT_PAD))
                .draw(canvas)
        }
    }

    private const val TEXT_PAD = 12f
    private const val TEXT_STAMP = 150f

    private const val CARD_RADIUS = 56f
    private const val RAYS = 24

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
