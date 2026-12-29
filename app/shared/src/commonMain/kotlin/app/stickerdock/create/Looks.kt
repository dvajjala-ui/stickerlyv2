package app.stickerdock.create

/** What the user chose in the creator. Drawing it is deterministic, so the preview and the saved sticker match. */
data class CreateRecipe(
    val caption: String = "",
    val captionAtTop: Boolean = false,
    val captionScale: Float = 1f,
    val outline: Boolean = true,
    val zoom: Float = 1f,
    val offsetX: Float = 0f, // fraction of canvas, -0.5..0.5
    val offsetY: Float = 0f,
    /** [CaptionLook.CLASSIC], [CaptionLook.MEME_YELLOW] or [CaptionLook.LABEL]. */
    val captionStyle: Int = CaptionLook.CLASSIC,
    /** [Backdrop] index: none, or a coloured card behind the subject. */
    val backdrop: Int = Backdrop.NONE,
    /** An emoji stamped on the subject's chest; empty for none. */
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

/** How a caption looks; the numbers and names are Android's. */
object CaptionLook {
    /** White with a dark outline, the classic WhatsApp look. */
    const val CLASSIC = 0
    /** Yellow with a dark outline, like old-school memes. */
    const val MEME_YELLOW = 1
    /** White on a dark rounded box. */
    const val LABEL = 2
    val labels = listOf("Classic", "Meme yellow", "Label")
}

/** Emoji stamps for the chest; the empty one means no stamp. */
val STAMPS = listOf("", "💔", "🔥", "😂", "💀", "👉👈", "🙏", "❤️", "😭", "🤡")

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
            Look("Classic", Backdrop.NONE, CaptionLook.CLASSIC),
            Look("Meme", Backdrop.NONE, CaptionLook.MEME_YELLOW, captionAtTop = true, sample = "Bas kar pagle", frame = PhotoFrame.ROUNDED),
            Look("Sunburst", Backdrop.SUNBURST, CaptionLook.CLASSIC, sample = "Kya baat hai!", frame = PhotoFrame.ROUND),
            Look("On fire", Backdrop.SUNBURST, CaptionLook.MEME_YELLOW, "🔥", sample = "Aag laga di", frame = PhotoFrame.ROUNDED),
            Look("Love", Backdrop.PINK_BURST, CaptionLook.CLASSIC, "❤️", sample = "Pyaar ho gaya", frame = PhotoFrame.ROUND),
            Look("Shy", Backdrop.PINK_BURST, CaptionLook.LABEL, "👉👈", sample = "Sharma gaye", frame = PhotoFrame.ROUNDED),
            Look("Heartbreak", Backdrop.NIGHT, CaptionLook.CLASSIC, "💔", sample = "Dil toot gaya", frame = PhotoFrame.ROUND),
            Look("Dead", Backdrop.NONE, CaptionLook.LABEL, "💀", sample = "Main toh gaya", frame = PhotoFrame.ROUND),
            Look("LOL", Backdrop.SKY, CaptionLook.CLASSIC, "😂", sample = "Hasi nahi ruk rahi", frame = PhotoFrame.ROUND),
            Look("Headline", Backdrop.SKY, CaptionLook.LABEL, outline = false, captionAtTop = true, sample = "Breaking news", frame = PhotoFrame.ROUNDED),
            Look("Plain", Backdrop.NONE, CaptionLook.CLASSIC, outline = false, frame = PhotoFrame.ROUNDED),
        )
    }
}
