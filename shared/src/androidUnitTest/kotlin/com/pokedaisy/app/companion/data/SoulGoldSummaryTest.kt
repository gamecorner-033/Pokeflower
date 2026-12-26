package com.pokedaisy.app.companion.data

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * SoulGold's summary: STATS (IVs, EVs, nature), the EXP bar and LEARN, from captures of every build and v1.2.1's own ROM.
 * The older builds' base stats, growth rates and learnsets are the same tables elsewhere, so v1.2.1's stand in for them.
 */
class SoulGoldSummaryTest {
    private val dex = NATIVE_SOULGOLD_V1_2_1.pokedex!!
    private var savedConfig: NativeConfig? = null
    private lateinit var savedReader: MemoryReader

    @Before fun setUp() {
        savedConfig = activeNativeConfig
        savedReader = PokedexSource.reader
        activeGame = GameKind.SOULGOLD
        soulGoldV12 = true
    }

    @After fun tearDown() {
        activeNativeConfig = savedConfig
        PokedexSource.reader = savedReader
        soulGoldV12 = false
        MoveSplit.use(null); ExpansionMoveFacts.use(null); ExpansionMoveEffects.use(null)
        ExpansionMachines.use(null); ExpansionAdvice.use(null)
        DexDetails.romChanged()
        PokedexSource.romChanged()
    }

    private fun rom(): MemoryReader {
        val rom = listOf("Pokemon SoulGold (v1.2.1).gba", "Pokemon SoulGold (v1.2.1) (Alt 1).gba").firstNotNullOfOrNull { RomFileReader.load(RETAIL_ROM_DIR + it) }
        assumeTrue("SoulGold v1.2.1 ROM not found", rom != null)
        PokedexSource.reader = rom!!
        PokedexSource.romChanged()
        DexDetails.romChanged()
        return rom
    }

    /** What the Poller reads once per game for LEARN. */
    private fun learnFrom(rom: MemoryReader) {
        val cfg = NATIVE_SOULGOLD_V1_2_1
        MoveSplit.use(MoveSplit.read(rom, cfg.movesInfoBase, cfg.movesInfoStride, activeMoveData))
        val n = MoveSplit.categories!!.size
        ExpansionMoveFacts.use(ExpansionMoveFacts.read(rom, cfg.movesInfoBase, cfg.movesInfoStride, n))
        ExpansionMoveEffects.use(ExpansionMoveEffects.read(rom, cfg.movesInfoBase, cfg.movesInfoStride, n))
        ExpansionMachines.use(ExpansionMachines.byName())
        ExpansionAdvice.use(ExpansionAdvice.read(rom, cfg.movesInfoBase, cfg.movesInfoStride, activeMoveData, n, ExpansionMoveEffects.effects))
    }

    @Test fun `IVs, EVs and nature off a trained party`() {
        val party = decodeNative("soulgold_party", NATIVE_SOULGOLD).party
        val quilava = party[4].stats!!
        assertEquals(listOf(29, 15, 25, 4, 29, 13), quilava.ivs)
        assertEquals(listOf(30, 32, 21, 44, 23, 10), quilava.evs)
        assertEquals(4, quilava.nature) // Naughty
        assertEquals(listOf(75, 48, 42, 50, 55, 37), quilava.stats)
        // v1.2.1 keeps the IV word 8 bytes sooner: the same Cyndaquil from every build's struct.
        val cyndaquil = listOf(
            "soulgold" to NATIVE_SOULGOLD, "soulgold_v12" to NATIVE_SOULGOLD_V1_2, "soulgold_v12b" to NATIVE_SOULGOLD_V1_2B,
            "soulgold_v12c" to NATIVE_SOULGOLD_V1_2C, "soulgold_v121" to NATIVE_SOULGOLD_V1_2_1, "soulgold_v121b" to NATIVE_SOULGOLD_V1_2_1,
        ).map { (fixture, cfg) -> decodeNative(fixture, cfg).party.single() }
        for (mon in cyndaquil) {
            assertEquals(listOf(7, 19, 15, 0, 23, 26), mon.stats!!.ivs)
            assertEquals(listOf(2, 0, 0, 0, 0, 0), mon.stats!!.evs)
            assertEquals(179L, mon.exp)
        }
    }

