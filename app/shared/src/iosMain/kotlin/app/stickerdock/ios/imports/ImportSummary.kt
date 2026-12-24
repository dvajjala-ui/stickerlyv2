package app.stickerdock.ios.imports

import app.stickerdock.host.OutsideSticker
import app.stickerdock.imports.StickerFileTypes

/** Outcome of one import; [reasons] counts why files were skipped. Wording matches Android's ImportSummary. */
data class ImportSummary(
    val packs: Int,
    val added: Int,
    val duplicates: Int,
    val rejected: Int,
    val paused: Boolean = false,
    val reasons: Map<String, Int> = emptyMap(),
    /** The user pressed Stop on something that can't be resumed; doing it again brings in the rest. */
    val stopped: Boolean = false,
) {
    val scanned: Int get() = added + duplicates + rejected

    fun describe(): String = buildString {
        append(if (paused) "Paused: " else if (stopped) "Stopped: " else "Done: ")
        append("$added added")
        if (duplicates > 0) append(" · $duplicates already in library")
        if (rejected > 0) append(" · $rejected couldn't be brought in")
        if (packs > 0) append(" · $packs ${if (packs == 1) "pack" else "packs"}")
    }

    /** The most common skip reason, e.g. "12 skipped: PNG, JPEG … need converting". */
    val topReason: String?
        get() = reasons.entries.maxByOrNull { it.value }?.let { (reason, n) -> "$n skipped: $reason" }

    operator fun plus(other: ImportSummary) = ImportSummary(
        packs + other.packs, added + other.added, duplicates + other.duplicates, rejected + other.rejected,
        paused || other.paused,
        (reasons.keys + other.reasons.keys).associateWith { (reasons[it] ?: 0) + (other.reasons[it] ?: 0) },
        stopped || other.stopped,
    )

    companion object {
        val EMPTY = ImportSummary(0, 0, 0, 0)
    }
}

data class ImportTick(val scanned: Int, val added: Int, val duplicates: Int, val rejected: Int, val current: String?,
                      /** How many there are, when that is known. */ val total: Int? = null)

/** Collects skip reasons while importing. */
internal class Reasons {
    private val counts = linkedMapOf<String, Int>()
    var total = 0
        private set

    fun add(reason: String) {
        counts[reason] = (counts[reason] ?: 0) + 1
        total++
    }

    fun toMap(): Map<String, Int> = counts.toMap()
}

/** The kinds of sticker file an iPhone can convert. Not video: iOS gives apps no reader for WebM. */
internal val IPHONE_FORMATS = setOf(OutsideSticker.STILL, OutsideSticker.LOTTIE)

/** By name: a file worth opening as a sticker. */
internal fun readable(path: String) = StickerFileTypes.format(path) in IPHONE_FORMATS
