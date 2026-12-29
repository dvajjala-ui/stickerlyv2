package app.stickerdock.create

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.stickerdock.core.StickerRules
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The picture a photo sticker is made from. [seeThrough] pictures (cut-outs, clear PNGs) can have a white outline. */
class Subject(val image: ImageBitmap, val seeThrough: Boolean)

private val INK = Color(0xFF12130F)

/**
 * Bold caption, sized down until it fits 3 lines at the top or bottom of the canvas. With a [band] (a text sticker) it
 * fills that stretch instead, up to 5 lines, and is centred in it. Measured once, so drawing it on every frame of an
 * animation is cheap. [measurer] must have a density of 1: one unit of text is one canvas pixel.
 */
class CaptionLayer(
    measurer: TextMeasurer,
    caption: String,
    private val atTop: Boolean = false,
    scale: Float = 1f,
    private val look: Int = CaptionLook.CLASSIC,
    private val band: ClosedFloatingPointRange<Float>? = null,
) {
    private val text = caption.trim().take(80)
    private val layout: TextLayoutResult
    private val stroke: Float

    init {
        var size = (if (band != null) 112f else 64f) * scale.coerceIn(0.6f, 1.6f)
        val tallest = band?.let { it.endInclusive - it.start - PAD } ?: (StickerRules.PIXELS * 0.3f)
        var tried = measure(measurer, size)
        while (size > SMALLEST && (tried.size.height > tallest || tried.hasVisualOverflow || splitsWord(tried))) {
            size = max(SMALLEST, size - 4f)
            tried = measure(measurer, size)
        }
        layout = tried
        stroke = strokeFor(size)
    }

    fun draw(scope: DrawScope) = with(scope) {
        if (text.isEmpty()) return@with
        // The label's box reaches PAD / 2 past the text and the letters' outline half its width, so the text moves in by
        // that much to keep both inside the margin.
        val inset = if (look == CaptionLook.LABEL) PAD / 2f else stroke / 2f
        val height = layout.size.height.toFloat()
        val top = when {
            band != null -> band.start + (band.endInclusive - band.start - height) / 2f
            atTop -> MARGIN + inset
            else -> StickerRules.PIXELS - MARGIN - inset - height
        }
        val at = Offset((StickerRules.PIXELS - layout.size.width) / 2f, top)
        if (look == CaptionLook.LABEL) {
            val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
            val safe = StickerPlacement.SAFE
            val left = max(safe.left, safe.centerX - widest / 2f - PAD)
            drawRoundRect(Color(0xE6121212), Offset(left, top - PAD / 2f), Size(2 * (safe.centerX - left), height + PAD), CornerRadius(22f))
        } else {
            drawText(layout, INK, at, drawStyle = Stroke(stroke, join = StrokeJoin.Round))
        }
        drawText(layout, if (look == CaptionLook.MEME_YELLOW) Color(0xFFFFE14D) else Color.White, at, drawStyle = Fill)
    }

    /** The line leaves room for its own outline, so the outline never reaches into WhatsApp's 16 px margin. */
    private fun measure(measurer: TextMeasurer, size: Float): TextLayoutResult = measurer.measure(
        text,
        TextStyle(fontSize = size.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default, lineHeight = 1.08.em,
            textAlign = TextAlign.Center),
        overflow = TextOverflow.Ellipsis,
        maxLines = if (band != null) 5 else 3,
        constraints = Constraints.fixedWidth((StickerRules.PIXELS - 2 * MARGIN - strokeFor(size)).toInt()),
    )

    /** True when a word is too wide for its line and was broken in the middle. */
    private fun splitsWord(layout: TextLayoutResult): Boolean = (0 until layout.lineCount - 1).any { line ->
        val end = layout.getLineEnd(line)
        end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()
    }

    private companion object {
        const val MARGIN = 18f
        const val PAD = 14f
        const val SMALLEST = 26f
        fun strokeFor(size: Float) = max(6f, size / 7f)
    }
}

/**
 * Draws a sticker on a 512 × 512 canvas: the subject inside WhatsApp's 16 px margin, a white outline traced from its
 * shape, a coloured card, an emoji stamp and the caption. The preview and the saved sticker both come from here.
 */
