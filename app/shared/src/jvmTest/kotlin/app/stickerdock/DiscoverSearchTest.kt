package app.stickerdock

import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.DiscoverSearch
import app.stickerdock.discover.MotionFilter
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SearchHistory
import app.stickerdock.discover.SearchText
import app.stickerdock.discover.SourceCredit
import app.stickerdock.discover.UseKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Discover search, the Still / Moving filter and "more like this": the pure rules, and the calls against a fake
 * backend that does or does not have the newer functions yet.
 */
class DiscoverSearchTest {
    // ------------------------------------------------------------------------------------------------ pure rules

    @Test fun queriesAreTrimmedSingleSpacedAndCappedAt80() {
        assertEquals("kya baat hai", SearchText.clean("  kya   baat\n\thai  "))
        assertEquals("", SearchText.clean("   \n "))
        assertEquals(80, SearchText.clean("a".repeat(200)).length)
        assertEquals("a".repeat(79), SearchText.clean("a".repeat(79) + " " + "b".repeat(50)), "a cut that lands on the space is trimmed")
        // 79 letters and an emoji (two chars): the cut must not leave half of it behind.
        val cut = SearchText.clean("a".repeat(79) + "😂")
        assertEquals("a".repeat(79), cut)
        assertFalse(cut.last().isHighSurrogate())
    }

    @Test fun historyKeepsTheLastEightNewestFirstWithoutRepeats() {
        var history = emptyList<String>()
        (1..10).forEach { history = SearchHistory.add(history, "search $it") }
        assertEquals((10 downTo 3).map { "search $it" }, history, "eight kept, the oldest dropped")
        history = SearchHistory.add(history, "  SEARCH 5 ")
        assertEquals("SEARCH 5", history.first(), "searching again moves it to the front")
        assertEquals(8, history.size)
        assertEquals(1, history.count { it.equals("search 5", ignoreCase = true) })
        assertEquals(history, SearchHistory.add(history, "   "), "a blank search is never stored")
        assertEquals(SearchText.MAX, SearchHistory.add(emptyList(), "x".repeat(300)).single().length, "stored as it would be sent")
    }

    @Test fun historyRemovesOneOrAllAndSurvivesStorage() {
        val history = listOf("gussa", "office memes", "chai")
        assertEquals(listOf("gussa", "chai"), SearchHistory.remove(history, "Office Memes"))
        assertEquals(history, SearchHistory.decode(SearchHistory.encode(history)))
        assertNull(SearchHistory.encode(emptyList()), "clearing removes the stored value")
        assertEquals(emptyList(), SearchHistory.decode(null))
        assertEquals(emptyList(), SearchHistory.decode("not json"))
        assertEquals(emptyList(), SearchHistory.decode("""{"a":1}"""))
        // A stored list that was edited by hand is cleaned the same way a typed search is.
        assertEquals(listOf("a b", "c"), SearchHistory.decode("""["  a   b ","A B","","c"]"""))
        assertEquals(SearchHistory.MAX, SearchHistory.decode(SearchHistory.encode((1..20).map { "q$it" })).size)
    }

    @Test fun motionFilterMapsToTheBackendKind() {
        assertEquals(listOf("All", "Still", "Moving"), MotionFilter.entries.map { it.label })
        assertEquals(listOf(null, "static", "animated"), MotionFilter.entries.map { it.kind })
        assertTrue(MotionFilter.ALL.allows(animated = true) && MotionFilter.ALL.allows(animated = false))
        assertTrue(MotionFilter.STILL.allows(animated = false) && !MotionFilter.STILL.allows(animated = true))
        assertTrue(MotionFilter.MOVING.allows(animated = true) && !MotionFilter.MOVING.allows(animated = false))
    }

