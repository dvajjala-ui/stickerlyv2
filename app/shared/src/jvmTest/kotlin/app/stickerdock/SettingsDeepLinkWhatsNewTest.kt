package app.stickerdock

import app.stickerdock.core.DeepLink
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.core.DeepLinks
import app.stickerdock.core.UpdateEntry
import app.stickerdock.core.WhatsNew
import app.stickerdock.ui.SettingId
import app.stickerdock.ui.SettingsGroup
import app.stickerdock.ui.SettingsLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepLinkTest {
    @Test fun searchOpensPastedLinksAndPackCodes() {
        val code = "3f2a9c1e-7b4d-4e8a-9c2f-0d1e2f3a4b5c"
        assertEquals(DeepLink.Pack(code), DeepLinks.fromSearch("  $code "))
        assertEquals(DeepLink.Pack(code), DeepLinks.fromSearch(code.uppercase()))
        assertEquals(DeepLink.Pack(code), DeepLinks.fromSearch("stickerdock://pack/$code"))
        assertEquals(DeepLink.Pack(code), DeepLinks.fromSearch("https://example.org/?pack=$code"))
        // Ordinary searches stay searches.
        assertNull(DeepLinks.fromSearch("arre yaar"))
        assertNull(DeepLinks.fromSearch("chai"))
        assertNull(DeepLinks.fromSearch("deadbeef"))
        assertNull(DeepLinks.fromSearch(""))
        assertNull(DeepLinks.fromSearch(null))
    }

    private val id = "3f2a9c1e-7b64-4d0a-9e51-0c8d2b7a1f44"

    @Test fun parsesCustomSchemeForms() {
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("stickerdock://pack/$id"))
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("stickerdock:///pack/$id"))
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("StickerDock://Pack/$id/"))
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("stickerdock://pack?id=$id"))
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("  stickerdock://pack/$id#top "))
    }

    @Test fun parsesStorefrontWebLink() {
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("https://example.org/stickers/?pack=$id"))
        assertEquals(DeepLink.Pack(id), DeepLinks.parse("http://example.org/?x=1&pack=$id&y=2"))
        assertEquals(DeepLink.Pack("abc_DEF-1"), DeepLinks.parse("https://example.org/?pack=abc%5FDEF-1"))
    }

    @Test fun rejectsAnythingElse() {
        assertNull(DeepLinks.parse(null))
        assertNull(DeepLinks.parse(""))
        assertNull(DeepLinks.parse("stickerdock://pack"))
        assertNull(DeepLinks.parse("stickerdock://pack/"))
        assertNull(DeepLinks.parse("stickerdock://sticker/$id"))
        assertNull(DeepLinks.parse("https://example.org/"))
        assertNull(DeepLinks.parse("content://media/external/file/1"))
        assertNull(DeepLinks.parse("ftp://example.org/?pack=$id"))
        assertNull(DeepLinks.parse("not a link"))
    }

    @Test fun rejectsIdsThatCouldInjectIntoAQuery() {
        assertNull(DeepLinks.parse("stickerdock://pack/a%20b"))
        assertNull(DeepLinks.parse("stickerdock://pack/x%27%3Bdrop"))
        assertNull(DeepLinks.parse("stickerdock://pack/${"a".repeat(65)}"))
        assertNull(DeepLinks.parse("https://example.org/?pack=a.b"))
        assertNull(DeepLinks.parse("https://example.org/?pack=%2e%2e%2f"))
    }

    @Test fun inboxKeepsALinkUntilItIsConsumed() {
        DeepLinkInbox.post("garbage")
        assertNull(DeepLinkInbox.pending.value)
        DeepLinkInbox.post("stickerdock://pack/$id")
        val link = DeepLinkInbox.pending.value
        assertEquals(DeepLink.Pack(id), link)
        DeepLinkInbox.consume(DeepLink.Pack("other"))   // a different link does not clear it
        assertEquals(link, DeepLinkInbox.pending.value)
        DeepLinkInbox.consume(link!!)
        assertNull(DeepLinkInbox.pending.value)
    }
}

class SettingsLayoutTest {
    private fun rows(vaultOpen: Boolean = true, canExportVault: Boolean = true, canAutoTag: Boolean = true) =
        SettingsLayout.sections(vaultOpen, canExportVault, canAutoTag)