object StickerPainter {
    /** Text in canvas pixels, whatever the screen's density or the phone's text size. */
    val DENSITY = Density(1f, 1f)

    /** The words of [recipe], measured. Make it once and draw it as often as needed. */
    class Words(measurer: TextMeasurer, recipe: CreateRecipe) {
        internal val stamp: TextLayoutResult?
        internal val caption: CaptionLayer?

        init {
            val hasStamp = recipe.stamp.isNotBlank()
            // Emoji are measured at one size and scaled when drawn, because the subject's size isn't known here.
            stamp = if (hasStamp) measurer.measure(recipe.stamp, TextStyle(fontSize = STAMP_SIZE.sp), maxLines = 1, softWrap = false) else null
            val safe = StickerPlacement.SAFE
            val top = safe.top + TEXT_PAD + if (hasStamp) TEXT_STAMP else 0f
            caption = when {
                recipe.caption.isBlank() -> null
                recipe.textOnly -> CaptionLayer(measurer, recipe.caption, scale = recipe.captionScale, look = recipe.captionStyle,
                    band = top..(safe.bottom - TEXT_PAD))
                else -> CaptionLayer(measurer, recipe.caption, recipe.captionAtTop, recipe.captionScale, recipe.captionStyle)
            }
        }
    }

    /** Draws onto any square area; everything is worked out for 512 and scaled to it. */
    fun draw(scope: DrawScope, subject: Subject?, recipe: CreateRecipe, words: Words) = with(scope) {
        scale(size.minDimension / StickerRules.PIXELS, pivot = Offset.Zero) {
            drawBackdrop(recipe.backdrop)
            if (recipe.textOnly) {
                val safe = StickerPlacement.SAFE
                words.stamp?.let { drawEmoji(it, safe.centerX, safe.top + TEXT_PAD + TEXT_STAMP / 2f, TEXT_STAMP * 0.8f) }
            } else if (subject != null) {
                val framed = recipe.frame != PhotoFrame.NONE
                val outlined = !framed && recipe.outline && subject.seeThrough
                val box = StickerPlacement.place(subject.image.width, subject.image.height, recipe, outlined)
                // A zoomed or dragged subject is cut off at the safe area, so WhatsApp's margin always survives.
                StickerPlacement.SAFE.let { safe ->
                    clipRect(safe.left, safe.top, safe.right, safe.bottom) {
                        if (framed) {
                            drawFramedPhoto(subject.image, recipe, words.stamp)
                        } else {
                            if (outlined) drawOutline(subject.image, box)
                            drawPicture(subject.image, box)
                            // The emoji sits on the chest, inside the subject's own dimensions.
                            words.stamp?.let { drawEmoji(it, box.centerX, box.top + box.height * 0.74f, (box.width * 0.3f).coerceIn(56f, 160f)) }
                        }
                    }
                }
            }
            words.caption?.draw(this)
        }
    }

    private fun DrawScope.drawFramedPhoto(image: ImageBitmap, recipe: CreateRecipe, stamp: TextLayoutResult?) {
        val opening = PhotoFramePlacement.opening(StickerPlacement.fitBox(recipe, false).centerY, StickerPlacement.captionSpace(recipe))
        val rect = Rect(opening.left, opening.top, opening.right, opening.bottom)
        val corners = CornerRadius(rect.width * recipe.frame.cornerRatio)
        val mask = Path().apply { addRoundRect(RoundRect(rect, corners)) }
        drawRoundRect(Color.White, rect.topLeft, rect.size, corners)
        clipPath(mask) { drawPicture(image, PhotoFramePlacement.photo(opening, image.width, image.height, recipe.zoom, recipe.offsetX, recipe.offsetY)) }
        drawRoundRect(Color.White, rect.topLeft, rect.size, corners, style = Stroke(width = 8f))
        stamp?.let { drawEmoji(it, opening.right - 24f, opening.bottom - 24f, 80f) }
    }

    /** A finished picture of [size] × [size] pixels, clear where nothing is drawn. */
    fun render(subject: Subject?, recipe: CreateRecipe, words: Words, size: Int = StickerRules.PIXELS): ImageBitmap =
        ImageBitmap(size, size).also { onto(it) { draw(this, subject, recipe, words) } }