    /** The game's own numbers come out of the IVs, EVs and nature read, for the party and the wild foe of every capture. */
    @Test fun `the stats are vanilla's formula on what was read`() {
        rom()
        var checked = 0
        for ((fixture, cfg) in listOf(
            "soulgold_party" to NATIVE_SOULGOLD, "soulgold_battle" to NATIVE_SOULGOLD, "soulgold_v12_battle" to NATIVE_SOULGOLD_V1_2,
            "soulgold_v12b_battle" to NATIVE_SOULGOLD_V1_2B, "soulgold_v12c_battle" to NATIVE_SOULGOLD_V1_2C,
            "soulgold_v121_battle" to NATIVE_SOULGOLD_V1_2_1,
        )) {
            val ram = FixtureMemoryReader.load(fixture)
            val foe = if (fixture.endsWith("_battle")) decodePartyMon(ram.readCoreMemory(cfg.enemyParty, 96), 0, cfg.partyMonLayout) else null
            for (mon in decodeNative(fixture, cfg).party.filter { !it.isEgg } + listOfNotNull(foe)) {
                val s = mon.stats!!
                val base = PokedexSource.baseStats(dex, mon.species and 0x7FF)!!
                assertEquals("$fixture ${mon.species}", gen3Stats(mon.species, base, s.ivs, s.evs, s.nature, mon.level), s.stats)
                checked++
            }
        }
        assertEquals(19, checked)
    }

    @Test fun `a mint's nature sits by the language, past the longer nickname`() {
        val raw = ByteArray(96)
        raw[0] = 3 // personality 3: Adamant
        raw[0x12] = 0x7F // a nickname's eleventh letter, nothing to do with it
        raw[0x14] = ((5 xor 3) shl 3 or 2).toByte() // language 2, Minted to Bold (5)
        raw[0x20] = 25
        assertEquals(5, decodePartyMon(raw, 0, SOULGOLD_PARTY_MON)!!.stats!!.nature)
    }

    @Test fun `the EXP bar, on the ROM's growth rates`() {
        rom()
        activeNativeConfig = NATIVE_SOULGOLD_V1_2_1
        val party = decodeNative("soulgold_party", NATIVE_SOULGOLD).party.filter { !it.isEgg }
        assertEquals(5, party.size)
        for (mon in party) assertNotNull(speciesName(mon.species), expProgress(mon.species, mon.level, mon.exp))
        assertEquals(ExpProgress(17810, 17576, 19683), expProgress(15, 26, 17810)) // Beedrill: 26 cubed to 27 cubed
        // Another level's total: the rate wasn't read right, so no bar rather than a wrong one.
        assertNull(expProgress(15, 40, 17810))
        activeNativeConfig = null
        assertNull(expProgress(15, 26, 17810))
    }

    /** The names' machines are the ROM's own list ({item, move} pairs, v1.2.1), all 110: TM75 and the unnumbered one included. */
    @Test fun `every machine teaches what the ROM says`() {
        val rom = rom()
        val named = ExpansionMachines.byName()!!
        assertEquals(ExpansionMachines.read(dex.copy(machineItems = 0x0875B194), rom::readCoreMemory), named)
        assertEquals(110, named.size)
        ExpansionMachines.use(named)
        assertEquals(97, MoveLearning.tmMove(dex, SOULGOLD_V12_TM75)) // Agility
        assertEquals(listOf("TM75", "TM", "HM01"), listOf(SOULGOLD_V12_TM75, 591, 682).map(MoveLearning::tmLabel)) // 591: "TM Hidden Power"
        assertFalse(MoveLearning.isTm(28)) // a Potion
        assertTrue(MoveLearning.tmMoveNames(dex).isEmpty()) // the bag's names have the move already
        assertEquals(10, ExpansionMachines.hmMoves().size) // HM09 and HM10 too: Johto's and Sinnoh's
        soulGoldV12 = false
        assertEquals(14, ExpansionMachines.byName()!![SOULGOLD_V12_TM75]) // v1.1.4's Swords Dance
        activeGame = GameKind.LAZARUS
        assertNull(ExpansionMachines.byName())
    }

