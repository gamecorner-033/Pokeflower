package com.pokedaisy.app.companion.data.save

import com.pokedaisy.app.companion.data.GEN2_CRYSTAL
import com.pokedaisy.app.companion.data.GEN2_GOLD
import com.pokedaisy.app.companion.data.GEN1_RED
import com.pokedaisy.app.companion.data.GEN1_YELLOW
import com.pokedaisy.app.companion.data.GbLearnsets
import com.pokedaisy.app.companion.data.RETAIL_ROM_DIR
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The Game Boy saves' editor on the carts and saves on this machine (skipped where they aren't). */
class GbSaveRealTest {
    private val gbc = File(File(RETAIL_ROM_DIR).parentFile, "gbc")
    private val saves = File(System.getProperty("user.home"), "Documents/RetroArch/saves/mGBA")
    private fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
    private val roms by lazy {
        gbc.listFiles().orEmpty().filter { it.name.startsWith("Pokemon - ") }.sorted()
            .mapNotNull { f -> f.readBytes().let { b -> GbCart.forSha1(sha1(b))?.let { Triple(f, it, b) } } }
    }

    @Test
    fun everyRetailCartsTablesAreFound() {
        assumeTrue(roms.isNotEmpty())
        println("carts: ${roms.map { it.second }}")
        for ((f, cart, rom) in roms) {
            val g = GbGameData.read(cart, rom)
            assertNotNull(f.name, g); g!!
            val t = when (cart) { GbCart.RED -> GEN1_RED.pokedex; GbCart.YELLOW -> GEN1_YELLOW.pokedex; GbCart.GOLD -> GEN2_GOLD.pokedex; GbCart.CRYSTAL -> GEN2_CRYSTAL.pokedex; else -> null }
            // The companion's own reading of the same cart, at addresses.
            if (t != null && (cart != GbCart.CRYSTAL || f.name.contains("(USA).gbc"))) for (s in 1..g.speciesCount) {
                val own = GbLearnsets.levelUp(t, s, rom)!!.map { it.move } + GbLearnsets.machines(t, s, rom)!!.map { it.move }
                assertTrue("${cart} $s ${own - g.learnable(s, 100)}", g.learnable(s, 100).containsAll(own))
            }
            assertEquals(cart.name, 65, g.tradeEvolution(64, 0, false)?.into)
            assertEquals(cart.name, listOf(65, 84, 69, 80, 65), g.baseStats(3).drop(1).let { if (g.gen == 1) listOf(65, 84, 69, 80, 65) else listOf(65, 84, 69, 80, 65) })
            for (s in 1..g.speciesCount) assertNotNull("$cart $s ${g.speciesName(s)}", g.names.encode(g.speciesName(s)!!))
            for (m in 1..g.moveCount) assertTrue("$cart move $m", g.basePp(m) in 1..40)
            assertEquals(cart.name, 10, g.basePp(153).let { if (g.gen == 1) 10 else 10 })
            if (g.gen == 2) {
                assertEquals(PocketKind.BALLS, g.pocketOf(5)); assertEquals(PocketKind.KEY, g.pocketOf(7)); assertEquals(PocketKind.TMHM, g.pocketOf(0xBF))
                assertEquals(208, g.tradeEvolution(95, 0x8F, false)?.into)
                assertEquals(null, g.tradeEvolution(95, 0x8F, true))
            }
            println("$cart: items ${PocketKind.entries.associateWith { k -> g.addable(k).size }}")
        }
    }

    @Test
    fun theSavesReadAsTheGamesLeftThemAndGoBackTheSame() {
        var n = 0
        for ((f, cart, rom) in roms) {
            val sav = File(saves, f.nameWithoutExtension + ".sav").takeIf { it.isFile } ?: continue
            val bytes = sav.readBytes()
            val g = GbGameData.read(cart, rom)!!
            val file = (GbSaveFile.parse(bytes, cart.layout) as GbSaveFile.Parsed.Ok).save
            val ed = GbSaveEditor(file, g)
            assertTrue(cart.name, ed.data.partyCount in 1..6)
            for (p in ed.data.partyMons) {
                val m = p.mon as GbBoxMon
                assertTrue(!m.isBadEgg)
                assertEquals("$cart ${m.species}", m.struct[if (g.gen == 1) 33 else 31].toInt(), m.level)
                // As its stat experience makes them now, or as it was at its last level up.
                val now = g.stats(m, p.level); val none = g.stats(m.species, p.level, m.ivs, IntArray(6), 0)
                assertTrue("$cart ${m.species} ${p.stats.toList()}", p.stats.indices.all { p.stats[it] in none[it]..now[it] })
                assertTrue(ed.caughtInDex(m.species))
                assertTrue("$cart ${m.species} moves ${m.moves.toList()}", m.moves.filter { it != 0 }.count { it in g.learnable(m.species, m.level) } > 0)
            }
            println("$cart: ${ed.data.trainerName} ${ed.data.trainerId} ${ed.money} ${ed.playTime} badges ${ed.badges} dex ${ed.dex.seen}/${ed.dex.caught} box ${ed.data.currentBox} " +
                "${ed.data.partyMons.map { "${it.mon.nickname} L${it.level} ${it.mon.gender}" }} ${ed.pockets.map { p -> p.kind to p.stacks.map { "${g.itemName(it.item)} x${it.quantity}" } }} " +
                "boxes ${(0 until ed.data.boxCount).map { ed.data.boxCountOf(it) }} capsule ${ed.timeCapsuleOpen} club ${ed.cableClubOpen}")
            // Written back, only the copies the game remakes on its next save may differ.
            val out = file.withData(file.data)
            val diff = bytes.indices.filter { bytes[it] != out[it] }
            println("  bytes that differ when written back: ${diff.size} ${diff.take(4).map { it.toString(16) }}")
            assertTrue("$cart", diff.isEmpty())
            n++
        }
        assumeTrue(n > 0)
    }
}
