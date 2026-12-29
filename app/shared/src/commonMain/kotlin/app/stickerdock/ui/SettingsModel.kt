package app.stickerdock.ui

/** The Settings groups from the design brief, in display order. */
enum class SettingsGroup(val title: String, val intro: String) {
    ACCOUNT("Account", "Your stickers live on this phone. No sign-in is needed."),
    APPEARANCE("Appearance", "Light, dark, or match your phone."),
    PRIVACY("Privacy", "Choose what you see and what stays on this phone."),
    NOTIFICATIONS("Notifications", "None are sent yet. Updates are always listed in the app."),
    WHATSAPP("WhatsApp setup", "Choose where your packs go and set up the keyboard."),
    ADVANCED("Advanced", "Library tools and app details."),
}

/**
 * Every setting row. Each is reachable from exactly one group. [detail] explains the row in context; with [more] set,
 * it waits behind a link of that name, so a row never shows two paragraphs at once (screen review 9 Dec).
 */
enum class SettingId(val group: SettingsGroup, val title: String, val summary: String, val detail: String? = null,
                     val more: String? = null) {
    SYNC(SettingsGroup.ACCOUNT, "Sync and backup", "Share likes between your phones and keep a copy of your stickers online. Off until you turn it on."),
    BACKUP_EXPORT(SettingsGroup.ACCOUNT, "Back up my stickers", "Save a ZIP copy of your stickers and packs."),
    BACKUP_RESTORE(SettingsGroup.ACCOUNT, "Restore from a backup", "Bring stickers back from a ZIP you saved."),
    LIBRARY_RESET(SettingsGroup.ACCOUNT, "Clear my stickers", "Clear this library after saving a backup on this phone."),
    BACKUP_VAULT(SettingsGroup.ACCOUNT, "Back up with the private vault", "Include vault stickers. Anyone with the file can open them."),
    ADULT(SettingsGroup.PRIVACY, "18+ stickers", "Adult humour only, never nudity. Blurred until you opt in.",
        "Turning this on asks you to confirm you are 18 or older. Turn it off here any time."),
    VAULT(SettingsGroup.PRIVACY, "Private vault", "Your own sensitive stickers, kept offline on this phone. Never shared, synced or recommended.",
        "Vault stickers can be explicit because they are yours. They never leave this phone, never reach Discover, " +
            "and stay out of backups unless you choose to include them.", more = "More about the vault"),
    NOTIFY_DIGEST(SettingsGroup.NOTIFICATIONS, "Weekly digest", "New stickers from packs you follow, once a week. No chat details.",
        "Digests are not sent yet. Your choice is saved, and your phone asks for permission only when they start."),
    WHATS_NEW(SettingsGroup.NOTIFICATIONS, "What's new", "Recent updates to StickerDock."),
    WHATSAPP_SETUP(SettingsGroup.WHATSAPP, "WhatsApp and Business", "Choose where your packs go."),
    KEYBOARD(SettingsGroup.WHATSAPP, "Keyboard settings", "Turn on the StickerDock keyboard to use stickers in a chat."),
    KEYBOARD_TEST(SettingsGroup.WHATSAPP, "Try the keyboard", "Open your keyboard and give the stickers a go."),
    THEME(SettingsGroup.APPEARANCE, "Theme", "Choose light, dark, or follow your phone."),
    REDUCE_MOTION(SettingsGroup.APPEARANCE, "Reduce motion", "Show a still image when a pack is saved."),
    HOME_CARDS(SettingsGroup.APPEARANCE, "WhatsApp status on Home", "Show the WhatsApp setup and keyboard card on Home."),
    DUPLICATES(SettingsGroup.ADVANCED, "Find duplicates", "Merge copies of the same sticker and keep their pack places."),
    AUTO_TAG(SettingsGroup.ADVANCED, "Words on stickers", "Read printed words on this phone so search can find them."),
    DIAGNOSTICS(SettingsGroup.ADVANCED, "Report a problem", "See app details you can copy and send us if something isn't working."),
}

data class SettingsSection(val group: SettingsGroup, val rows: List<SettingId>)

/** Which rows apply on this device. Pure, so the grouping is unit-tested. */
object SettingsLayout {
    /** Notifications start Off. */
    const val KEY_NOTIFY_DIGEST = "notify_digest"
    const val NOTIFY_DEFAULT = false

    /**
     * No digest is sent yet, so its switch stays hidden until one is (screen review 9 Dec: a switch that does nothing
     * reads as broken). A choice saved before is kept. When digests start, show the row again and give
     * [SettingsGroup.NOTIFICATIONS] back an intro that says notifications are off until turned on.
     */
    const val DIGESTS_SENT = AppFeatureVisibility.WEEKLY_DIGEST

    fun sections(vaultOpen: Boolean, canExportVault: Boolean, canAutoTag: Boolean): List<SettingsSection> =
        SettingsGroup.entries.map { group ->
            SettingsSection(group, SettingId.entries.filter { it.group == group && visible(it, vaultOpen, canExportVault, canAutoTag) })
        }

    private fun visible(id: SettingId, vaultOpen: Boolean, canExportVault: Boolean, canAutoTag: Boolean) = when (id) {
        SettingId.BACKUP_VAULT -> canExportVault && vaultOpen   // opt-in, and only while the vault is open
        SettingId.AUTO_TAG -> canAutoTag
        SettingId.NOTIFY_DIGEST -> DIGESTS_SENT
        SettingId.DUPLICATES -> AppFeatureVisibility.FIND_DUPLICATES
        else -> true
    }
}
