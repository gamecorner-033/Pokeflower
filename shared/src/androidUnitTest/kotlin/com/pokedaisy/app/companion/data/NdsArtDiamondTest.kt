package com.pokedaisy.app.companion.data

import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Diamond's and Pearl's DEX, Town Map and move records rebuilt from the player's own carts (NdsArt), Platinum's beside them
 * where the two games share a drawing. Pictures go to build/nds-art/ to look at. Skips without the ROMs.
 */
class NdsArtDiamondTest {
    private val nds = File(File(RETAIL_ROM_DIR).parentFile, "nds")
    private val dirs = ArrayList<File>()

    @After fun tearDown() { dirs.forEach { it.deleteRecursively() } }

    private fun extract(name: String, into: File? = null): File {
        val rom = File(nds, name)
        assumeTrue("no $rom", rom.isFile)
        val dir = into ?: kotlin.io.path.createTempDirectory("nds-art").toFile().also { dirs += it }
        assertTrue(NdsArt.extractTo(rom.toOkioPath(), dir.toOkioPath()))
        return dir
    }

    private fun sha(f: File) = MessageDigest.getInstance("SHA-1").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun `the DEX's pages, Sinnoh order, pictures and moves, a set a version`() {
        val dir = extract("Pokemon - Diamond Version (USA) (Rev 5).nds")
        extract("Pokemon - Pearl Version (USA) (Rev 5).nds", into = dir)   // both share one rom-art folder on a device
        val rows = File(dir, NdsArt.DIAMOND_DEX).readLines()
        val pearlRows = File(dir, NdsArt.PEARL_DEX).readLines()
        assertTrue("${rows.size}", rows.size >= 493)
        val bulbasaur = rows.first().split('\t')
        assertEquals(listOf("7", "69"), bulbasaur.subList(3, 5))
        assertEquals(listOf("45", "49", "49", "65", "65", "45"), bulbasaur.subList(5, 11))
        assertEquals("Overgrow", bulbasaur[17])
        val pages = Gen4Dex.parse(rows)
        val pearl = Gen4Dex.parse(pearlRows)
        assertEquals("Seed", pages.entries[1]?.category)
        assertEquals(151, pages.regional.size)
        assertEquals(listOf(387, 388, 389, 390), pages.regional.take(4))
        assertEquals(listOf(EvoLink(387, 388, listOf(EvoReq.Level(18)))), pages.evolutions[387])
        assertEquals(LevelMove(1, 33), pages.levelUp[387]?.first())
        // Each version's own words, the same numbers.
        val texts = (0 until 493).count { rows[it].split('\t')[2] != pearlRows[it].split('\t')[2] }
        println("DP descriptions that differ: $texts")
        assertTrue(texts > 100)     // the others read the same in both
        assertEquals(pages.regional.toList(), pearl.regional.toList())
        val out = File("build/nds-art").apply { mkdirs() }
        for (species in listOf(1, 387, 483, 484, 493)) {
            val f = File(dir, "${NdsArt.DIAMOND_FRONT}/$species.png")
            assertTrue("$f", f.isFile)
            f.copyTo(File(out, "dp-front-$species.png"), true)
        }
        assertTrue(File(dir, "${NdsArt.DIAMOND_FRONT}").list()!!.size >= 493)
        assertTrue(File(dir, DsMoveStats.DIAMOND).isFile)
    }

    @Test
    fun `the Town Map is Platinum's picture, with its own heads`() {
        val dir = extract("Pokemon - Platinum Version (USA) (Rev 1).nds")
        val platinum = File(dir, "regionmap/${NdsArt.PLATINUM_MAP}.png")
        val before = sha(platinum)
        extract("Pokemon - Diamond Version (USA) (Rev 5).nds", into = dir)
        assertEquals("the same drawing from either cart", before, sha(platinum))
        val out = File("build/nds-art").apply { mkdirs() }
        for (m in townMapMarksDiamond) for (v in listOf(0, 1 + m.palette)) {
            assertTrue(File(dir, "regionmap/${NdsArt.platinumBlock(m.shape, v)}.png").isFile)
        }
        val heads = listOf(NdsArt.DIAMOND_HEAD_M, NdsArt.DIAMOND_HEAD_F)
        for (n in heads) File(dir, "regionmap/$n.png").copyTo(File(out, "$n.png"), true)
        assertNotEquals(sha(File(dir, "regionmap/${NdsArt.PLATINUM_HEAD_M}.png")), sha(File(dir, "regionmap/${heads[0]}.png")))
        platinum.copyTo(File(out, "platinum_sinnoh.png"), true)
    }
}
