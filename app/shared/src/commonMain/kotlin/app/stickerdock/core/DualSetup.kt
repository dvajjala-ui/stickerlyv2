package app.stickerdock.core

/**
 * The one-time Dual Messenger setup (TODO 14): the same three `pm` lines whether a computer runs them over a cable or
 * StickerDock runs them itself through the phone's own Wireless debugging.
 *
 * Lines are built only from a checked package name and a numeric user id, never from anything a person types, so the
 * setup can't be steered into running anything else in the phone's shell. The pairing code goes to the pairing
 * handshake only, never into a command.
 */
object DualSetup {
    const val CROSS_USER = "android.permission.INTERACT_ACROSS_USERS"

    /** Android's package-name shape: two or more dot-separated parts, each a letter then letters, digits or `_`. */
    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** In order: put StickerDock into the clone's Android user, then let both copies reach across users. */
    fun commands(appId: String, cloneUser: Int): List<String> {
        require(PACKAGE.matches(appId)) { "Not a package name: $appId" }
        require(cloneUser > 0) { "Not a clone user: $cloneUser" }
        return listOf(
            "pm install-existing --user $cloneUser $appId",
            "pm grant $appId $CROSS_USER",
            "pm grant --user $cloneUser $appId $CROSS_USER",
        )
    }

    /** The same lines as a person types them on a computer with the phone on a cable. */
    fun computerLines(appId: String, cloneUser: Int): String =
        commands(appId, cloneUser).joinToString("\n") { "adb shell $it" }

    /** ADB's plain shell channel carries no exit status, so each line prints its own after this marker. */
    const val EXIT_MARKER = "__stickerdock_exit="

    fun withExitStatus(command: String): String = "$command; echo $EXIT_MARKER\$?"

    /** What one line printed, and its exit status when the marker came back. */
    data class LineResult(val exitCode: Int?, val output: String) {
        /** The exit status decides; without one, pm's own failure words do (a successful grant prints nothing). */
        val ok: Boolean get() = exitCode?.let { it == 0 } ?: FAILURE_WORDS.none { it in output }

        /** One readable line for a failure: pm's exception message without its stack trace. */
        val reason: String?
            get() {
                if (ok) return null
                val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
                lines.firstNotNullOfOrNull { THROWABLE.matchEntire(it)?.groupValues?.get(1) }?.let { return it }
                return lines.firstOrNull { !it.startsWith("at ") && !it.startsWith("Exception occurred") }
                    ?: lines.firstOrNull()
            }
    }

    private val FAILURE_WORDS = listOf("Exception", "Error", "Failure", "Unknown")

    /** `java.lang.IllegalArgumentException: Unknown permission …` → `Unknown permission …`. */
    private val THROWABLE = Regex("""[A-Za-z_][\w.$]*(?:Exception|Error): (.+)""")

    /** Splits what the shell sent back into the line's own output and the exit status the marker carried. */
    fun parse(raw: String): LineResult {
        val at = raw.lastIndexOf(EXIT_MARKER)
        if (at < 0) return LineResult(null, raw.trim())
        val code = raw.substring(at + EXIT_MARKER.length).trim().takeWhile { it.isDigit() }.toIntOrNull()
        return LineResult(code, raw.substring(0, at).trim())
    }

    /** The 6 digits Wireless debugging shows. Spaces or dashes typed between them are fine; anything else is not. */
    fun pairingCode(input: String): String? {
        if (!input.all { it.isDigit() || it == ' ' || it == '-' }) return null
        return input.filter { it.isDigit() }.takeIf { it.length == 6 }
    }
}
