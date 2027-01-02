package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.LocalDates
import app.stickerdock.core.Rating
import app.stickerdock.core.Sha256
import app.stickerdock.core.StickerKind
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.host.Prefs
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.PackHistory
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.sync.AccountLike
import app.stickerdock.sync.CloudBackup
import app.stickerdock.sync.LikeChange
import app.stickerdock.sync.LikeCounts
import app.stickerdock.sync.LikeSync
import app.stickerdock.sync.SyncClient
import app.stickerdock.sync.SyncCode
import app.stickerdock.sync.SyncFailure
import app.stickerdock.sync.SyncManager
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun uuid(n: Int) = "00000000-0000-4000-8000-" + n.toString().padStart(12, '0')

private class Phone {
    val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { StickerDatabase.Schema.create(it) }
    val data = mutableMapOf<String, ByteArray>()
    var clock = 1_000_000L
    private var sequence = 0
    val library = Library(StickerDatabase(driver), object : StickerFiles {
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }, now = { clock++ }, newId = { "id-${++sequence}" })
    val prefs = object : Prefs {
        val strings = mutableMapOf<String, String?>()
        val flags = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, default: Boolean) = flags[key] ?: default
        override fun putBoolean(key: String, value: Boolean) { flags[key] = value }
        override fun getString(key: String) = strings[key]
        override fun putString(key: String, value: String?) { strings[key] = value }
    }

    fun add(salt: Int, vault: Boolean = false, origin: Origin = Origin.IMPORT, ref: String? = null, rating: Rating = Rating.GENERAL) =
        (library.addSticker(TestWebp.vp8(salt = salt), origin, originRef = ref, vault = vault, rating = rating) as AddResult.Added).id

    fun liked(adult: Boolean = true) = runBlocking { library.likedDiscoverIdsFlow(adult).first() }
}

private fun sha(salt: Int) = Sha256.hex(TestWebp.vp8(salt = salt))

/** The likes queue, and bringing the account's list back. */
class LikeSyncTest {
    @Test fun onlyTheLastChangeOfAStickerWaitsAndOnlyDiscoverStickersDo() {
        val phone = Phone()
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        phone.library.setFavorite(phone.add(1), true)                                              // a local import
        phone.library.setFavorite(phone.add(2, origin = Origin.DISCOVER, ref = uuid(2)), true)
        phone.library.setFavorite(phone.add(3, vault = true, origin = Origin.DISCOVER, ref = uuid(3)), true)
        assertEquals(listOf(uuid(1) to false, uuid(2) to true), phone.library.likeChanges().map { it.stickerId to it.liked })
    }

    @Test fun unlikingACopyUnlikesTheDiscoverStickerItMatches() {
        val phone = Phone()
        phone.library.toggleDiscoverLike(uuid(1), sha(1), Rating.GENERAL)
        phone.library.setFavorite(phone.add(1), false)
        assertEquals(listOf(uuid(1) to false), phone.library.likeChanges().map { it.stickerId to it.liked })
    }

    @Test fun aChangeMadeWhileSendingStaysQueued() {
        val phone = Phone()
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        val sent = phone.library.likeChanges()
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        phone.library.likesSent(sent)
        assertEquals(listOf(false), phone.library.likeChanges().map { it.liked })
    }

    @Test fun theAccountListIsAppliedButNeverOverANewerChangeHere() {
        val phone = Phone()
        val copy = phone.add(3)
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        phone.library.toggleDiscoverLike(uuid(2), null, Rating.GENERAL)
        phone.library.likesSent(phone.library.likeChanges().filter { it.stickerId == uuid(1) })
        fun like(n: Int, rating: Rating = Rating.GENERAL) = AccountLike(uuid(n), sha(n), rating, 5)
        phone.library.applyAccountLikes(listOf(like(3), like(4, Rating.ADULT)), listOf(like(1), like(2)))
        assertTrue(phone.library.sticker(copy)!!.favorite, "the copy already here shows the heart")
        assertEquals(setOf(uuid(2), uuid(4)), phone.liked().toSet(), "2 was liked again here and is still waiting; 3 is the copy")
        assertEquals(listOf(uuid(2)), phone.liked(adult = false), "an 18+ like stays behind the switch")
        assertEquals(1, phone.library.likeChanges().size, "applying the list queues nothing")
    }