    @Test fun `LEARN - the next level-up moves, then the bag's machines`() {
        val rom = rom()
        activeNativeConfig = NATIVE_SOULGOLD_V1_2_1
        val g = NATIVE_SOULGOLD_V1_2_1.guideTables
        val view = buildSnapshotView(decodeNative("soulgold_v121", NATIVE_SOULGOLD_V1_2_1))
        val cyndaquil = view.party.single()
        fun item(id: Int) = ItemView(id, "", 1, null)
        // TM13 Ice Beam isn't for it; HM01 Cut and TM01 Work Up are; a Potion is no machine.
        val bag = listOf(item(682), item(594), item(28), item(582))
        fun check() {
            assertTrue(MoveLearning.available(dex, g))
            val options = MoveLearning.options(dex, g, cyndaquil, bag)
            assertEquals(listOf("Ember" to 7, "Smokescreen" to 9, "Quick Attack" to 12, "Flame Wheel" to 19), options.filter { it.level > 0 }.map { lookupMove(it.move).name to it.level })
            assertEquals(setOf("TM01" to "Work Up", "HM01" to "Cut"), options.filter { it.level == 0 }.map { it.tm to lookupMove(it.move).name }.toSet())
            assertEquals(options, MoveLearning.cachedOptions(dex, g, cyndaquil, bag))
            // The bag's side: who a TM suits.
            assertEquals(listOf(TmFit.ABLE), MoveLearning.learners(dex, g, view.party, 582)!!.map { it.fit })
            assertEquals(listOf(TmFit.NOT_ABLE), MoveLearning.learners(dex, g, view.party, 594)!!.map { it.fit })
            assertNull(MoveLearning.learners(dex, g, view.party, 28))
        }
        // v1.2's builds: their move table isn't located, so the list alone.
        ExpansionMachines.use(ExpansionMachines.byName())
        assertFalse(MoveLearning.advises)
        check()
        assertTrue(MoveLearning.options(dex, g, cyndaquil, bag).all { it.advice.verdict == Verdict.UNSURE })
        learnFrom(rom)
        assertTrue(MoveLearning.advises)
        check()
        // Two moves known, so there's room for a stronger one of its own type.
        assertEquals(Verdict.LEARN, MoveLearning.options(dex, g, cyndaquil, bag).first { lookupMove(it.move).name == "Ember" }.advice.verdict)
    }

    /** Every move it can be asked about, written out for a look (build/soulgold_learn.txt); few left without a verdict. */
    @Test fun `most moves get a verdict`() {
        learnFrom(rom())
        val g = NATIVE_SOULGOLD_V1_2_1.guideTables
        val advice = ExpansionAdvice.current!!
        val teach = (1..dex.speciesCount).asSequence().flatMap { DexDetails.levelUp(dex, g, it).orEmpty().map { m -> m.move } }.toSet() + ExpansionMachines.moves.values
        File("build/soulgold_learn.txt").printWriter().use { out ->
            teach.sorted().forEach { m -> val i = lookupMove(m); val f = advice.fact(m); val s = moveStats(m)
                out.println("${i.name}\t${typeName(i.type)}\t${i.power}\t${s?.accuracy}\t${f?.effect ?: "-"}\t${f?.side.orEmpty()} ${f?.chance ?: ""}") }
        }
        val none = teach.filter { it in activeMoveData && advice.fact(it) == null }.map { lookupMove(it).name }
        assertTrue("${teach.size} moves, none for ${none.size}: $none", teach.size > 500 && none.size * 4 < teach.size)
        val machines = ExpansionMachines.moves.values.map { lookupMove(it).name }.filter { it in none }
        assertTrue("machines without one: $machines", machines.size <= 8)
        assertEquals(emptySet<String>(), ExpansionAdvice.namedMoves - activeMoveData.values.map { it.name }.toSet())
    }
}
