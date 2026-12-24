package app.stickerdock.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** A look into a Lottie drawing before Skia's player gets it: that one leaves out what it can't draw without a word. */
object LottieJson {
    const val MAX_BYTES = 6_000_000
    private const val IMAGE_LAYER = 2
    private const val TEXT_LAYER = 5
    /** Real drawings nest about 20 deep; one made to nest without end could crash the player. */
    private const val MAX_DEPTH = 100

    /** Shapes only. A drawing with pictures or typed words inside would come out with holes, so it is refused. */
    fun drawable(json: String): Boolean {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return false
        val layers = root["layers"] as? JsonArray ?: return false
        val assets = (root["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        if ((layers + assets.flatMap { (it["layers"] as? JsonArray).orEmpty() }).any { layerType(it) == IMAGE_LAYER || layerType(it) == TEXT_LAYER }) return false
        return layers.isNotEmpty() && !tooDeep(root)
    }

    private fun layerType(layer: JsonElement) = ((layer as? JsonObject)?.get("ty") as? JsonPrimitive)?.intOrNull

    private fun tooDeep(root: JsonElement): Boolean {
        val open = ArrayDeque(listOf(root to 1))
        while (true) {
            val (element, depth) = open.removeLastOrNull() ?: return false
            if (depth > MAX_DEPTH) return true
            val inside: Collection<JsonElement> = when (element) {
                is JsonObject -> element.values
                is JsonArray -> element
                else -> continue
            }
            inside.forEach { if (it !is JsonPrimitive) open.addLast(it to depth + 1) }
        }
    }
}