    @Test fun anOldUnlikeDoesNotTakeAStarFromTheSamePictureImportedHere() {
        val phone = Phone()
        val mine = phone.add(1)
        phone.library.setFavorite(mine, true)
        phone.library.applyAccountLikes(emptyList(), listOf(AccountLike(uuid(1), sha(1), Rating.GENERAL, 0)))
        assertTrue(phone.library.sticker(mine)!!.favorite)
    }

    @Test fun aLikedStickerMovedToTheVaultDoesNotComeBackThroughSync() {
        val phone = Phone()
        val hidden = phone.add(1, origin = Origin.DISCOVER, ref = uuid(1))
        phone.library.setFavorite(hidden, true)
        phone.library.likesSent(phone.library.likeChanges())
        phone.library.setVault(listOf(hidden), true)
        phone.library.applyAccountLikes(listOf(AccountLike(uuid(1), sha(1), Rating.GENERAL, 5)), emptyList())
        assertTrue(phone.liked().isEmpty())
    }

    @Test fun turningSyncOnQueuesEveryLikeAsAFirstMerge() {
        val phone = Phone()
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        phone.library.setFavorite(phone.add(2, origin = Origin.DISCOVER, ref = uuid(2)), true)
        phone.library.setFavorite(phone.add(3, vault = true, origin = Origin.DISCOVER, ref = uuid(3)), true)
        phone.library.clearLikeChanges()
        phone.library.queueAllLikes()
        val queue = phone.library.likeChanges()
        assertEquals(setOf(uuid(1), uuid(2)), queue.map { it.stickerId }.toSet())
        assertTrue(queue.all { it.first && it.liked })
    }

    @Test fun batchesKeepFirstMergesApartAndSendAges() {
        val queue = (1..250).map { LikeChange(uuid(it), true, true, it.toLong()) } + LikeChange(uuid(999), false, false, 0)
        val batch = assertNotNull(LikeSync.next(queue))
        assertEquals(200 to true, batch.changes.size to batch.first)
        assertEquals(uuid(1), batch.changes.first().stickerId)
        assertEquals(false, LikeSync.next(queue.filterNot { it.first })?.first)
        assertNull(LikeSync.next(emptyList()))
        assertEquals(40L, LikeSync.ageMillis(LikeChange("x", true, false, 60), 100))
        assertEquals(0L, LikeSync.ageMillis(LikeChange("x", true, false, 160), 100), "a clock set back is now")
        assertEquals(listOf("nope"), LikeSync.unsendable(queue + LikeChange("nope", true, false, 1)).map { it.stickerId })
    }

    @Test fun aCodeIsReadHoweverItWasTyped() {
        val code = "0123456789ABCDEFGHJKMNPQR"
        assertEquals(code, SyncCode.clean(" o1234 56789-abcde\nfghjk mnpqr "))
        assertEquals("011", SyncCode.clean("OIl"))
        assertEquals("01234 56789 ABCDE FGHJK MNPQR", SyncCode.show(code))
        assertTrue(SyncCode.valid(code))
        assertFalse(SyncCode.valid(code.dropLast(1)))
        assertFalse(SyncCode.valid(SyncCode.clean(code.dropLast(1) + "U")), "U is not in the alphabet")
    }
}

class PackHistoryTest {
    private val phone = Phone()
    private val lib = phone.library

    private fun sentPack(vararg salts: Int): Pair<String, List<String>> {
        val ids = salts.map { phone.add(it) }
        val pack = lib.createPack("Office", StickerKind.STATIC)
        lib.addToPack(pack, ids)
        assertTrue(lib.packHistory(true).isEmpty(), "a pack never sent has no history")
        lib.setShelf(pack, true)
        return pack to ids
    }

