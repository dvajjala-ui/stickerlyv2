package app.stickerdock

import app.stickerdock.core.DualSetup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DualSetupTest {
    @Test
    fun theThreeLinesAreBuiltFromThePackageAndTheCloneUser() {
        assertEquals(
            listOf(
                "pm install-existing --user 95 app.stickerdock.qa",
                "pm grant app.stickerdock.qa android.permission.INTERACT_ACROSS_USERS",
                "pm grant --user 95 app.stickerdock.qa android.permission.INTERACT_ACROSS_USERS",
            ),
            DualSetup.commands("app.stickerdock.qa", 95),
        )
        assertEquals(
            "adb shell pm install-existing --user 95 app.stickerdock\n" +
                "adb shell pm grant app.stickerdock android.permission.INTERACT_ACROSS_USERS\n" +
                "adb shell pm grant --user 95 app.stickerdock android.permission.INTERACT_ACROSS_USERS",
            DualSetup.computerLines("app.stickerdock", 95),
        )
    }

    @Test
    fun nothingButAPackageNameAndAUserIdCanReachTheShell() {
        listOf("app.stickerdock; reboot", "app.stickerdock && rm -rf /", "app", "app..x", "app.\$(id)", "1app.x", "app.x\nreboot")
            .forEach { bad -> assertFailsWith<IllegalArgumentException>(bad) { DualSetup.commands(bad, 95) } }
        assertFailsWith<IllegalArgumentException> { DualSetup.commands("app.stickerdock", 0) }
        assertFailsWith<IllegalArgumentException> { DualSetup.commands("app.stickerdock", -1) }
    }

    @Test
    fun eachLineReportsItsOwnExitStatus() {
        assertEquals("pm grant a.b X; echo __stickerdock_exit=\$?", DualSetup.withExitStatus("pm grant a.b X"))
        // Real outputs from the S24 (13 Dec): a successful grant prints nothing, install-existing prints a line.
        val granted = DualSetup.parse("__stickerdock_exit=0\n")
        assertTrue(granted.ok); assertEquals(0, granted.exitCode); assertNull(granted.reason)
        val installed = DualSetup.parse("Package app.stickerdock.qa installed for user: 95\n__stickerdock_exit=0\n")
        assertTrue(installed.ok); assertEquals("Package app.stickerdock.qa installed for user: 95", installed.output)
    }

    @Test
    fun aFailureGivesPmsOwnReasonWithoutTheStackTrace() {
        val raw = "\nException occurred while executing 'grant':\n" +
            "java.lang.IllegalArgumentException: Unknown permission android.permission.NOT_A_REAL_PERMISSION\n" +
            "\tat com.android.server.permission.access.permission.PermissionService.setRuntimePermissionGranted(x:44)\n" +
            "\tat android.os.Binder.execTransact(Binder.java:1359)\n__stickerdock_exit=255\n"
        val result = DualSetup.parse(raw)
        assertFalse(result.ok)
        assertEquals(255, result.exitCode)
        assertEquals("Unknown permission android.permission.NOT_A_REAL_PERMISSION", result.reason)

        val missing = DualSetup.parse("android.content.pm.PackageManager\$NameNotFoundException: Package com.x.y doesn't exist\n" +
            "__stickerdock_exit=1")
        assertEquals("Package com.x.y doesn't exist", missing.reason)
    }

    @Test
    fun withoutTheMarkerPmsFailureWordsDecide() {
        assertTrue(DualSetup.parse("").ok)
        assertTrue(DualSetup.parse("Package a.b installed for user: 95").ok)
        assertFalse(DualSetup.parse("Failure [not installed for 95]").ok)
        assertEquals("Failure [not installed for 95]", DualSetup.parse("Failure [not installed for 95]").reason)
        assertFalse(DualSetup.parse("Error: java.lang.SecurityException: denied").ok)
    }

    @Test
    fun thePairingCodeIsSixDigitsAndNothingElse() {
        assertEquals("123456", DualSetup.pairingCode("123456"))
        assertEquals("123456", DualSetup.pairingCode(" 123 456 "))
        assertEquals("123456", DualSetup.pairingCode("123-456"))
        assertNull(DualSetup.pairingCode("12345"))
        assertNull(DualSetup.pairingCode("1234567"))
        assertNull(DualSetup.pairingCode("12345a"))
        assertNull(DualSetup.pairingCode("123456;"))
        assertNull(DualSetup.pairingCode(""))
    }
}
