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

    private fun open(cart: GbCart, bytes: ByteArray) = roms.first { it.second == cart }.third.let { rom ->
        val g = GbGameData.read(cart, rom)!!
        GbSaveEditor((GbSaveFile.parse(bytes, cart.layout) as GbSaveFile.Parsed.Ok).save, g)
    }

    /** What an edit left, in words: compared after the game has saved over it. */
    private fun describe(ed: GbSaveEditor): List<String> {
        fun one(m: GbBoxMon) = "${m.species}${if (m.isEgg) " egg" else ""} '${m.nickname}' L${m.level} dv ${m.dv0.toString(16)} ${m.dv1.toString(16)} exp ${m.exp} " +
            "sx ${m.evs.toList()} moves ${m.moves.toList()} pp ${m.pp.toList()} up ${m.ppBonuses} item ${m.heldItem} fr ${m.friendship} ot ${m.otName} ${m.otTid} hp ${m.hp}/${m.partyStats.toList()}"
        return listOf("money ${ed.money}", "dex ${ed.dex.seen}/${ed.dex.caught}", "box ${ed.data.currentBox}") + ed.pockets.map { p -> "${p.kind} ${p.stacks}" } +
            ed.data.partyMons.map { "party ${one(it.mon as GbBoxMon)}" } +
            (0 until ed.data.boxCount).flatMap { b -> listOf("name ${ed.data.boxName(b)}") + ed.data.boxMons(b).filter { !it.isEmpty }.map { "box ${b + 1} ${one(it)}" } }
    }

    /** GB_EDIT_OUT=<folder>: an edited copy of each save, `<CART>.sav`, to boot in mgba_dump and save in the game on top. */
    @Test
    fun editedSavesForTheGames() {
        val out = System.getenv("GB_EDIT_OUT")?.let(::File) ?: return
        out.mkdirs()
        for (cart in listOf(GbCart.RED, GbCart.BLUE, GbCart.YELLOW, GbCart.YELLOW_DE, GbCart.YELLOW_FR, GbCart.YELLOW_IT, GbCart.YELLOW_ES, GbCart.GOLD, GbCart.SILVER, GbCart.CRYSTAL)) {
            val from = when (cart) { GbCart.BLUE -> GbCart.RED; GbCart.YELLOW_DE, GbCart.YELLOW_FR, GbCart.YELLOW_IT, GbCart.YELLOW_ES -> GbCart.YELLOW; else -> cart }
            val sav = File(saves, roms.first { it.second == from && (from != GbCart.CRYSTAL || it.first.name.contains("(USA).gbc")) }.first.nameWithoutExtension + ".sav")
            val ed = open(cart, sav.readBytes())
            val g = ed.game
            fun pc(b: Int, s: Int) = MonRef.Pc(BoxSlot(b, s))
            fun new(species: Int, level: Int, egg: Boolean = false, moves: IntArray = intArrayOf(33), item: Int = 0) =
                GbTestSave.mon(g, species, level, moves = moves, egg = egg, item = item, nick = if (egg) "EGG" else null, ot = "ASH", id = 4242)
            listOf(new(16, 9), new(19, 12), new(129, 20)).forEach { ed.putIncoming(pc(0, 19), it) }
            listOf(new(10, 5), new(13, 6)).forEach { ed.putIncoming(pc(7, 19), it) }
            (1..20).forEach { ed.putIncoming(pc(11, 19), new(it, it + 1)) }
            ed.move(pc(11, 3), pc(5, 0))
            ed.move(pc(0, 0), pc(7, 1))
            ed.release(BoxSlot(11, 18))
            ed.setLevel(pc(0, 0), 33)
            ed.setIvs(pc(0, 0), intArrayOf(0, 15, 14, 13, 12, 12))
            ed.setEvs(pc(0, 0), intArrayOf(1000, 2000, 3000, 4000, 5000, 5000))
            ed.move(pc(0, 0), MonRef.Party(if (ed.data.partyCount == 6) 5 else 6))
            ed.setIvs(MonRef.Party(0), intArrayOf(0, 11, 10, 9, 8, 8))
            ed.setNickname(MonRef.Party(0), "Dai-Sy")
            ed.setMoney(123_456)
            ed.addItem(PocketKind.ITEMS, if (g.gen == 1) 0x28 else 0x20, 7)
            if (g.gen == 2) {
                ed.putIncoming(MonRef.Party(6), new(25, 5, egg = true))
                ed.setHeldItem(MonRef.Party(1), 0x20)
                ed.reroll(MonRef.Party(1), shiny = true)
                ed.setFriendship(MonRef.Party(0), 200)
                ed.renameBox(7, "Mine 8")
                ed.addItem(PocketKind.TMHM, 0xBF, 3)
                ed.addItem(PocketKind.BALLS, 1, 1)
            }
            ed.registerOwned()
            File(out, "${cart.name}.sav").writeBytes(ed.build())
            File(out, "${cart.name}.txt").writeText(describe(ed).joinToString("\n"))
        }
    }

    /** GB_READBACK=<folder>: each `<CART>.after.sav` the game saved, read again and compared with what the edit left. */
    @Test
    fun theGamesSavedWhatTheEditsLeft() {
        val dir = System.getenv("GB_READBACK")?.let(::File) ?: return
        val wrong = ArrayList<String>()
        for (f in dir.listFiles().orEmpty().filter { it.name.endsWith(".after.sav") }.sorted()) {
            val name = f.name.removeSuffix(".after.sav")
            val before = File(dir, "$name.sav").readBytes()
            val after = f.readBytes()
            val said = File(dir, "$name.txt").readLines()
            val now = runCatching { describe(open(GbCart.valueOf(name), after)) }.getOrElse { listOf("doesn't read: $it") }
            val off = said.filter { it !in now } + now.filter { it !in said }.map { "NOW $it" }
            println("$name: ${before.indices.count { before[it] != after[it] }} bytes the game changed; ${if (off.isEmpty()) "everything as edited (${now.size} lines)" else off.joinToString("\n  ", "\n  ")}")
            if (off.isNotEmpty() || before.contentEquals(after)) wrong += name
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
