package app.stickerdock.core

/** Short numbers and ages for dense lists (pack rows): "39.2K saves", "6mo". Pure, so they are unit-tested. */
object Formats {
    /** 792, 1.1K, 39.2K, 370K, 1.2M — one decimal under 100 of a unit, never a trailing ".0". */
    fun compactCount(n: Long): String {
        if (n < 0) return "0"
        if (n < 1_000) return n.toString()
        val (value, unit) = when {
            n < 1_000_000 -> n / 1_000.0 to "K"
            n < 1_000_000_000 -> n / 1_000_000.0 to "M"
            else -> n / 1_000_000_000.0 to "B"
        }
        if (value >= 100) return "${value.toLong()}$unit"   // 370K, 999K: no decimal at three digits
        val tenths = (value * 10).toLong()            // truncate: 1,149 reads 1.1K, never rounds up into the next unit
        val whole = tenths / 10
        val fraction = tenths % 10
        return if (fraction == 0L) "$whole$unit" else "$whole.$fraction$unit"
    }

    fun compactCount(n: Int): String = compactCount(n.toLong())

    /**
     * How long ago, compact: "now" under an hour, then 16h, 7d, 2w, 6mo, 1y. Null when [iso] isn't a timestamp
     * (callers then show nothing rather than a wrong age).
     */
    fun ago(iso: String?, nowMillis: Long): String? {
        val then = epochMillis(iso) ?: return null
        val minutes = (nowMillis - then) / 60_000
        if (minutes < 60) return "now"
        val hours = minutes / 60
        if (hours < 24) return "${hours}h"
        val days = hours / 24
        if (days < 7) return "${days}d"
        if (days < 30) return "${days / 7}w"
        if (days < 365) return "${maxOf(1, days / 30)}mo"
        return "${days / 365}y"
    }

    /**
     * Parses the timestamps PostgREST returns ("2026-12-03T10:15:00.123456+00:00", "…Z", or a bare date) to epoch
     * milliseconds. Offsets are applied; fractions of a second are ignored.
     */
    fun epochMillis(iso: String?): Long? {
        val s = iso?.trim().orEmpty()
        val date = DATE.matchAt(s, 0) ?: return null
        val (y, mo, d) = date.destructured
        var millis = daysFromCivil(y.toInt(), mo.toInt(), d.toInt()) * 86_400_000L
        val rest = s.substring(date.value.length)
        if (rest.isEmpty()) return millis
        val time = TIME.matchEntire(rest) ?: return null
        val (h, mi, sec, zone) = time.destructured
        millis += (h.toLong() * 3600 + mi.toLong() * 60 + (sec.ifEmpty { "0" }).toLong()) * 1000
        if (zone.isNotEmpty() && zone != "Z" && zone != "z") {
            val sign = if (zone[0] == '-') -1 else 1
            val digits = zone.drop(1).replace(":", "")
            val offsetMinutes = (digits.take(2).toIntOrNull() ?: 0) * 60 + (digits.drop(2).take(2).toIntOrNull() ?: 0)
            millis -= sign * offsetMinutes * 60_000L
        }
        return millis
    }

    private val DATE = Regex("""(\d{4})-(\d{2})-(\d{2})""")
    private val TIME = Regex("""[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?(Z|z|[+-]\d{2}(?::?\d{2})?)?""")

    /** Days since 1970-01-01 for a proleptic Gregorian date (Howard Hinnant's algorithm). */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val y = (if (month <= 2) year - 1 else year).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
