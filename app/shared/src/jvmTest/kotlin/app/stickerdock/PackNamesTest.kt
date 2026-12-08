package app.stickerdock

import app.stickerdock.library.PackNames
import kotlin.test.Test
import kotlin.test.assertEquals

class PackNamesTest {
    @Test fun stickerLyCodesAndMarksAreDropped() {
        assertEquals("angry", PackNames.clean("angry [ZBTPUA]"))
        assertEquals("hi", PackNames.clean("hi [c_13768290]"))
        assertEquals("My stickers", PackNames.clean("My stickers []"))
        assertEquals("Puneet Superstar", PackNames.clean("Puneet Superstar  [PHTHZF]"))
        assertEquals("🟡 Minions 🟡", PackNames.clean("🟡 Minions 🟡 [2Q9QGV]"))
        assertEquals("Liked stickers", PackNames.clean("likedPack_0 [c_likedSticker_1]"))
        assertEquals("WhatsApp sticker maker", PackNames.clean("‎WhatsApp sticker maker"))
        // Brackets that are part of the name stay.
        assertEquals("Memes [Hindi edition] 2", PackNames.clean("Memes [Hindi edition] 2"))
    }

    @Test fun spellingsShareAKey() {
        assertEquals(PackNames.key("My Stickers []"), PackNames.key("my stickers"))
    }
}

class FileLabelsTest {
    @Test fun whatsAppNamesAndHashesGiveNoLabel() {
        assertEquals("", app.stickerdock.library.FileLabels.fromFileName("STK-20241027-WA0003.webp"))
        assertEquals("", app.stickerdock.library.FileLabels.fromFileName("q1fXWrBG2Wi89JBO+oyEG2KvTDo+AnqIiMPFhlaoqO4=.webp"))
        assertEquals("", app.stickerdock.library.FileLabels.fromFileName("-22CVglEj54nrQjISJZGG3O0cuOHEcyY4uI1vyf3m+c=.webp"))
        assertEquals("", app.stickerdock.library.FileLabels.fromFileName("52be84ae-1b63-493b-8462-e2df2aef287f.webp"))
    }

    @Test fun realNamesStay() {
        assertEquals("arre yaar", app.stickerdock.library.FileLabels.fromFileName("arre_yaar.webp"))
        assertEquals("monday mood 2", app.stickerdock.library.FileLabels.fromFileName("monday mood 2.png"))
        assertEquals("", app.stickerdock.library.FileLabels.fromFileName("sticker01.webp"))
    }
}
