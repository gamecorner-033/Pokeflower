package com.pokedaisy.app.companion.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MegaTrackerTest {

    @Test
    fun catalogIntegrity() {
        assertEquals(MEGA_EVENT_COUNT, MEGA_CATALOG.size)
        // Canonical indices 0..45 with no gaps or duplicates
        assertEquals((0 until MEGA_EVENT_COUNT).toList(), MEGA_CATALOG.map { it.index })
        // Every species ID and name is unique and positive
        assertEquals(MEGA_EVENT_COUNT, MEGA_CATALOG.map { it.speciesId }.toSet().size)
        assertTrue(MEGA_CATALOG.all { it.speciesId > 0 && it.nationalDex > 0 && it.level in 35..85 })
        assertTrue(MEGA_CATALOG.all { it.location.isNotBlank() && it.stoneName.isNotBlank() && it.stoneItemId > 0 })
        // Key canonical entries match src/battle/mega.c
        assertEquals(3, MEGA_CATALOG[0].speciesId)     // Venusaur
        assertEquals(537, MEGA_CATALOG[0].stoneItemId) // Venusaurite
        assertEquals(6, MEGA_CATALOG[1].speciesId)     // Charizard (dual X/Y)
        assertEquals(538, MEGA_CATALOG[1].stoneItemId)
        assertEquals(539, MEGA_CATALOG[1].secondaryStoneItemId)
        assertEquals(150, MEGA_CATALOG[12].speciesId)  // Mewtwo (dual X/Y)
        assertEquals(550, MEGA_CATALOG[12].stoneItemId)
        assertEquals(551, MEGA_CATALOG[12].secondaryStoneItemId)
        assertEquals(581, MEGA_CATALOG[43].speciesId)  // Audino (hg-engine internal ID)
        assertEquals(769, MEGA_CATALOG[44].speciesId)  // Diancie (hg-engine internal ID)
        assertEquals(384, MEGA_CATALOG[45].speciesId)  // Rayquaza
        assertEquals(270, MEGA_CATALOG[45].stoneItemId) // Life Orb

        // Verify all 8 Team Rocket Guards have distinct valid flags in 0x0AF0..0x0AF7
        val guarded = MEGA_CATALOG.filter { it.rocketGuarded }
        assertEquals(8, guarded.size)
        assertEquals((0x0AF0..0x0AF7).toSet(), guarded.map { it.rocketGuardFlag }.toSet())
        assertTrue(guarded.all { it.rocketGuardHint.isNotBlank() })
        assertTrue(MEGA_CATALOG.filter { !it.rocketGuarded }.all { it.rocketGuardFlag == -1 })

        // Spot-check exact synced ROM placements
        assertEquals("Viridian Forest", MEGA_CATALOG[0].location)
        assertEquals(50, MEGA_CATALOG[0].level)
        assertEquals("Cinnabar Island", MEGA_CATALOG[1].location)
        assertEquals(0x0AF0, MEGA_CATALOG[1].rocketGuardFlag)
        assertEquals("Mt. Silver", MEGA_CATALOG[12].location)
        assertEquals(85, MEGA_CATALOG[12].level)
        assertEquals(0x0AF7, MEGA_CATALOG[12].rocketGuardFlag)
        assertEquals("Route 28", MEGA_CATALOG[45].location)
        assertEquals(85, MEGA_CATALOG[45].level)
        assertEquals(0x0AF6, MEGA_CATALOG[45].rocketGuardFlag)
    }

    @Test
    fun bitmaskWordDecodingAcrossAllThreeWords() {
        // Set index 0 (word 0 bit 0), index 15 (word 0 bit 15),
        // index 16 (word 1 bit 0), index 31 (word 1 bit 15),
        // index 32 (word 2 bit 0), index 45 (word 2 bit 13).
        // Also set out-of-range bits 14 and 15 of word 2 (indices 46, 47) to ensure masking.
        val seen0 = (1 shl 0) or (1 shl 15)
        val seen1 = (1 shl 0) or (1 shl 15)
        val seen2 = (1 shl 0) or (1 shl 13) or (1 shl 14) or (1 shl 15)

        // Caught only indices 0, 16, and 45 (plus index 10 NOT set in seen -> caught must imply seen!)
        val caught0 = (1 shl 0) or (1 shl 10)
        val caught1 = (1 shl 0)
        val caught2 = (1 shl 13)

        val stone0 = (1 shl 0) or (1 shl 15)
        val stone1 = (1 shl 0)
        val stone2 = (1 shl 13)

        val cleared = (1L shl 0) or (1L shl 45)
        val state = decodeMegaTrackerWords(
            seen0, seen1, seen2,
            caught0, caught1, caught2,
            stone0, stone1, stone2,
            clearedMask = cleared,
            hasMegaRing = true,
            weekStamp = 1398,
            rocketGuardsMask = (1 shl 0) or (1 shl 5),
        )

        assertEquals(46, state.totalCount)
        assertEquals(4, state.caughtCount)      // 0, 10, 16, 45
        assertEquals(7, state.seenCount)        // 0, 10, 15, 16, 31, 32, 45
        assertEquals(3, state.seenOnlyCount)    // 15, 31, 32
        assertEquals(39, state.undiscoveredCount)
        assertEquals(4, state.stonesCount)      // 0, 15, 16, 45
        assertEquals(44, state.activeOnMapCount)
        assertTrue(state.hasMegaRing)
        assertEquals(1398, state.weekStamp)

        assertEquals(MegaStatus.CAUGHT, state.statusOf(0))
        assertEquals(MegaStatus.CAUGHT, state.statusOf(10))
        assertEquals(MegaStatus.SEEN, state.statusOf(15))
        assertEquals(MegaStatus.CAUGHT, state.statusOf(16))
        assertEquals(MegaStatus.SEEN, state.statusOf(31))
        assertEquals(MegaStatus.SEEN, state.statusOf(32))
        assertEquals(MegaStatus.CAUGHT, state.statusOf(45))
        assertEquals(MegaStatus.UNDISCOVERED, state.statusOf(1))
        assertEquals(MegaStatus.UNDISCOVERED, state.statusOf(44))

        // Out-of-bounds indices must safely return false / UNDISCOVERED
        assertFalse(state.isSeen(46))
        assertFalse(state.isCaught(46))
        assertFalse(state.isSeen(-1))
        assertEquals(MegaStatus.UNDISCOVERED, state.statusOf(46))

        // Weekly OW hide flags
        assertTrue(state.isClearedThisWeek(0))
        assertFalse(state.isActiveOnMap(0))
        assertTrue(state.isClearedThisWeek(45))
        assertTrue(state.isActiveOnMap(15))

        // Rocket guard defeat flags
        assertTrue(state.isRocketGuardCleared(MEGA_ROCKET_GUARD_FLAG_BASE + 0))
        assertTrue(state.isRocketGuardCleared(MEGA_ROCKET_GUARD_FLAG_BASE + 5))
        assertFalse(state.isRocketGuardCleared(MEGA_ROCKET_GUARD_FLAG_BASE + 1))
        assertFalse(state.isRocketGuardCleared(-1))
    }

    @Test
    fun decodeDirectlyFromGen4SaveProgressVarsAndFlags() {
        // Mirror HeartGold Reloaded VarsFlags layout: 0x170 u16 vars, 2912/8 = 364 flag bytes
        val vars = ByteArray(0x170 * 2)
        val flags = ByteArray(2912 / 8)

        fun setVar(id: Int, value: Int) {
            val off = (id - 0x4000) * 2
            vars[off] = (value and 0xFF).toByte()
            vars[off + 1] = ((value ushr 8) and 0xFF).toByte()
        }

        fun setFlag(flagId: Int) {
            flags[flagId / 8] = (flags[flagId / 8].toInt() or (1 shl (flagId % 8))).toByte()
        }

        // Mark Charizard (idx 1) caught + stone claimed + OW cleared; Mewtwo (idx 12) seen only;
        // Rayquaza (idx 45) caught + stone claimed; Mega Ring received; Rocket Guard #2 defeated.
        setVar(MEGA_VAR_SEEN_BASE, (1 shl 1) or (1 shl 12))
        setVar(MEGA_VAR_CAUGHT_BASE, 1 shl 1)
        setVar(MEGA_VAR_CAUGHT_BASE + 2, 1 shl (45 - 32))
        setVar(MEGA_VAR_STONE_BASE, 1 shl 1)
        setVar(MEGA_VAR_STONE_BASE + 2, 1 shl (45 - 32))
        setVar(MEGA_VAR_WEEK_STAMP, 1405)

        setFlag(MEGA_OW_FLAG_BASE + 1)
        setFlag(MEGA_RING_FLAG)
        setFlag(MEGA_ROCKET_GUARD_FLAG_BASE + 2)

        val progress = SaveProgress(flags, vars)
        val decoded = decodeMegaTracker(progress)

        assertEquals(2, decoded.caughtCount)
        assertEquals(3, decoded.seenCount)
        assertEquals(1, decoded.seenOnlyCount)
        assertEquals(43, decoded.undiscoveredCount)
        assertEquals(2, decoded.stonesCount)
        assertEquals(45, decoded.activeOnMapCount)
        assertTrue(decoded.hasMegaRing)
        assertEquals(1405, decoded.weekStamp)
        assertEquals(MegaStatus.CAUGHT, decoded.statusOf(1))
        assertEquals(MegaStatus.SEEN, decoded.statusOf(12))
        assertEquals(MegaStatus.CAUGHT, decoded.statusOf(45))
        assertTrue(decoded.isClearedThisWeek(1))
        assertTrue(decoded.isActiveOnMap(12))
        assertTrue(decoded.isActiveOnMap(45))
        assertTrue(decoded.isRocketGuardCleared(MEGA_ROCKET_GUARD_FLAG_BASE + 2))
        assertFalse(decoded.isRocketGuardCleared(MEGA_ROCKET_GUARD_FLAG_BASE + 3))
    }
}
