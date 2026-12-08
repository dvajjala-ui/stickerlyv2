package app.stickerdock.library

/**
 * Pack names as other sticker apps write them into stickers and providers. Sticker.ly adds its pack code in
 * brackets ("angry [ZBTPUA]", "hi [c_13768290]") and an empty "[]" on the user's own packs, so the same pack
 * shows up under several spellings; WhatsApp's own maker leaves invisible direction marks in front.
 */
object PackNames {
    private val code = Regex("""\s*\[[A-Za-z0-9_\-]*]\s*$""")
    private val invisible = Regex("[​-‏‪-‮⁠﻿]")

    fun clean(raw: String): String {
        var name = raw.replace(invisible, "").trim()
        // At most two codes ("likedPack_0 [c_likedSticker_0]" has one; some exports repeat it).
        repeat(2) { name = name.replace(code, "").trim() }
        if (name.matches(Regex("likedPack_\\d+"))) return "Liked stickers"
        return name.replace(Regex("\\s+"), " ")
    }

    /** Spellings that mean the same pack ("My stickers", "My Stickers []") share one key. */
    fun key(raw: String): String = clean(raw).lowercase()
}

/**
 * A sticker's label from its file name, or blank when the name says nothing: WhatsApp's "STK-…-WA…", a UUID or a
 * hash ([app.stickerdock.core.AutoTags.isMachineName], which also hides such labels already saved).
 */
object FileLabels {
    fun fromFileName(name: String): String {
        val base = name.substringBeforeLast('.').trim()
        if (base.isEmpty() || app.stickerdock.core.AutoTags.isMachineName(base)) return ""
        return base.replace('_', ' ').replace(Regex("""\s+"""), " ").take(60)
    }
}
