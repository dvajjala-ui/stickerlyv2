package app.stickerdock.android.create

import app.stickerdock.create.PhotoFrame

/**
 * Ready-made looks for the creator, after Sticker.ly's template rails (live tour 2.10, "your subject in twenty looks,
 * so choosing is fun and nothing has to be typed"). The strip draws the user's own photo and caption in every look.
 * A look sets only the style of a [CreateRecipe]: the caption the user typed, the zoom and the position stay theirs.
 * A look's [sample] caption is used only while the user hasn't typed one, so an empty caption still gets a line.
 */
data class Look(
    val name: String,
    val backdrop: Int,
    val captionStyle: Int,
    val stamp: String = "",
    val outline: Boolean = true,
    val captionAtTop: Boolean = false,
    val sample: String = "",
    val frame: PhotoFrame = PhotoFrame.NONE,
) {
    fun applyTo(recipe: CreateRecipe): CreateRecipe = recipe.copy(
        outline = outline, backdrop = backdrop, captionStyle = captionStyle, stamp = stamp, captionAtTop = captionAtTop,
        caption = recipe.caption.ifBlank { sample }, frame = frame,
    )

    fun matches(recipe: CreateRecipe): Boolean = recipe.outline == outline && recipe.backdrop == backdrop &&
        recipe.captionStyle == captionStyle && recipe.stamp == stamp && recipe.captionAtTop == captionAtTop && recipe.frame == frame

    companion object {
        val ALL = listOf(
            Look("Classic", Backdrop.NONE, CaptionLayer.CLASSIC),
            Look("Meme", Backdrop.NONE, CaptionLayer.MEME_YELLOW, captionAtTop = true, sample = "Bas kar pagle", frame = PhotoFrame.ROUNDED),
            Look("Sunburst", Backdrop.SUNBURST, CaptionLayer.CLASSIC, sample = "Kya baat hai!", frame = PhotoFrame.ROUND),
            Look("On fire", Backdrop.SUNBURST, CaptionLayer.MEME_YELLOW, "🔥", sample = "Aag laga di", frame = PhotoFrame.ROUNDED),
            Look("Love", Backdrop.PINK_BURST, CaptionLayer.CLASSIC, "❤️", sample = "Pyaar ho gaya", frame = PhotoFrame.ROUND),
            Look("Shy", Backdrop.PINK_BURST, CaptionLayer.LABEL, "👉👈", sample = "Sharma gaye", frame = PhotoFrame.ROUNDED),
            Look("Heartbreak", Backdrop.NIGHT, CaptionLayer.CLASSIC, "💔", sample = "Dil toot gaya", frame = PhotoFrame.ROUND),
            Look("Dead", Backdrop.NONE, CaptionLayer.LABEL, "💀", sample = "Main toh gaya", frame = PhotoFrame.ROUND),
            Look("LOL", Backdrop.SKY, CaptionLayer.CLASSIC, "😂", sample = "Hasi nahi ruk rahi", frame = PhotoFrame.ROUND),
            Look("Headline", Backdrop.SKY, CaptionLayer.LABEL, outline = false, captionAtTop = true, sample = "Breaking news", frame = PhotoFrame.ROUNDED),
            Look("Plain", Backdrop.NONE, CaptionLayer.CLASSIC, outline = false, frame = PhotoFrame.ROUNDED),
        )
    }
}