    @Test fun aSendIsKeptAndEditsCloseTogetherAreOneLine() {
        val (pack, ids) = sentPack(1, 2, 3, 4, 5)
        lib.setShelf(pack, true)
        lib.removeFromPack(pack, listOf(ids[0]))
        lib.removeFromPack(pack, listOf(ids[1]))
        assertEquals(listOf(false to 3, true to 5), lib.packHistory(true).map { it.sent to it.stickerShas.size })
        phone.clock += PackHistory.ONE_EDIT_MS
        lib.renamePack(pack, "Work")
        assertEquals(listOf("Work", "Office", "Office"), lib.packHistory(true).map { it.name })
    }

    @Test fun anOldVersionComesBackAsANewPackWithoutTouchingTheOldOne() {
        val (pack, ids) = sentPack(1, 2, 3, 4)
        lib.setTray(pack, ids[2])
        lib.removeFromPack(pack, ids.take(2))
        lib.deleteStickers(listOf(ids[0]))
        lib.setVault(listOf(ids[1]), true)
        val first = lib.packHistory(true).last()
        assertEquals(listOf(ids[2], ids[3]), lib.versionStickers(first).map { it.id }, "deleted and vault stickers are not shown")
        val restored = assertNotNull(lib.restoreVersion(first.id))
        assertEquals(1, restored.missing, "the vault sticker stays in the vault")
        assertEquals(listOf(ids[0], ids[2], ids[3]), lib.packStickers(restored.packId).map { it.id })
        assertEquals("Office (restored)", lib.pack(restored.packId)!!.name)
        assertEquals(listOf(ids[2], ids[3]), lib.packStickers(pack).map { it.id })
        lib.deletePacks(listOf(pack, restored.packId))
        assertTrue(lib.packHistory(true).isNotEmpty(), "history outlives its pack")
    }

    @Test fun vaultPacksAndTheSavedPackAreNotRecordedAndAdultOnesHideWithTheSwitch() {
        val vault = lib.createPack("Private", StickerKind.STATIC, vault = true)
        lib.addToPack(vault, (1..3).map { phone.add(it, vault = true) })
        lib.setShelf(vault, true)
        lib.syncSavedTray(StickerKind.STATIC, Rating.GENERAL, (4..7).map { phone.add(it) })
        assertTrue(lib.packHistory(true).isEmpty())
        val adult = lib.createPack("Spicy", StickerKind.STATIC, Rating.ADULT)
        lib.addToPack(adult, (8..10).map { phone.add(it, rating = Rating.ADULT) })
        lib.setShelf(adult, true)
        assertEquals(1 to 0, lib.packHistory(true).size to lib.packHistory(false).size)
    }

    @Test fun theHistoryIsBoundedAndListedByMonth() {
        val (pack, _) = sentPack(1, 2, 3)
        repeat(40) { phone.clock += PackHistory.ONE_EDIT_MS; lib.renamePack(pack, "Name $it") }
        assertEquals(PackHistory.PER_PACK, lib.packHistory(true).size)
        assertEquals("Name 39", lib.packHistory(true).first().name)

        val base = lib.packHistory(true).first()
        val dec = 1_798_675_200_000L   // 31 Dec 2026, 00:00 UTC
        val months = PackHistory.months(listOf(base.copy(id = "a", madeAt = dec + 86_400_000), base.copy(id = "b", madeAt = dec),
            base.copy(id = "c", madeAt = dec - 9 * 86_400_000L))) { LocalDates.day(it, 0) }
        assertEquals(listOf("January 2027" to 1, "December 2026" to 2), months.map { it.title to it.versions.size })
    }

