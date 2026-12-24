package app.stickerdock

import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SourceCredit
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The app against `contracts/`, which is all it knows about the platform. The platform's own tests hold the other side. */
class ContractTest {
    /** The repository: the first folder above this one that holds `contracts/`. */
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "contracts/catalogue.json").isFile }

    private fun contract(name: String) = Json.parseToJsonElement(File(root, "contracts/$name.json").readText()).jsonObject
    private fun JsonObject.part(name: String) = getValue(name).jsonObject

    @Test fun theAppReadsTheSampleCatalogue() = runBlocking {
        val sample = contract("catalogue.sample")
        val http = HttpClient(MockEngine { request ->
            val rows = if (request.url.encodedPath.endsWith("discover_packs")) "packs" else "stickers"
            respond(sample.getValue(rows).toString(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) } }
        val client = DiscoverClient.withHttp("https://feed.test", http)

        val stickers = client.feed(includeAdult = true)
        assertEquals(sample.getValue("stickers").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content }, stickers.map { it.id })
        assertTrue(stickers.any { it.adult } && stickers.any { it.animated } && stickers.any { it.film != null })
        // Whoever made a picture is named wherever the platform names them.
        assertEquals("A. Photographer · Wikimedia", assertNotNull(SourceCredit.from(stickers[2].credit)).name)
        assertEquals(3, client.packs(includeAdult = false).single().stickerCount)
    }

    @Test fun theAppExpectsNoFieldTheContractDoesNotHave() {
        val views = contract("catalogue").part("views")
        fun check(descriptor: SerialDescriptor, view: String) =
            assertEquals(emptySet(), descriptor.elementNames.toSet() - views.part(view).keys, "$view lacks these")
        check(RemoteSticker.serializer().descriptor, "discover_stickers")
        check(RemotePack.serializer().descriptor, "discover_packs")
    }

    @Test fun theAppCallsOnlyWhatTheContractsName() {
        val named = contract("catalogue").part("functions").keys + contract("account").part("actions").keys
        val views = contract("catalogue").part("views").keys
        val calls = Regex("""rpc/([a-z0-9_]+)|\brpc(?:<\w+>)?\((?:session, )?"([a-z0-9_]+)"|rest/v1/(?!rpc)([a-z0-9_]+)|const val RPC_\w+ = "([a-z0-9_]+)"""")
        val used = File(root, "app/shared/src/commonMain").walk().filter { it.extension == "kt" }
            .flatMap { file -> calls.findAll(file.readText()).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } } }.toSet()
        assertTrue(used.size >= 20, "the search for calls found only $used")
        assertEquals(emptySet(), used - named - views, "not in a contract")
    }
}
