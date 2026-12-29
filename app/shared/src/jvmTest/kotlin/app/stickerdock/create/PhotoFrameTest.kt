package app.stickerdock.create

import app.stickerdock.core.StickerRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PhotoFrameTest {
    @Test fun templatesUseOriginalFramesWithoutReplacingTypedCaptions() {
        val framed = Look.ALL.filter { it.frame != PhotoFrame.NONE }
        assertEquals(10, framed.size)
        for (template in framed) {
            val applied = template.applyTo(CreateRecipe(caption = "My caption"))
            assertEquals("My caption", applied.caption)
            assertEquals(template.frame, applied.frame)
            assertTrue(template.matches(applied))
        }
    }

    @Test fun frameStaysInsideTheStickerAndPhotoCoversOpeningWhenMoved() {
        for (atTop in listOf(false, true)) {
            val recipe = CreateRecipe(caption = "Hello", captionScale = 1.6f, captionAtTop = atTop)
            val opening = PhotoFramePlacement.opening(StickerPlacement.fitBox(recipe, false).centerY, StickerPlacement.captionSpace(recipe))
            val safe = StickerPlacement.SAFE
            assertTrue(opening.left - 4 >= safe.left && opening.right + 4 <= safe.right)
            assertTrue(opening.top - 4 >= safe.top && opening.bottom + 4 <= safe.bottom)
            assertEquals(StickerRules.PIXELS / 2f, opening.centerX)
            for ((width, height) in listOf(514 to 1000, 1000 to 514, 307 to 307)) {
                val photo = PhotoFramePlacement.photo(opening, width, height, .5f, .5f, -.5f)
                assertTrue(photo.left <= opening.left + .02f && photo.top <= opening.top + .02f)
                assertTrue(photo.right >= opening.right - .02f && photo.bottom >= opening.bottom - .02f)
            }
        }
    }
}