    @Test fun datesFollowThePhonesTimeZone() {
        assertEquals("1 Jan 1970", LocalDates.day(0, 0).label)
        assertEquals("29 Feb 2024", LocalDates.day(1_709_164_800_000L, 0).label)
        assertEquals("31 Dec 1969", LocalDates.day(0, -3_600_000).label)
        assertEquals("1 Jan 2027", LocalDates.day(1_798_675_200_000L + 20 * 3_600_000L, 5 * 3_600_000L + 1_800_000L).label)
    }

    @Test fun packsAlreadyInWhatsAppStartTheirHistoryWithTheUpdate() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        StickerDatabase.Schema.create(driver)
        listOf("DROP TABLE library_reset", "DROP TABLE like_change", "DROP TABLE pack_history",
            "INSERT INTO sticker(id,sha256,kind,byte_size,origin,created_at,updated_at) VALUES ('a','ha','STATIC',1,'IMPORT',1,1),('b','hb','STATIC',1,'IMPORT',1,1)",
            "INSERT INTO sticker(id,sha256,kind,byte_size,origin,created_at,updated_at,vault) VALUES ('v','hv','STATIC',1,'IMPORT',1,1,1)",
            "INSERT INTO pack(id,name,kind,on_shelf,vault,origin,tray_sticker_id,created_at,updated_at) VALUES ('p','Sent','STATIC',1,0,'USER','a',1,7),('q','Not sent','STATIC',0,0,'USER',NULL,1,7),('w','Vault','STATIC',1,1,'USER',NULL,1,7)",
            "INSERT INTO pack_item(pack_id,sticker_id,position) VALUES ('p','b',0),('p','a',1),('q','a',0),('w','v',0)",
        ).forEach { driver.execute(null, it, 0) }
        StickerDatabase.Schema.migrate(driver, 6, StickerDatabase.Schema.version)
        val rows = StickerDatabase(driver).libraryQueries.packHistory(1L).executeAsList()
        assertEquals(listOf(listOf("p", "Sent", "ha", "hb ha", "SENT", 7L)),
            rows.map { listOf(it.pack_id, it.name, it.cover_sha, it.sticker_shas, it.reason, it.made_at) })
    }
}

class CloudBackupPlanTest {
    @Test fun thePrivateVaultIsNeverInTheListOfWhatLeavesThePhone() {
        val phone = Phone()
        val lib = phone.library
        val own = (1..3).map { phone.add(it) }
        val remote = phone.add(4, origin = Origin.DISCOVER, ref = uuid(4))
        val secret = phone.add(5, vault = true)
        val vaultPack = lib.createPack("Secret pack", StickerKind.STATIC, vault = true)
        lib.addToPack(vaultPack, listOf(secret))
        val pack = lib.createPack("Mine", StickerKind.STATIC)
        lib.addToPack(pack, own + remote)
        lib.setShelf(pack, true)
        lib.setVault(listOf(own[0]), true)          // its hash is still in the recorded history

        val plan = CloudBackup.plan(lib)
        assertEquals(setOf(sha(2), sha(3)), plan.files.keys, "own stickers are copied, the Discover one is not")
        assertEquals(uuid(4), plan.manifest.stickers.single { it.discover != null }.discover)
        assertEquals(listOf("Mine"), plan.manifest.packs.map { it.name })
        assertTrue(plan.manifest.history.isNotEmpty())
        val said = plan.manifest.toString()
        listOf(sha(1), sha(5), "Secret pack").forEach { assertFalse(it in said, "$it leaked into the backup") }

        // Even when a caller hands vault stickers and packs in, the plan drops them.
        val all = lib.stickers(StickerFilter(includeAdult = true)) + lib.stickers(StickerFilter(includeAdult = true, vault = true))
        val packs = (lib.packs(true) + lib.packs(true, vault = true)).map { it to lib.packStickers(it.id) }
        assertEquals(plan, CloudBackup.plan(all, packs, lib.packHistory(true)))
        assertEquals(setOf(sha(3)), CloudBackup.plan(lib, unreadable = setOf(sha(2))).files.keys)
    }
}

