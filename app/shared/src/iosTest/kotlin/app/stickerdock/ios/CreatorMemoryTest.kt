package app.stickerdock.ios

import app.stickerdock.creator.CreatorSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CreatorMemoryTest {
    @Test fun theCreatorIsKnownAfterARestartUntilForgotten() {
        val folder = Dirs.freshTemp("creator-test")
        val memory = IosCreatorMemory(folder)
        assertNull(memory.keepsake)
        val session = CreatorSession("access", "anonymous:u1", "refresh")
        memory.save(session, null)
        assertNull(memory.name)
        memory.save(session, "maker_1")

        val later = IosCreatorMemory(folder)
        assertEquals("maker_1", later.name)
        assertEquals(assertNotNull(session.keepsake()), later.keepsake)
        later.clear()
        assertNull(later.keepsake)
        assertNull(IosCreatorMemory(folder).keepsake)

        Dirs.writeAtomically("$folder/account.json", "damaged".encodeToByteArray())
        assertNull(IosCreatorMemory(folder).keepsake)
    }
}
