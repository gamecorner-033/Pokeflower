package com.pokedaisy.app.companion.data

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SAVE GAME's code in the real carts: every Western GBA one, and Red / Blue / Yellow's SaveGameData. */
class GameSaveTest {
    private val kind = activeGame
    private val code = romGameCode
    @After fun back() { activeGame = kind; romGameCode = code }

    @Test
    fun `every retail GBA cart but the Japanese has its save where it's looked for`() {
        var seen = 0
        // A debug build's code sits elsewhere: it has none, which is right.
        for (f in retailRomFiles().filter { "Debug" !in it.name }) {
            val rom = RomFileReader.load(f.path) ?: continue
            val game = rom.readCoreMemory(0x080000ACL, 4).decodeToString()
            if (game.take(3) !in setOf("AXV", "AXP", "BPE", "BPR", "BPG")) continue
            val fns = fieldItemsFor(game, rom.readCoreMemory(0x080000BCL, 1)[0].toInt()) ?: continue
            activeGame = if (game.startsWith("BPR") || game.startsWith("BPG")) GameKind.FIRERED else GameKind.EMERALD
            romGameCode = game
            assertEquals(f.name, game[3] != 'J', gen3GameSave(game, fns, rom::readCoreMemory) != null)
            seen++
        }
        println("GameSaveTest: $seen GBA carts")
    }

    @Test
    fun `Gen 1's SaveGameData is found once in its bank`() {
        val want = mapOf("Red" to (GB_FIELD_RED_BLUE to 0x7848), "Blue" to (GB_FIELD_RED_BLUE to 0x7848), "Yellow" to (GB_FIELD_YELLOW to 0x7B91))
        var seen = 0
        for (f in File(RETAIL_ROM_DIR).resolveSibling("gbc").walk().filter { it.isFile && it.name.startsWith("Pokemon - ") }) {
            val (field, at) = want.entries.firstOrNull { "Pokemon - ${it.key} Version" in f.name && "USA" in f.name }?.value ?: continue
            val bytes = f.readBytes()
            val rom = { off: Long, len: Int -> bytes.copyOfRange(off.toInt(), off.toInt() + len) }
            val box = field.pcBox as Gen1BoxCalls
            assertTrue(f.name, box.codeMatches(rom))
            assertEquals(f.name, at, box.saveGameData(rom))
            seen++
        }
        println("GameSaveTest: $seen Game Boy carts")
    }

    @Test
    fun `no save where the games' START menu has none`() {
        assertTrue(gen3NoSaveMap(true, 1, 63) && gen3NoSaveMap(true, 0, 4) && gen3NoSaveMap(false, 26, 0) && gen3NoSaveMap(false, 25, 24))
        assertTrue(!gen3NoSaveMap(true, 3, 0) && !gen3NoSaveMap(false, 0, 9) && !gen3NoSaveMap(false, 25, 28))
    }
}