/** A small stand-in for the server: sync, likes and backups of one account. */
private class FakeServer {
    val calls = mutableListOf<String>()
    val bodies = mutableListOf<Pair<String, JsonElement>>()
    val files = mutableMapOf<String, ByteArray>()
    var manifest: JsonElement? = null
    var signUps = 0
    var token = 0
    var accountOn = false
    var phones = 1
    var likes = """{"liked":[],"unliked":[]}"""
    var joinAnswer = "joined"
    var backupEnabled = true
    var failUploadsAfter = Int.MAX_VALUE
    var knowsToken = true
    private val account = uuid(77)

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        calls += "${request.method.value} $path"
        val bytes = (request.body as? OutgoingContent.ByteArrayContent)?.bytes() ?: ByteArray(0)
        if (request.body.contentType?.toString()?.startsWith("application/json") == true) bodies += path to Json.parseToJsonElement(bytes.decodeToString())
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        fun ok(text: String) = respond(text, HttpStatusCode.OK, json)
        fun no(message: String, status: HttpStatusCode = HttpStatusCode.BadRequest) = respond("""{"message":"$message"}""", status, json)
        fun tokens() = ok("""{"access_token":"a${++token}","refresh_token":"r$token"}""")
        val public = path.startsWith("/auth/") || path.startsWith("/rest/v1/discover") || "/public/" in path || path.endsWith("/sticker_like_counts")
        if (!public) assertEquals("Bearer a$token", request.headers["Authorization"])
        val body = bodies.lastOrNull()?.second
        when {
            path == "/auth/v1/signup" -> { signUps++; knowsToken = true; tokens() }
            path == "/auth/v1/token" -> if (knowsToken && body!!.jsonObject.getValue("refresh_token").jsonPrimitive.content == "r$token") tokens()
                else no("Invalid Refresh Token")
            path.endsWith("/start_sync") -> { accountOn = true; respond("", HttpStatusCode.NoContent) }
            path.endsWith("/sync_state") -> ok(if (accountOn) """{"on":true,"account":"$account","phones":$phones,"code_made_at":"t1"}""" else """{"on":false}""")
            path.endsWith("/renew_sync_code") -> ok("""{"code":"0123456789ABCDEFGHJKMNPQR","code_made_at":"t1"}""")
            path.endsWith("/join_sync") -> { if (joinAnswer == "joined") { accountOn = true; phones = 2 }; ok("\"$joinAnswer\"") }
            path.endsWith("/my_likes") -> ok(likes)
            path.endsWith("/leave_sync") || path.endsWith("/delete_synced_data") -> { accountOn = false; respond("", HttpStatusCode.NoContent) }
            path.endsWith("/backup_state") -> ok("""{"enabled":$backupEnabled,"used":10,"limit":50000000,"backups":[]}""")
            path.endsWith("/missing_backup_files") -> ok(body!!.jsonObject.getValue("p_hashes").jsonArray
                .filterNot { "$account/${it.jsonPrimitive.content}.webp" in files }.toString())
            path.endsWith("/save_backup") -> { manifest = body!!.jsonObject.getValue("p_manifest"); ok("\"${uuid(5)}\"") }
            path.endsWith("/load_backup") -> ok(manifest?.toString() ?: "null")
            path.endsWith("/spare_backup_files") -> ok(if (body!!.jsonObject.getValue("p_all").jsonPrimitive.content == "true")
                files.keys.joinToString(",", "[", "]") { "\"$it\"" } else "[]")
            path.startsWith("/storage/v1/object/backups/") && request.method == HttpMethod.Post -> when {
                files.size >= failUploadsAfter -> no("down", HttpStatusCode.InternalServerError)
                else -> { files[path.removePrefix("/storage/v1/object/backups/")] = bytes; ok("{}") }
            }
            path == "/storage/v1/object/backups" && request.method == HttpMethod.Delete -> {
                body!!.jsonObject.getValue("prefixes").jsonArray.forEach { files.remove(it.jsonPrimitive.content) }
                ok("[]")
            }
            path.startsWith("/storage/v1/object/authenticated/backups/") ->
                files[path.removePrefix("/storage/v1/object/authenticated/backups/")]?.let { respond(it) } ?: no("gone")
            path == "/rest/v1/discover_stickers" -> ok("""[{"id":"${uuid(4)}","file_path":"four.webp"}]""")
            path == "/storage/v1/object/public/stickers/four.webp" -> respond(TestWebp.vp8(salt = 4))
            path == "/rest/v1/rpc/sticker_like_counts" -> ok("""[{"sticker_id":"${uuid(1)}","likes":3}]""")
            else -> respond("", HttpStatusCode.NoContent)
        }
    }
    val discover = DiscoverClient.withHttp("https://sync.test", HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } })
    fun manager(phone: Phone) = SyncManager(phone.library, phone.prefs, SyncClient("https://sync.test", "sb_publishable_test", HttpClient(engine)), discover)
}

