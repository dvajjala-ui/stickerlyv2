package app.stickerdock.core

/**
 * Where caught errors are reported. Lists and searches catch their failures to show "Couldn't load", which left
 * nothing to read when a load failed on a phone (8 Dec: Discover failed only in the minified QA build, and the
 * screen said "Check your connection" while the network was fine). The Android app points [sink] at its event log
 * (logcat tag StickerDock and the Diagnostics screen), the iPhone app at its own; tests may leave it unset.
 */
object AppLog {
    var sink: ((tag: String, message: String) -> Unit)? = null

    fun warn(tag: String, message: String, error: Throwable? = null) {
        val out = sink ?: return
        val detail = error?.let { e ->
            val causes = generateSequence(e) { it.cause?.takeIf { cause -> cause !== it } }.take(4)
            causes.joinToString(" <- ") { "${it::class.simpleName ?: "Throwable"}: ${it.message.orEmpty().take(300)}" }
        }
        runCatching { out(tag, if (detail == null) message else "$message: $detail") }
    }
}
