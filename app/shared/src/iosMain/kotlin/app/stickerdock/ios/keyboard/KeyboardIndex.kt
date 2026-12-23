package app.stickerdock.ios.keyboard

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.library.Library
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the iPhone keyboard extension can see. It can't open the library, so the app writes this small index and
 * copies of the sticker files into the App Group container. `app/iosApp/Keyboard/KeyboardIndex.swift` reads the same
 * JSON: change both together.
 */
@Serializable
internal data class KeyboardIndex(
    val version: Int = VERSION,
    /** In "For you" order: recent, favourites, pack stickers, then the newest. */
    val stickers: List<KeyboardEntry> = emptyList(),
    val recents: List<String> = emptyList(),
    val packs: List<KeyboardPack> = emptyList(),
) {
    /** The same index with only the stickers in [ids]; packs left empty by that go too. */
    fun only(ids: Set<String>): KeyboardIndex = copy(
        stickers = stickers.filter { it.id in ids },
        recents = recents.filter { it in ids },
        packs = packs.mapNotNull { pack ->
            val left = pack.stickers.filter { it in ids }
            if (left.isEmpty()) null else pack.copy(stickers = left, cover = pack.cover.takeIf { it in ids } ?: left.first())
        },
    )

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val VERSION = 1
        private val json = Json { encodeDefaults = true }
    }
}

@Serializable
internal data class KeyboardEntry(
    val id: String,
    /** What a screen reader says. */
    val label: String,
    /** Lowercase search text: name, tags, words read on the sticker, emojis and pack names. */
    val words: String,
    val animated: Boolean,
    val favorite: Boolean,
)

@Serializable
internal data class KeyboardPack(val id: String, val name: String, val cover: String, val stickers: List<String>)

internal object KeyboardIndexBuilder {
    const val MAX_STICKERS = 800
    const val MAX_BYTES = 80L * 1024 * 1024
    const val MAX_PACKS = 60
    private const val RECENTS = 60
    private const val FAVORITES = 300
    private const val WORDS = 300

    /**
     * Picks the stickers the keyboard may show, most useful first until a limit is reached. A vault sticker is never
     * picked; an 18+ one only with [adult] on (the same setting the Android keyboard follows).
     */
    fun build(library: Library, adult: Boolean, maxStickers: Int = MAX_STICKERS, maxBytes: Long = MAX_BYTES): KeyboardIndex =
        // One transaction, so a sticker moved to the vault meanwhile can't come in through an older query.
        library.transaction {
            fun List<StickerItem>.allowed() = filter { !it.vault && (adult || it.rating == Rating.GENERAL) && safeId(it.id) }

            val recents = library.recent(RECENTS, adult).allowed()
            val favorites = library.stickers(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = FAVORITES)).allowed()
            val packs = library.packs(includeAdult = adult).filter { !it.vault && it.count > 0 }.take(MAX_PACKS)
                .map { it to library.packStickers(it.id).allowed() }
            val newest = library.stickers(StickerFilter(includeAdult = adult, limit = maxStickers)).allowed()

            val chosen = LinkedHashMap<String, StickerItem>()
            var bytes = 0L
            for (sticker in recents + favorites + packs.flatMap { it.second } + newest) {
                if (chosen.size >= maxStickers) break
                if (sticker.id in chosen || bytes + sticker.bytes > maxBytes) continue
                chosen[sticker.id] = sticker
                bytes += sticker.bytes
            }

            val packNames = HashMap<String, MutableList<String>>()
            packs.forEach { (pack, items) -> items.forEach { packNames.getOrPut(it.id) { mutableListOf() } += pack.name } }

            KeyboardIndex(
                stickers = chosen.values.map { it.toEntry(packNames[it.id].orEmpty()) },
                recents = recents.map { it.id },
                packs = packs.map { (pack, items) ->
                    KeyboardPack(pack.id, pack.name, cover = pack.trayStickerId.orEmpty(), stickers = items.map { it.id })
                },
            ).only(chosen.keys)
        }

    private fun StickerItem.toEntry(packs: List<String>) = KeyboardEntry(
        id = id,
        label = spokenName(packs.firstOrNull()),
        words = (listOf(title, label, tags, autoCaption, autoTags, emojis) + packs).filter { it.isNotBlank() }
            .joinToString(" ").lowercase().split(Regex("\\s+")).distinct().joinToString(" ").take(WORDS),
        animated = kind == StickerKind.ANIMATED,
        favorite = favorite,
    )

    /** Ids become file names in a folder two programs share. */
    private fun safeId(id: String) = id.isNotEmpty() && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
}