    @Test fun groupsMatchTheBriefInOrder() {
        assertEquals(listOf("Account", "Appearance", "Privacy", "Notifications", "WhatsApp setup", "Advanced"), rows().map { it.group.title })
        assertTrue(rows().all { it.rows.isNotEmpty() })
    }

    @Test fun everyExistingSettingStaysReachable() {
        val all = rows().flatMap { it.rows }.toSet()
        listOf(
            SettingId.BACKUP_EXPORT, SettingId.BACKUP_RESTORE, SettingId.BACKUP_VAULT, SettingId.VAULT, SettingId.ADULT,
            SettingId.KEYBOARD, SettingId.KEYBOARD_TEST, SettingId.REDUCE_MOTION, SettingId.WHATSAPP_SETUP,
            SettingId.DUPLICATES, SettingId.AUTO_TAG, SettingId.DIAGNOSTICS, SettingId.WHATS_NEW, SettingId.THEME,
            SettingId.HOME_CARDS,
        ).forEach { assertTrue(it in all, "$it missing") }
        // Every row but the digest switch, which stays hidden until digests are sent (screen review 9 Dec).
        val hidden = if (SettingsLayout.DIGESTS_SENT) 0 else 1
        assertEquals(SettingId.entries.size - hidden, all.size)
        assertEquals(SettingId.entries.size - hidden, rows().sumOf { it.rows.size })   // each row in exactly one group
    }

    @Test fun vaultExportIsOptInAndOnlyWhileTheVaultIsOpen() {
        assertFalse(SettingId.BACKUP_VAULT in rows(vaultOpen = false).flatMap { it.rows })
        assertFalse(SettingId.BACKUP_VAULT in rows(canExportVault = false).flatMap { it.rows })
        assertTrue(SettingId.BACKUP_VAULT in rows().flatMap { it.rows })
    }

    @Test fun deviceDependentRowsHideWhenUnsupported() {
        assertFalse(SettingId.AUTO_TAG in rows(canAutoTag = false).flatMap { it.rows })
    }

    @Test fun privacyRowsExplainThemselvesInContext() {
        assertTrue(SettingId.ADULT.detail.orEmpty().contains("18"))
        assertTrue(SettingId.VAULT.detail.orEmpty().contains("never leave this phone"))
        // The vault's second paragraph waits behind a link; the 18+ row's one line stays in view.
        assertEquals("More about the vault", SettingId.VAULT.more)
        assertNull(SettingId.ADULT.more)
        assertEquals(SettingsGroup.PRIVACY, SettingId.ADULT.group)
        assertEquals(SettingsGroup.PRIVACY, SettingId.VAULT.group)
    }

    @Test fun notificationsStartOffAndUpdatesAreAlwaysReachable() {
        assertFalse(SettingsLayout.NOTIFY_DEFAULT)
        val notifications = rows().first { it.group == SettingsGroup.NOTIFICATIONS }.rows
        assertTrue(SettingId.WHATS_NEW in notifications)
        // No digest is sent yet, so there is no switch for one (screen review 9 Dec).
        assertFalse(SettingsLayout.DIGESTS_SENT)
        assertFalse(SettingId.NOTIFY_DIGEST in notifications)
    }
}

class WhatsNewTest {
    private val list = listOf(
        UpdateEntry("c", "3 Dec", "C", "c"), UpdateEntry("b", "2 Dec", "B", "b"), UpdateEntry("a", "1 Dec", "A", "a"),
    )

    @Test fun everythingIsUnreadForANewInstall() = assertEquals(3, WhatsNew.unreadCount(null, list))

    @Test fun countsEntriesNewerThanTheLastSeen() {
        assertEquals(0, WhatsNew.unreadCount("c", list))
        assertEquals(1, WhatsNew.unreadCount("b", list))
        assertEquals(2, WhatsNew.unreadCount("a", list))
    }

    @Test fun unknownSeenIdCountsAllAsUnread() = assertEquals(3, WhatsNew.unreadCount("zzz", list))

    @Test fun latestIsTheFirstEntry() {
        assertEquals("c", WhatsNew.latestId(list))
        assertNull(WhatsNew.latestId(emptyList()))
    }

    @Test fun shippedListIsNewestFirstWithUniqueIds() {
        val ids = WhatsNew.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.isNotEmpty())
        assertEquals(0, WhatsNew.unreadCount(ids.first()))
        assertTrue(WhatsNew.entries.all { it.title.isNotBlank() && it.body.isNotBlank() })
    }
}
