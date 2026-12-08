package app.stickerdock

import app.stickerdock.core.FancyText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FancyTextTest {
    private fun style(name: String, text: String) = FancyText.styles.first { it.name == name }.convert(text)

    @Test fun lettersBecomeLookAlikes() {
        assertEquals("𝐇𝐢 𝟏", style("Bold", "Hi 1"))
        assertEquals("ℎ𝑒𝑦", style("Italic", "hey"), "italic h lives outside the block")
        assertEquals("ℂ𝕙𝕒𝕚 ℝ", style("Double", "Chai R"))
        assertEquals("ʜɪ", style("Small caps", "Hi"))
        assertEquals("Ⓗⓘ ①⓪", style("Circled", "Hi 10"))
        assertEquals("🅷🅸", style("Boxed", "hi"))
        assertEquals("ｈｉ！", style("Wide", "hi!"))
    }

    @Test fun whatHasNoLookAlikePassesThrough() {
        val text = "भाई 😂, ok?"
        FancyText.all(text).forEach { (name, out) ->
            assertTrue(out.contains("भाई") && out.contains("😂"), "$name kept the Hindi and the emoji: $out")
        }
    }

    @Test fun everyStyleChangesPlainLetters() {
        FancyText.all("Monday").forEach { (name, out) -> assertTrue(out != "Monday", "$name changed nothing") }
    }
}
