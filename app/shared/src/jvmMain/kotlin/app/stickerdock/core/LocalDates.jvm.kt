package app.stickerdock.core

internal actual fun utcOffsetMillis(epochMillis: Long): Long =
    java.util.TimeZone.getDefault().getOffset(epochMillis).toLong()
