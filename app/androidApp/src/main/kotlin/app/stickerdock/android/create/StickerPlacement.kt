package app.stickerdock.android.create

import app.stickerdock.core.StickerRules
import kotlin.math.ceil
import kotlin.math.min

/**
 * Where the subject sits on the 512² sticker canvas. WhatsApp asks for a 16 px transparent margin all round; the
 * white outline is drawn *outside* the subject, so the subject's box has to leave room for it. Before this was
 * worked out here the box used a flat 18 px margin and the outline spilled 14 px past it: a photo sticker made on
 * the S24 had 4 px clear at the top and 18 px at the bottom (8 Dec check, defect 18). No Android types, so the
 * placement is unit-tested in [StickerPlacementTest]; [StickerComposer] only draws what this returns.
 */
object StickerPlacement {
    const val SIZE = StickerRules.PIXELS

    /** The transparent border WhatsApp's sticker guidelines ask for on every side. */
    const val SAFE_MARGIN = 16f

    /** The outline is the subject's alpha stamped this far out in eight directions… */
    const val OUTLINE_GROW = 7f

    /** …then softened with a blur of this radius. */
    const val OUTLINE_BLUR = 3f

    /**
     * How far the outline reaches past the subject: the stamp offset plus the blur's soft edge. Android turns a
     * blur radius into sigma = 0.57735 × radius + 0.5 and the soft edge fades out over about 3 sigma.
     */
    val OUTLINE_REACH: Float = OUTLINE_GROW + ceil(3f * (0.57735f * OUTLINE_BLUR + 0.5f))

    /** A rectangle on the canvas, in pixels. */
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f
        fun grow(by: Float) = Box(left - by, top - by, right + by, bottom + by)
    }

    /** Everything drawn for the subject is clipped to this, so zooming or dragging can never eat the margin. */
    val SAFE = Box(SAFE_MARGIN, SAFE_MARGIN, SIZE - SAFE_MARGIN, SIZE - SAFE_MARGIN)

    /** Height kept free for the caption at the top or bottom; none without a caption. */
    fun captionSpace(recipe: CreateRecipe): Float =
        if (recipe.caption.isBlank()) 0f else SIZE * 0.24f * recipe.captionScale.coerceIn(0.6f, 1.6f)

    /**
     * The area the subject is fitted into before the user's zoom and drag: the safe area, less the caption's band,
     * less the outline's reach on every side when an outline will be drawn ([outlined]).
     */
    fun fitBox(recipe: CreateRecipe, outlined: Boolean): Box {
        val inset = SAFE_MARGIN + if (outlined) OUTLINE_REACH else 0f
        val space = captionSpace(recipe)
        return Box(inset, inset + if (recipe.captionAtTop) space else 0f,
            SIZE - inset, SIZE - inset - if (recipe.captionAtTop) 0f else space)
    }

    /**
     * Where a [subjectWidth] × [subjectHeight] subject is drawn: fitted inside [fitBox] keeping its shape and
     * centred there, then scaled by the user's zoom and moved by their drag. With the default recipe the subject —
     * outline included — is centred on the canvas with at least 16 px clear on every side.
     */
    fun place(subjectWidth: Int, subjectHeight: Int, recipe: CreateRecipe, outlined: Boolean): Box {
        val box = fitBox(recipe, outlined)
        val fit = min(box.width / subjectWidth, box.height / subjectHeight) * recipe.zoom.coerceIn(0.5f, 3f)
        val w = subjectWidth * fit; val h = subjectHeight * fit
        val cx = box.centerX + recipe.offsetX * SIZE; val cy = box.centerY + recipe.offsetY * SIZE
        return Box(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }
}