    /** One frame of a moving sticker, or a whole picture fitted onto the canvas. Replaces what [target] held. */
    fun frame(target: ImageBitmap, picture: ImageBitmap, margin: Int, caption: CaptionLayer?) = onto(target) {
        drawRect(Color.Transparent, blendMode = BlendMode.Clear)
        drawPicture(picture, ClipMath.placement(picture.width, picture.height, margin))
        caption?.draw(this)
    }

    fun onto(target: ImageBitmap, block: DrawScope.() -> Unit) =
        CanvasDrawScope().draw(DENSITY, LayoutDirection.Ltr, Canvas(target), Size(target.width.toFloat(), target.height.toFloat()), block)

    private fun DrawScope.drawPicture(image: ImageBitmap, box: StickerPlacement.Box, dx: Float = 0f, dy: Float = 0f, tint: ColorFilter? = null) =
        withTransform({
            translate(box.left + dx, box.top + dy)
            scale(box.width / image.width, box.height / image.height, Offset.Zero)
        }) {
            val whole = IntSize(image.width, image.height)
            drawImage(image, IntOffset.Zero, whole, IntOffset.Zero, whole, colorFilter = tint, filterQuality = FilterQuality.Medium)
        }

    /** White copies of the subject's shape in two rings, so thin parts (hair, fingers) leave no gap inside the outline. */
    private fun DrawScope.drawOutline(image: ImageBitmap, box: StickerPlacement.Box) {
        val white = ColorFilter.tint(Color.White, BlendMode.SrcIn)
        for ((radius, steps) in listOf(StickerPlacement.OUTLINE_WIDTH to 16, StickerPlacement.OUTLINE_WIDTH / 2 to 8)) {
            for (i in 0 until steps) {
                val angle = 2 * PI * i / steps
                drawPicture(image, box, (radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat(), white)
            }
        }
    }

    private fun DrawScope.drawEmoji(emoji: TextLayoutResult, x: Float, centreY: Float, size: Float) = withTransform({
        translate(x, centreY)
        scale(size / STAMP_SIZE, size / STAMP_SIZE, Offset.Zero)
    }) { drawText(emoji, topLeft = Offset(-emoji.size.width / 2f, -emoji.size.height / 2f)) }

    /** A rounded card filling the safe area: rays from the centre (sunburst) or a soft gradient. */
    private fun DrawScope.drawBackdrop(backdrop: Int) {
        if (backdrop == Backdrop.NONE) return
        val safe = StickerPlacement.SAFE
        val card = Rect(safe.left, safe.top, safe.right, safe.bottom)
        val shape = Path().apply { addRoundRect(RoundRect(card, CornerRadius(56f))) }
        when (backdrop) {
            Backdrop.SUNBURST, Backdrop.PINK_BURST -> clipPath(shape) {
                val sun = backdrop == Backdrop.SUNBURST
                drawRect(if (sun) Color(0xFFFFB300) else Color(0xFFFF5FA2), card.topLeft, card.size)
                val step = 2 * PI / RAYS
                for (i in 0 until RAYS step 2) {
                    drawPath(Path().apply {
                        moveTo(card.center.x, card.center.y)
                        for (a in listOf(i * step, (i + 1) * step)) {
                            lineTo(card.center.x + card.width * cos(a).toFloat(), card.center.y + card.width * sin(a).toFloat())
                        }
                        close()
                    }, if (sun) Color(0xFFFFE066) else Color(0xFFFFA8CF))
                }
                // A soft glow in the middle so the subject stands out from the rays.
                drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.59f), Color.White.copy(alpha = 0f)), card.center,
                    card.width * 0.45f), card.topLeft, card.size)
            }
            Backdrop.SKY -> drawPath(shape, Brush.verticalGradient(listOf(Color(0xFF4FC3F7), Color(0xFFE1F5FE)), card.top, card.bottom))
            Backdrop.NIGHT -> drawPath(shape, Brush.linearGradient(listOf(Color(0xFF2B1055), Color(0xFF7597DE)), card.topLeft, card.bottomRight))
        }
    }

    private const val TEXT_PAD = 12f
    private const val TEXT_STAMP = 150f
    private const val STAMP_SIZE = 120f
    private const val RAYS = 24
}