class SyncManagerTest {
    private val phone = Phone()
    private val server = FakeServer()

    @Test fun nothingIsSentAndNoAccountExistsUntilSyncIsTurnedOn() = runBlocking {
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        val sync = server.manager(phone)
        assertFalse(sync.state.value.on)
        assertTrue(server.calls.isEmpty())
        server.likes = """{"liked":[{"id":"${uuid(9)}","sha256":"${sha(9)}","rating":"general","age":5}],"unliked":[]}"""
        sync.turnOn()
        assertTrue(sync.state.value.on)
        assertEquals("0123456789ABCDEFGHJKMNPQR", sync.state.value.code)
        assertEquals(setOf(uuid(1), uuid(9)), phone.liked().toSet(), "both sides keep their likes")
        val sent = server.bodies.single { it.first.endsWith("/set_sticker_likes") }.second.jsonObject
        assertEquals("true", sent.getValue("p_first").jsonPrimitive.content)
        assertTrue(phone.library.likeChanges().isEmpty())

        // A restart resumes the same account instead of making another one.
        server.manager(phone).syncNow()
        assertEquals(1, server.signUps)
    }

    @Test fun theCodeTravelsInTheBodyNeverInAnAddress() = runBlocking {
        val sync = server.manager(phone)
        assertFailsWith<SyncFailure> { sync.join("too short") }
        assertTrue(server.calls.isEmpty(), "a code that cannot be right makes no account")
        server.joinAnswer = "wrong"
        assertFailsWith<SyncFailure> { sync.join("01234 56789 ABCDE FGHJK MNPQR") }
        assertFalse(sync.state.value.on)
        server.joinAnswer = "joined"
        sync.join("01234 56789 ABCDE FGHJK MNPQR")
        assertEquals(1, server.signUps, "a second try uses the same sign-in")
        assertEquals(2, sync.state.value.phones)
        assertTrue(server.calls.none { "0123456789ABCDEFGHJKMNPQR" in it })
    }

    @Test fun aPhoneSignedOutByTheServerJoinsAgainWithItsCode() = runBlocking {
        server.manager(phone).turnOn()
        server.knowsToken = false
        val again = server.manager(phone)
        again.syncNow()
        assertTrue(again.state.value.on)
        assertEquals(2, server.signUps)

        server.knowsToken = false
        server.joinAnswer = "wrong"
        val out = server.manager(phone)
        assertFailsWith<SyncFailure> { out.syncNow() }
        assertFalse(out.state.value.on)
        assertNotNull(out.state.value.notice)
        Unit
    }

    @Test fun dataDeletedOnAnotherPhoneTurnsSyncOffHereAndKeepsTheLikes() = runBlocking {
        phone.library.toggleDiscoverLike(uuid(1), null, Rating.GENERAL)
        val sync = server.manager(phone)
        sync.turnOn()
        server.accountOn = false
        sync.syncNow()
        assertFalse(sync.state.value.on)
        assertNotNull(sync.state.value.notice)
        assertEquals(listOf(uuid(1)), phone.liked())
        assertNull(phone.prefs.getString("sync_token"))
    }

