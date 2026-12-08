package app.stickerdock.android.create

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LooksTest {
    private val mine = CreateRecipe(caption = "Aaj mood nahi hai", zoom = 1.4f, offsetX = 0.1f, offsetY = -0.05f, captionScale = 1.2f)

    @Test fun aLookChangesTheStyleAndKeepsWhatTheUserMade() {
        Look.ALL.forEach { look ->
            val styled = look.applyTo(mine)
            assertEquals(look.name, mine.caption, styled.caption)
            assertEquals(look.name, listOf(1.4f, 0.1f, -0.05f, 1.2f), listOf(styled.zoom, styled.offsetX, styled.offsetY, styled.captionScale))
            assertTrue(look.name, look.matches(styled))
        }
    }

    @Test fun exactlyOneLookIsChosenAtATime() {
        Look.ALL.forEach { look ->
            val styled = look.applyTo(mine)
            assertEquals(look.name, listOf(look.name), Look.ALL.filter { it.matches(styled) }.map { it.name })
        }
        assertEquals("a new sticker starts on Classic", listOf("Classic"), Look.ALL.filter { it.matches(CreateRecipe()) }.map { it.name })
    }

    @Test fun theSampleLineFillsOnlyAnEmptyCaption() {
        val love = Look.ALL.single { it.name == "Love" }
        assertEquals("Pyaar ho gaya", love.applyTo(CreateRecipe()).caption)
        assertEquals("Aaj mood nahi hai", love.applyTo(mine).caption)
        assertEquals("", Look.ALL.single { it.name == "Classic" }.applyTo(CreateRecipe()).caption)
    }

    @Test fun aTextStickerStaysATextSticker() {
        val text = CreateRecipe(textOnly = true)
        assertTrue(Look.ALL.all { it.applyTo(text).textOnly })
    }
}
