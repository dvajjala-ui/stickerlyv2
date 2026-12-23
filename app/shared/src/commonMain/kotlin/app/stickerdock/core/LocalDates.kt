package app.stickerdock.core

/** How far this phone's clock is ahead of UTC at [epochMillis], in milliseconds. */
internal expect fun utcOffsetMillis(epochMillis: Long): Long

/** Calendar days in the phone's own time zone, for lists by day and month. The app has no calendar library. */
object LocalDates {
    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September",
        "October", "November", "December")

    data class Day(val year: Int, val month: Int, val day: Int) {
        /** "23 Dec 2026" */
        val label: String get() = "$day ${MONTHS[month - 1].take(3)} $year"
        /** "December 2026" */
        val monthLabel: String get() = "${MONTHS[month - 1]} $year"
    }

    fun day(epochMillis: Long, offsetMillis: Long = utcOffsetMillis(epochMillis)): Day {
        // Days to a Gregorian date (Howard Hinnant's algorithm), the reverse of the one in Formats.
        val z = (epochMillis + offsetMillis).floorDiv(86_400_000L) + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val year = (yoe + era * 400).toInt() + if (month <= 2) 1 else 0
        return Day(year, month, (doy - (153 * mp + 2) / 5 + 1).toInt())
    }
}
