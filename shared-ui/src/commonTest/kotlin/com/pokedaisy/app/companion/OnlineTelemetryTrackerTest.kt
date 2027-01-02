package com.pokedaisy.app.companion

import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.LocationView
import com.pokedaisy.app.companion.data.MonView
import com.pokedaisy.app.companion.data.MoveView
import com.pokedaisy.app.companion.data.SnapshotView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnlineTelemetryTrackerTest {

    private fun mon(species: Int, name: String, level: Int, pp: Int = 20, shiny: Boolean = false) = MonView(
        species = species,
        name = name,
        level = level,
        hp = 40,
        maxHp = 40,
        status = "",
        types = emptyList(),
        iconAsset = "",
        moves = listOf(MoveView(name = "Tackle", type = "NORMAL", pp = pp, power = 40, id = 33, maxPp = 35)),
        shiny = shiny,
    )

    private fun snap(
        game: GameKind = GameKind.HEARTGOLD,
        trainerName: String? = "Green",
        trainerId: Int = 2954,
        badgesMask: Int = 0,
        inBattle: Boolean = false,
        location: String = "Violet Gym",
        playMinutes: Int = 120,
        party: List<MonView> = listOf(mon(153, "Bayleef", 16), mon(179, "Mareep", 14, shiny = true)),
    ) = SnapshotView(
        connected = true,
        game = game,
        trainerName = trainerName,
        trainerId = trainerId,
        badgesMask = badgesMask,
        inBattle = inBattle,
        location = LocationView(
            mapSecName = location,
            regionMapAsset = null,
            highlightX = 0,
            highlightY = 0,
            highlightW = 0,
            highlightH = 0,
        ),
        playMinutes = playMinutes,
        party = party,
        frameCounter = 1,
    )

    @Test
    fun gymWinSurvivesScreenFadeAndCapturesExactBattleLevels() {
        var persisted: String? = null
        val engine = OnlineTelemetryEngine(
            loadPersistedJson = { persisted },
            savePersistedJson = { persisted = it },
        )

        // Initial load with 0 badges
        val r0 = engine.observe(snap(badgesMask = 0, inBattle = false, playMinutes = 115), nowMs = 1_000L)
        assertNotNull(r0)
        assertEquals(0, engine.pendingGymClearsFor(r0.playerId).size)

        // Enter gym battle (Bayleef Lv.15 -> levels up to Lv.16 during battle)
        engine.observe(snap(badgesMask = 0, inBattle = true, party = listOf(mon(153, "Bayleef", 15), mon(179, "Mareep", 14))), nowMs = 10_000L)
        engine.observe(snap(badgesMask = 0, inBattle = true, party = listOf(mon(153, "Bayleef", 16), mon(179, "Mareep", 14, shiny = true))), nowMs = 20_000L)

        // Battle ends
        engine.observe(snap(badgesMask = 0, inBattle = false, party = listOf(mon(153, "Bayleef", 16), mon(179, "Mareep", 14, shiny = true))), nowMs = 25_000L)

        // Simulate 1-frame black-screen fade (empty party + null trainerName + 0 badges!)
        assertNull(engine.observe(snap(trainerName = null, trainerId = 0, badgesMask = 0, party = emptyList()), nowMs = 25_500L))

        // Badge 0 (Zephyr) earned after dialogue — even if player somehow swapped/leveled party, battle-end levels (16, 14) are preserved!
        val rWin = engine.observe(
            snap(badgesMask = 1, inBattle = false, playMinutes = 118, party = listOf(mon(153, "Bayleef", 25))),
            nowMs = 30_000L,
        )
        assertNotNull(rWin)
        assertTrue(rWin.urgentFlush)

        val pending = engine.pendingGymClearsFor(rWin.playerId)
        assertEquals(1, pending.size)
        assertEquals(0, pending[0].badgeIndex)
        assertEquals(118, pending[0].playMinutes)
        assertEquals(listOf(16, 14), pending[0].team.map { it.level })
        assertTrue(persisted != null && persisted!!.contains("\"badge_index\":0"))

        // Offline restart recovery: a fresh engine hydrates the pending gym clear from persisted JSON!
        val restarted = OnlineTelemetryEngine(loadPersistedJson = { persisted }, savePersistedJson = { persisted = it })
        restarted.hydrateIfNeeded()
        val recovered = restarted.pendingGymClearsFor(rWin.playerId)
        assertEquals(1, recovered.size)
        assertEquals(listOf(16, 14), recovered[0].team.map { it.level })
    }

    @Test
    fun loadingExistingSevenBadgeSaveNeverBulkStampsGyms() {
        val engine = OnlineTelemetryEngine()
        val r = engine.observe(snap(badgesMask = 0b1111111, location = "Goldenrod City"), nowMs = 1_000L)
        assertNotNull(r)
        assertEquals(0, engine.pendingGymClearsFor(r.playerId).size)
        // Transient 0-badge glitch followed by recovery to 0b1111111 also must not trigger clears
        engine.observe(snap(badgesMask = 0, location = "Goldenrod City"), nowMs = 2_000L)
        val r2 = engine.observe(snap(badgesMask = 0b1111111, location = "Goldenrod City"), nowMs = 3_000L)
        assertNotNull(r2)
        assertEquals(0, engine.pendingGymClearsFor(r2.playerId).size)
    }

    @Test
    fun elite4RunSurvivesRoomFadesAndRecordsHallOfFame() {
        val engine = OnlineTelemetryEngine()
        // Fight Will (3 moves used via per-turn PP drops)
        engine.observe(snap(location = "Indigo Plateau", inBattle = true, party = listOf(mon(181, "Ampharos", 55, pp = 20))), nowMs = 1_000L)
        engine.observe(snap(location = "Indigo Plateau", inBattle = true, party = listOf(mon(181, "Ampharos", 55, pp = 19))), nowMs = 2_000L)
        engine.observe(snap(location = "Indigo Plateau", inBattle = true, party = listOf(mon(181, "Ampharos", 55, pp = 18))), nowMs = 3_000L)
        engine.observe(snap(location = "Indigo Plateau", inBattle = true, party = listOf(mon(181, "Ampharos", 55, pp = 17))), nowMs = 5_000L)
        // Room fade (empty location & empty party frame!)
        assertNull(engine.observe(snap(trainerName = null, trainerId = 0, location = "", party = emptyList()), nowMs = 6_000L))
        // Fight Lance (2 more moves)
        engine.observe(snap(location = "Lance's Room", inBattle = true, party = listOf(mon(181, "Ampharos", 56, pp = 17))), nowMs = 10_000L)
        engine.observe(snap(location = "Lance's Room", inBattle = true, party = listOf(mon(181, "Ampharos", 56, pp = 16))), nowMs = 12_000L)
        engine.observe(snap(location = "Lance's Room", inBattle = true, party = listOf(mon(181, "Ampharos", 56, pp = 15))), nowMs = 15_000L)
        // Enter Hall of Fame
        val hof = engine.observe(snap(location = "Hall of Fame", inBattle = false, playMinutes = 900, party = listOf(mon(181, "Ampharos", 56, pp = 15))), nowMs = 20_000L)
        assertNotNull(hof)
        assertTrue(hof.urgentFlush)
        val e4 = engine.pendingE4ClearFor(hof.playerId)
        assertNotNull(e4)
        assertEquals(5, e4.movesUsed)
        assertEquals(56, e4.team[0].level)
    }

    @Test
    fun quetzalSnapshotIsEligibleAndTracksHoennGymClear() {
        val engine = OnlineTelemetryEngine()
        val r0 = engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9001, badgesMask = 0, location = "Rustboro Gym"), nowMs = 1_000L)
        assertNotNull(r0)
        assertEquals("qtz_9001_may", r0.playerId)
        engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9001, badgesMask = 0, inBattle = true, location = "Rustboro Gym", party = listOf(mon(256, "Combusken", 16))), nowMs = 5_000L)
        val rWin = engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9001, badgesMask = 1, inBattle = false, location = "Rustboro Gym", party = listOf(mon(256, "Combusken", 16))), nowMs = 10_000L)
        assertNotNull(rWin)
        assertTrue(rWin.urgentFlush)
        assertEquals(1, engine.pendingGymClearsFor("qtz_9001_may").size)
    }

    @Test
    fun quetzalTracksAll24BadgesAcrossHoennJohtoAndKanto() {
        assertEquals(24, QUETZAL_BADGE_DEFS.size)
        val engine = OnlineTelemetryEngine()
        val hoennFull = 0xFF
        val johto1 = hoennFull or (1 shl 8) // Falkner (Zephyr)
        val kanto8 = johto1 or (1 shl 23) // Giovanni (Earth)

        val r0 = engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9002, badgesMask = hoennFull, location = "Violet Gym"), nowMs = 1_000L)
        assertNotNull(r0)
        engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9002, badgesMask = hoennFull, inBattle = true, location = "Violet Gym", party = listOf(mon(257, "Blaziken", 52))), nowMs = 5_000L)
        val rJohto = engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9002, badgesMask = johto1, inBattle = false, location = "Violet Gym", party = listOf(mon(257, "Blaziken", 52))), nowMs = 10_000L)
        assertNotNull(rJohto)
        assertTrue(rJohto.urgentFlush)

        engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9002, badgesMask = johto1, inBattle = true, location = "Viridian Gym", party = listOf(mon(257, "Blaziken", 75))), nowMs = 20_000L)
        val rKanto = engine.observe(snap(game = GameKind.QUETZAL, trainerName = "May", trainerId = 9002, badgesMask = kanto8, inBattle = false, location = "Viridian Gym", party = listOf(mon(257, "Blaziken", 75))), nowMs = 25_000L)
        assertNotNull(rKanto)
        assertTrue(rKanto.urgentFlush)

        val pending = engine.pendingGymClearsFor("qtz_9002_may").map { it.badgeIndex }.sorted()
        assertEquals(listOf(8, 23), pending)
        assertEquals(kanto8, OnlineHubClient.badgesMaskFor(snap(game = GameKind.QUETZAL, badgesMask = kanto8)))
    }
}