    @Test fun adultRowsAreDroppedUnlessOptedInAndFiltersNarrow() {
        val rows = listOf(
            RemoteSticker("a", filePath = "a.webp", category = "office"),
            RemoteSticker("b", filePath = "b.webp", category = "office", kind = "animated"),
            RemoteSticker("c", filePath = "c.webp", category = "dark", rating = "adult"),
            RemoteSticker("d", filePath = "d.webp", rating = "something-new"),
        )
        assertEquals(listOf("a", "b"), DiscoverRules.stickers(rows, includeAdult = false).map { it.id },
            "only rows rated general pass with 18+ off, whatever else the rating says")
        assertEquals(4, DiscoverRules.stickers(rows, includeAdult = true).size)
        assertEquals(listOf("b"), DiscoverRules.stickers(rows, true, category = "office", motion = MotionFilter.MOVING).map { it.id })
        assertEquals(emptyList(), DiscoverRules.stickers(rows, false, category = "dark"))
        val packs = listOf(RemotePack("p", "Office"), RemotePack("q", "Savage", rating = "adult", kind = "animated", category = "dark"))
        assertEquals(listOf("p"), DiscoverRules.packs(packs, includeAdult = false).map { it.id })
        assertEquals(listOf("q"), DiscoverRules.packs(packs, true, category = "dark", motion = MotionFilter.MOVING).map { it.id })
        assertTrue(DiscoverRules.isId(PACK))
        assertFalse(DiscoverRules.isId("warm"))
        assertFalse(DiscoverRules.isId("$PACK,$OTHER"))
    }