    @Test fun aBackupCarriesOnAfterACutAndRestoresOnAnotherPhoneWithoutTheVault() = runBlocking {
        val lib = phone.library
        val own = (1..3).map { phone.add(it) }
        val remote = phone.add(4, origin = Origin.DISCOVER, ref = uuid(4))
        phone.add(5, vault = true)
        lib.setFavorite(own[0], true)
        val pack = lib.createPack("Mine", StickerKind.STATIC)
        lib.addToPack(pack, own + remote)
        lib.setTray(pack, own[1])
        val sync = server.manager(phone)
        sync.turnOn()
        assertFalse(sync.state.value.backupOn)
        assertFailsWith<SyncFailure> { sync.backUp() }
        sync.setBackup(true)

        server.failUploadsAfter = 2
        assertFailsWith<SyncFailure> { sync.backUp() }
        assertNull(server.manifest, "a backup only exists once every file arrived")
        server.failUploadsAfter = Int.MAX_VALUE
        sync.backUp()
        assertEquals(setOf(sha(1), sha(2), sha(3)), server.files.keys.map { it.substringAfter('/').removeSuffix(".webp") }.toSet())
        assertEquals(3, server.calls.count { it.startsWith("POST /storage") } - 1, "two arrived, one failed, then only the last was sent")

        val other = Phone()
        val kept = other.add(1)
        other.library.updateMeta(kept, "My own name", "", "")
        val second = server.manager(other)
        second.turnOn()
        val result = second.restore(uuid(5))
        assertEquals(Triple(3, 1, 0), Triple(result.stickers, result.packs, result.missing))
        assertEquals("My own name", other.library.sticker(kept)!!.label, "what is here is not overwritten")
        val restored = other.library.packs(includeAdult = true).single()
        assertEquals(listOf(sha(1), sha(2), sha(3), sha(4)), other.library.packStickers(restored.id).map { it.sha256 })
        assertEquals(sha(2), other.library.sticker(restored.trayStickerId!!)!!.sha256)
        assertTrue(other.library.stickers(StickerFilter(vault = true)).isEmpty())
        assertEquals(0, second.restore(uuid(5)).stickers, "restoring twice adds nothing")
    }

    @Test fun aServerWithBackupOffUploadsNothing() = runBlocking {
        phone.add(1)
        server.backupEnabled = false
        val sync = server.manager(phone)
        sync.turnOn(); sync.setBackup(true)
        assertFailsWith<SyncFailure> { sync.backUp() }
        assertTrue(server.files.isEmpty())
    }

    @Test fun theLastPhoneLeavingRemovesItsFilesFirst() = runBlocking {
        phone.add(1)
        val sync = server.manager(phone)
        sync.turnOn(); sync.setBackup(true); sync.backUp()
        assertEquals(1, server.files.size)
        sync.turnOff()
        assertTrue(server.files.isEmpty())
        assertFalse(sync.state.value.on)
        assertEquals(1, phone.library.stickers(StickerFilter()).size)
        assertTrue(server.calls.indexOfFirst { it.startsWith("DELETE") } < server.calls.indexOfLast { it.endsWith("/leave_sync") })
    }

    @Test fun likeCountsAreTotalsAndNeverFailThePage() = runBlocking {
        assertEquals(mapOf(uuid(1) to 3), LikeCounts(server.discover).likeCounts(listOf(uuid(1), "not-an-id")))
        val broken = DiscoverClient.withHttp("https://sync.test", HttpClient(MockEngine { respond("{}", HttpStatusCode.NotFound) }))
        assertTrue(LikeCounts(broken).likeCounts(listOf(uuid(1))).isEmpty())
    }
}