    @Test fun creditShowsANameAndOnlyOpensWebLinks() {
        fun credit(vararg pairs: Pair<String, String?>) = SourceCredit.from(buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } })
        assertEquals(SourceCredit("Pinterest", "https://www.pinterest.com/pin/1"), credit("site" to "Pinterest", "url" to "https://www.pinterest.com/pin/1"))
        assertEquals(SourceCredit("Asha · Imgflip", null), credit("author" to "Asha", "site" to "Imgflip"))
        assertEquals(SourceCredit("Pinterest", null), credit("site" to "pinterest"), "a bare site word reads as a name")
        assertEquals(SourceCredit("Pinterest", "https://example.org/pin", "StickerDock · Film Reactions"),
            credit("site" to "pinterest", "url" to "https://example.org/pin", "editorial_channel" to "StickerDock · Film Reactions"))
        assertEquals(SourceCredit("example.org", "https://example.org/a?b=1"), credit("url" to "https://example.org/a?b=1"), "no site: the link's host is the name")
        assertEquals(SourceCredit("Site", null), credit("site" to "Site", "url" to "javascript:alert(1)"), "only http(s) links are ever opened")
        assertEquals(SourceCredit("Site", null), credit("site" to "Site", "url" to "intent://evil#Intent;end"))
        assertNull(credit("site" to "  ", "url" to null))
        assertNull(SourceCredit.from(null))
        assertNull(SourceCredit.from(JsonObject(mapOf("site" to JsonArray(emptyList())))), "a credit of the wrong shape is no credit")
    }

    // ------------------------------------------------------------------------------------------- the fake backend

    private data class Call(val path: String, val params: Map<String, String>, val body: JsonObject?)

    private val calls = mutableListOf<Call>()
    private fun callsTo(path: String) = calls.filter { it.path == path }

    private val notFound = HttpStatusCode.NotFound to """{"code":"PGRST202","message":"Could not find the function"}"""

    /** A search client on a fake PostgREST: [answer] maps each request to a status and a JSON body. */
    private fun search(answer: (Call) -> Pair<HttpStatusCode, String>) = DiscoverSearch(fakeClient(answer))

    /** A Discover client on a fake PostgREST: [answer] maps each request to a status and a JSON body. */
    private fun fakeClient(answer: (Call) -> Pair<HttpStatusCode, String>): DiscoverClient {
        val engine = MockEngine { request ->
            val text = request.body.toByteArray().decodeToString()
            val call = Call(request.url.encodedPath.substringAfter("/rest/v1/"),
                request.url.parameters.entries().associate { it.key to it.value.first() },
                text.takeIf { it.isNotBlank() }?.let { Json.parseToJsonElement(it).jsonObject })
            calls += call
            val (status, body) = answer(call)
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        // The same JSON settings as the app's client (explicitNulls = false must not drop the null arguments).
        val http = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) } }
        return DiscoverClient.withHttp("https://feed.test", http)
    }

    private fun sticker(id: String, kind: String = "static", rating: String = "general", category: String? = null, sha: String? = null) =
        """{"id":"$id","kind":"$kind","rating":"$rating","category":${category?.let { "\"$it\"" }},"file_path":"$id.webp","sha256":${sha?.let { "\"$it\"" }}}"""

    private fun pack(id: String, kind: String = "static", rating: String = "general", category: String? = null) =
        """{"id":"$id","title":"Pack $id","kind":"$kind","rating":"$rating","category":${category?.let { "\"$it\"" }},"sticker_count":3}"""

    private fun rows(vararg items: String) = HttpStatusCode.OK to items.joinToString(",", "[", "]")

    // --------------------------------------------------------------------------------------------------- trending

    @Test fun aUseIsOneAnonymousCountAndAFailedCountNeverReachesThePerson() = runBlocking {
        val client = fakeClient { HttpStatusCode.NoContent to "" }
        client.countUse("s1", UseKind.SAVE)
        client.countUse("s2", UseKind.WHATSAPP)
        client.countUse("s3", UseKind.SHARE)
        assertEquals(listOf("rpc/count_sticker_use"), calls.map { it.path }.distinct())
        assertEquals(listOf("s1" to "save", "s2" to "whatsapp", "s3" to "share"),
            calls.map { it.body!!["p_sticker"]!!.jsonPrimitive.content to it.body!!["p_kind"]!!.jsonPrimitive.content })
        assertEquals(setOf("p_sticker", "p_kind"), calls.first().body!!.keys)   // nothing else leaves the phone
        // A refusing server, no network or no Discover at all: no error reaches the person.
        fakeClient { HttpStatusCode.InternalServerError to """{"message":"down"}""" }.countUse("s4", UseKind.SAVE)
        DiscoverClient.withHttp("https://feed.test", HttpClient(MockEngine { throw java.io.IOException("offline") }))
            .countUse("s5", UseKind.SHARE)
        DiscoverClient.create("", "").countUse("s6", UseKind.SAVE)
        assertEquals(4, calls.size)
    }

    // ----------------------------------------------------------------------------------------------------- search

    @Test fun searchSendsEveryArgumentByNameToTheNewFunction() = runBlocking {
        val s = search { rows(sticker("a", kind = "animated", category = "office")) }
        val found = s.searchStickers("  office   drama ", includeAdult = false, category = "office", motion = MotionFilter.MOVING, offset = 60, limit = 30)
        assertEquals(listOf("a"), found.map { it.id })
        val call = calls.single()
        assertEquals("rpc/search_stickers_v2", call.path)
        assertEquals(buildJsonObject {
            put("q", "office drama"); put("include_adult", false); put("p_category", "office"); put("p_kind", "animated")
            put("max_rows", 30); put("p_offset", 60)
        }, call.body)

        calls.clear()
        s.searchStickers("lol", includeAdult = true)
        val open = calls.single().body!!
        assertEquals(JsonNull, open["p_category"], "no category is sent as null, not left out")
        assertEquals(JsonNull, open["p_kind"])
        assertEquals(JsonPrimitive(true), open["include_adult"])
        assertEquals(setOf("q", "include_adult", "p_category", "p_kind", "max_rows", "p_offset"), open.keys)
    }

    @Test fun aBlankSearchIsNeverSent() = runBlocking {
        val s = search { rows() }
        assertEquals(emptyList(), s.searchStickers("   ", includeAdult = true))
        assertEquals(emptyList(), s.searchPacks("\n", includeAdult = true))
        assertTrue(calls.isEmpty())
    }

    @Test fun searchFallsBackWhenTheFunctionIsMissingAndStopsAskingForIt() = runBlocking {
        val s = search { call ->
            when (call.path) {
                "rpc/search_stickers" -> rows(
                    sticker("s1", category = "office"), sticker("s2", kind = "animated", category = "office"),
                    sticker("s3", category = "memes"), sticker("s4", category = "office", rating = "adult"),
                    sticker("s5", category = "office"), sticker("s6", category = "office"))
                else -> notFound
            }
        }
        assertTrue(s.available(DiscoverSearch.RPC_SEARCH))
        // The older function can't filter: category and Still are applied here, and 18+ stays out.
        val found = s.searchStickers("office", includeAdult = false, category = "office", motion = MotionFilter.STILL)
        assertEquals(listOf("s1", "s5", "s6"), found.map { it.id })
        val old = callsTo("rpc/search_stickers").single().body!!
        assertEquals(buildJsonObject { put("q", "office"); put("include_adult", false); put("max_rows", 200) }, old,
            "a filtered fallback asks for all the rows the old function gives, so filtering has something to work on")
        assertFalse(s.available(DiscoverSearch.RPC_SEARCH))

        // Paging runs over the filtered rows.
        assertEquals(listOf("s5", "s6"), s.searchStickers("office", false, "office", MotionFilter.STILL, offset = 1, limit = 2).map { it.id })
        // Unfiltered, the fallback asks only for what the page needs.
        s.searchStickers("office", includeAdult = false, offset = 60, limit = 60)
        assertEquals(JsonPrimitive(120), callsTo("rpc/search_stickers").last().body!!["max_rows"])
        assertEquals(1, callsTo("rpc/search_stickers_v2").size, "a missing function is asked for once a session, not on every keystroke")
    }

    @Test fun otherFailuresFallBackAndRetireTheFunctionAfterThreeInARow() = runBlocking {
        var broken = true
        val s = search { call ->
            when (call.path) {
                "rpc/search_stickers_v2" -> if (broken) HttpStatusCode.InternalServerError to """{"message":"boom"}""" else rows(sticker("new"))
                "rpc/search_stickers" -> rows(sticker("old"))
                else -> notFound
            }
        }
        assertEquals(listOf("old"), s.searchStickers("a", false).map { it.id })
        assertEquals(listOf("old"), s.searchStickers("a", false).map { it.id })
        assertTrue(s.available(DiscoverSearch.RPC_SEARCH), "two failures are not yet a verdict")
        broken = false
        assertEquals(listOf("new"), s.searchStickers("a", false).map { it.id }, "a success clears the count")
        broken = true
        repeat(3) { assertEquals(listOf("old"), s.searchStickers("a", false).map { it.id }) }
        assertFalse(s.available(DiscoverSearch.RPC_SEARCH))
        broken = false
        assertEquals(listOf("old"), s.searchStickers("a", false).map { it.id })
        assertEquals(6, callsTo("rpc/search_stickers_v2").size)
    }

    @Test fun aBodyThatIsNotAListFallsBackToo() = runBlocking {
        val s = search { call -> if (call.path == "rpc/search_stickers") rows(sticker("old")) else HttpStatusCode.OK to """{"oops":true}""" }
        assertEquals(listOf("old"), s.searchStickers("a", false).map { it.id })
    }

    @Test fun adultRowsNeverAppearWithEighteenPlusOffWhateverTheBackendReturns() = runBlocking {
        val leaky = arrayOf(sticker("ok"), sticker("x", rating = "adult"))
        val leakyPacks = arrayOf(pack(PACK), pack(OTHER, rating = "adult"))
        val s = search { call ->
            when (call.path) {
                "discover_packs", "rpc/search_packs", "rpc/related_packs" -> rows(*leakyPacks)
                "rpc/pack_previews" -> notFound
                else -> rows(*leaky)
            }
        }
        val one = RemoteSticker(STICKER, filePath = "s.webp", category = "dark")
        assertEquals(listOf("ok"), s.searchStickers("a", includeAdult = false).map { it.id })
        assertEquals(listOf("ok"), s.feed(includeAdult = false).map { it.id })
        assertEquals(listOf("ok"), s.relatedStickers(one, includeAdult = false).map { it.id })
        assertEquals(listOf(PACK), s.packs(includeAdult = false).map { it.id })
        assertEquals(listOf(PACK), s.searchPacks("a", includeAdult = false).map { it.id })
        assertEquals(listOf(PACK), s.relatedPacks(RemotePack("zz", "Z"), includeAdult = false).map { it.id })
        assertEquals(listOf("ok", "x"), s.searchStickers("a", includeAdult = true).map { it.id }, "opted in, they do")
        // And every call says so to the backend: include_adult in a function's arguments, a rating filter on a list.
        val off = calls.dropLast(1)
        assertTrue(off.filter { it.path.startsWith("rpc/") }.all { it.body!!["include_adult"] == JsonPrimitive(false) })
        assertTrue(off.filter { !it.path.startsWith("rpc/") }.all { it.params["rating"] == "eq.general" })
    }

    @Test fun packSearchUsesTheNewFunctionThenTheTitleMatch() = runBlocking {
        val s = search { call ->
            when (call.path) {
                "rpc/search_packs" -> rows(pack(PACK, category = "office"))
                "discover_packs" -> rows(pack(OTHER))
                else -> notFound
            }
        }
        assertEquals(listOf(PACK), s.searchPacks("office!", includeAdult = false, category = "office", motion = MotionFilter.STILL, limit = 40).map { it.id })
        assertEquals(buildJsonObject {
            put("q", "office!"); put("include_adult", false); put("p_category", "office"); put("p_kind", "static"); put("max_rows", 40)
        }, calls.single().body)
    }

    @Test fun packSearchFallsBackToTheTitleMatchAndSymbolsFindNothing() = runBlocking {
        val s = search { call -> if (call.path == "discover_packs") rows(pack(OTHER, kind = "animated")) else notFound }
        assertEquals(listOf(OTHER), s.searchPacks("Office, 100%", includeAdult = false, category = "office", motion = MotionFilter.MOVING).map { it.id })
        val list = callsTo("discover_packs").single().params
        assertEquals("ilike.*Office 100*", list["title"], "the user's wildcard and list characters never reach the filter")
        assertEquals("eq.animated", list["kind"])
        assertEquals("eq.office", list["category"])
        assertEquals("eq.general", list["rating"])
        // Only emoji: an empty title filter would match every pack, so nothing is asked and nothing is found.
        calls.clear()
        assertEquals(emptyList(), s.searchPacks("😂😂", includeAdult = true))
        assertTrue(calls.isEmpty(), "the missing function is remembered and no list is fetched")
    }

    // ------------------------------------------------------------------------------------------------ the filter

    @Test fun feedAndPacksSendStillOrMovingAsAKindFilter() = runBlocking {
        val s = search { rows() }
        s.feed(includeAdult = true, category = "memes", motion = MotionFilter.MOVING, offset = 60, limit = 30)
        s.feed(includeAdult = false)
        s.packs(includeAdult = true, motion = MotionFilter.STILL, offset = 20, limit = 20)
        s.packs(includeAdult = false, category = "office")
        val (moving, all, still, office) = calls.map { it.params }
        assertEquals("discover_stickers", calls[0].path)
        // Best first (the worker's rank plus freshness), then newest; id keeps pages from overlapping.
        assertEquals(mapOf("select" to "*", "order" to "feed_score.desc,published_at.desc,id.desc", "limit" to "30", "offset" to "60",
            "category" to "eq.memes", "kind" to "eq.animated"), moving)
        assertFalse("kind" in all, "All sends no kind filter")
        assertEquals("eq.general", all["rating"])
        assertEquals("discover_packs", calls[2].path)
        assertEquals("eq.static", still["kind"])
        assertEquals("20", still["offset"])
        assertFalse("rating" in still)
        assertEquals(mapOf("select" to "*", "order" to "updated_at.desc", "limit" to "20", "rating" to "eq.general",
            "category" to "eq.office"), office)
    }

    @Test fun aListThatFailsThrowsSoTheScreenCanOfferRetry() = runBlocking {
        val s = search { HttpStatusCode.ServiceUnavailable to """{"message":"down"}""" }
        assertTrue(runCatching { s.feed(includeAdult = false) }.isFailure)
        assertTrue(runCatching { s.packs(includeAdult = false) }.isFailure)
        // Search with both the new and the old function down fails too, instead of showing "nothing found".
        assertTrue(runCatching { s.searchStickers("a", includeAdult = false) }.isFailure)
    }

    // ----------------------------------------------------------------------------------------------- more like this

    @Test fun relatedPacksUseTheFunctionAndNeverIncludeThePackItself() = runBlocking {
        val s = search { call -> if (call.path == "rpc/related_packs") rows(pack(PACK), pack(OTHER)) else notFound }
        val found = s.relatedPacks(RemotePack(PACK, "Office", category = "office"), includeAdult = true, limit = 6)
        assertEquals(listOf(OTHER), found.map { it.id })
        assertEquals(buildJsonObject { put("p_pack", PACK); put("include_adult", true); put("max_rows", 6) }, calls.single().body)
    }

    @Test fun relatedPacksFallBackToTheSameCategory() = runBlocking {
        val s = search { call -> if (call.path == "discover_packs") rows(pack(PACK, category = "office"), pack(OTHER, category = "office")) else notFound }
        val found = s.relatedPacks(RemotePack(PACK, "Office", category = "office"), includeAdult = false, limit = 6)
        assertEquals(listOf(OTHER), found.map { it.id })
        val list = callsTo("discover_packs").single().params
        assertEquals("eq.office", list["category"])
        assertEquals("eq.general", list["rating"])
        assertEquals("7", list["limit"], "one extra row, because the pack itself is in its own category")
        // An id that is not a UUID (a test pack, a mangled link) goes straight to the fallback without a bad request.
        calls.clear()
        val live = search { call -> if (call.path == "discover_packs") rows(pack(OTHER)) else HttpStatusCode.BadRequest to """{"message":"invalid uuid"}""" }
        assertEquals(listOf(OTHER), live.relatedPacks(RemotePack("warm", "Warm"), includeAdult = false).map { it.id })
        assertEquals(listOf("discover_packs"), calls.map { it.path })
        assertTrue(live.available(DiscoverSearch.RPC_RELATED_PACKS))
    }

    @Test fun relatedStickersUseTheFunctionThenTheCategoryAndSkipCopies() = runBlocking {
        val one = RemoteSticker(STICKER, filePath = "s.webp", category = "office", sha256 = "same")
        var live = true
        val s = search { call ->
            when {
                call.path == "rpc/related_stickers" && live -> rows(sticker(STICKER), sticker("copy", sha = "same"), sticker("r1"), sticker("r2"))
                call.path == "discover_stickers" -> rows(sticker(STICKER, category = "office"), sticker("f1", category = "office"))
                else -> notFound
            }
        }
        assertEquals(listOf("r1", "r2"), s.relatedStickers(one, includeAdult = true, limit = 30).map { it.id })
        assertEquals(buildJsonObject { put("p_sticker", STICKER); put("include_adult", true); put("max_rows", 30) }, calls.single().body)
        assertEquals(listOf("r1"), s.relatedStickers(one, includeAdult = true, limit = 1).map { it.id })

        live = false
        calls.clear()
        assertEquals(listOf("f1"), s.relatedStickers(one, includeAdult = false, limit = 30).map { it.id })
        val list = callsTo("discover_stickers").single().params
        assertEquals("eq.office", list["category"])
        assertEquals("eq.general", list["rating"])
        assertEquals("31", list["limit"])
    }

    @Test fun relatedFallsBackToTheCategoryWhenTheFunctionKnowsNothingRelated() = runBlocking {
        // The function is there and answers: with no rows, or with nothing but the item itself and a copy of it.
        val one = RemoteSticker(STICKER, filePath = "s.webp", category = "office", sha256 = "same")
        val s = search { call ->
            when (call.path) {
                "rpc/related_packs" -> rows()
                "rpc/related_stickers" -> rows(sticker(STICKER), sticker("copy", sha = "same"))
                "discover_packs" -> rows(pack(PACK, category = "office"), pack(OTHER, category = "office"), pack("x", rating = "adult"))
                "discover_stickers" -> rows(sticker(STICKER, category = "office"), sticker("f1", category = "office"), sticker("x", rating = "adult"))
                else -> notFound
            }
        }
        assertEquals(listOf(OTHER), s.relatedPacks(RemotePack(PACK, "Office", category = "office"), includeAdult = false).map { it.id })
        assertEquals(listOf("rpc/related_packs", "discover_packs"), calls.map { it.path })
        assertEquals("eq.office", calls.last().params["category"])
        assertEquals("eq.general", calls.last().params["rating"], "the stand-in list keeps 18+ out as well")
        calls.clear()
        assertEquals(listOf("f1"), s.relatedStickers(one, includeAdult = false).map { it.id })
        assertEquals(listOf("rpc/related_stickers", "discover_stickers"), calls.map { it.path })
        assertEquals("eq.general", calls.last().params["rating"])
        // An empty answer is an answer: the functions stay in use.
        assertTrue(s.available(DiscoverSearch.RPC_RELATED_PACKS) && s.available(DiscoverSearch.RPC_RELATED_STICKERS))
        calls.clear()
        s.relatedPacks(RemotePack(PACK, "Office", category = "office"), includeAdult = false)
        assertEquals("rpc/related_packs", calls.first().path)
    }

    @Test fun noAnswerAtAllFallsBackButNeverRetiresAFunction() = runBlocking {
        var offline = true
        val s = search { call ->
            when (call.path) {
                "rpc/search_stickers_v2" -> if (offline) throw java.io.IOException("no signal") else rows(sticker("new"))
                "rpc/search_stickers" -> rows(sticker("old"))
                else -> notFound
            }
        }
        // Far more misses than the three error answers that retire a function: a spell without signal is not a verdict.
        repeat(5) { assertEquals(listOf("old"), s.searchStickers("a", includeAdult = false).map { it.id }) }
        assertTrue(s.available(DiscoverSearch.RPC_SEARCH))
        assertEquals(5, callsTo("rpc/search_stickers_v2").size, "still asked every time")
        offline = false
        assertEquals(listOf("new"), s.searchStickers("a", includeAdult = false).map { it.id })
    }

    @Test fun packPreviewsComeInOneRequestInPackOrder() = runBlocking {
        val s = search { call ->
            // Positions are the pack's own and can have gaps.
            if (call.path == "rpc/pack_previews") HttpStatusCode.OK to """[
                {"pack_id":"$PACK","file_path":"b.webp","position":7},{"pack_id":"$PACK","file_path":"a.webp","position":2},
                {"pack_id":"$OTHER","file_path":"z.webp","position":1},{"pack_id":"$PACK","file_path":"c.webp","position":40}]"""
            else notFound
        }
        val previews = s.packPreviews(listOf(PACK, OTHER, "warm", PACK), includeAdult = false, perPack = 2)!!
        assertEquals(mapOf(PACK to listOf("a.webp", "b.webp"), OTHER to listOf("z.webp")), previews)
        assertEquals(listOf(PACK, OTHER), previews.keys.toList(), "packs stay in the order they were asked for")
        val body = calls.single().body!!
        assertEquals(JsonArray(listOf(JsonPrimitive(PACK), JsonPrimitive(OTHER))), body["p_packs"], "only real ids, each once")
        assertEquals(JsonPrimitive(2), body["per_pack"])
        assertEquals(JsonPrimitive(false), body["include_adult"], "the 18+ setting goes with every call")
        assertEquals(setOf("p_packs", "per_pack", "include_adult"), body.keys)
        calls.clear()
        s.packPreviews(listOf(PACK), includeAdult = true)
        assertEquals(JsonPrimitive(true), calls.single().body!!["include_adult"])
        assertEquals(JsonPrimitive(5), calls.single().body!!["per_pack"])
        // Nothing to ask for is not a request.
        calls.clear()
        assertEquals(emptyMap(), s.packPreviews(listOf("warm"), includeAdult = false))
        assertTrue(calls.isEmpty())
    }

    @Test fun packPreviewsAskForALongListInPartsOfSixty() = runBlocking {
        val ids = (1..61).map { "00000000-0000-4000-8000-%012d".format(it) }
        val s = search { call ->
            val asked = (call.body!!["p_packs"] as JsonArray).map { (it as JsonPrimitive).content }
            HttpStatusCode.OK to asked.joinToString(",", "[", "]") { """{"pack_id":"$it","file_path":"${it.takeLast(2)}.webp","position":1}""" }
        }
        val previews = s.packPreviews(ids, includeAdult = false)!!
        assertEquals(listOf(60, 1), calls.map { (it.body!!["p_packs"] as JsonArray).size }, "the function reads sixty ids a call")
        assertEquals(ids, previews.keys.toList())
        assertEquals(listOf("61.webp"), previews[ids.last()])
    }

    @Test fun packPreviewsAreNullWhenTheFunctionIsMissingSoRowsKeepTheirOldThumbnails() = runBlocking {
        val s = search { notFound }
        assertNull(s.packPreviews(listOf(PACK), includeAdult = false))
        assertNull(s.packPreviews(listOf(PACK), includeAdult = true))
        assertNull(s.packPreviews(listOf("warm"), includeAdult = false))
        assertEquals(1, calls.size)
    }

    @Test fun oneStickerIsFetchedById() = runBlocking {
        val s = search { call -> if (call.params["id"] == "eq.$STICKER") rows(sticker(STICKER)) else rows() }
        assertEquals(STICKER, s.sticker(STICKER)?.id)
        assertNull(s.sticker(OTHER))
    }

    @Test fun rankingsAskForAWindowDropAdultRowsAndAreEmptyWithoutTheFunctions() = runBlocking {
        val s = search { call ->
            when (call.path) {
                "rpc/top_stickers" -> rows(sticker("first"), sticker("spicy", rating = "adult"), sticker("second"))
                else -> notFound
            }
        }
        assertEquals(listOf("first", "second"), s.topStickers(7, includeAdult = false).map { it.id })
        val body = callsTo("rpc/top_stickers").single().body!!
        assertEquals(JsonPrimitive(7), body["p_days"])
        assertEquals(JsonPrimitive(false), body["include_adult"])
        assertEquals(3, s.topStickers(30, includeAdult = true).size)
        // An older backend: nothing is shown, and it is not asked twice.
        assertEquals(emptyList(), s.topPacks(7, includeAdult = false))
        assertEquals(emptyList(), s.topPacks(30, includeAdult = false))
        assertEquals(1, callsTo("rpc/top_packs").size)
    }

    private companion object {
        const val PACK = "11111111-1111-4111-8111-111111111111"
        const val OTHER = "22222222-2222-4222-8222-222222222222"
        const val STICKER = "33333333-3333-4333-8333-333333333333"
    }
}
