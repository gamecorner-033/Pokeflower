package com.pokedaisy.app.companion.ui

import com.pokedaisy.app.companion.HubMonSummary
import com.pokedaisy.app.companion.HubPlayer
import com.pokedaisy.app.companion.data.HubGameId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayerCompareTest {

    private fun samplePlayer(
        id: String,
        name: String,
        badgesMask: Int,
        pokedexCaught: Int = 0,
        pokedexSeen: Int = 0,
        playMinutes: Int = 0,
        wins: Int = 0,
        losses: Int = 0,
        bestStreak: Int = 0,
        e4Clears: Int = 0,
        e4BestMoves: Int = 0,
        trades: Int = 0,
        shinies: Int = 0,
        partyLevels: List<Int> = emptyList(),
    ) = HubPlayer(
        playerId = id,
        gameId = HubGameId.HGRELOADED,
        trainerName = name,
        trainerId = 12345,
        badgesMask = badgesMask,
        badgeCount = badgesMask.countOneBits(),
        pokedexCaught = pokedexCaught,
        pokedexSeen = pokedexSeen,
        playMinutes = playMinutes,
        battleWins = wins,
        battleLosses = losses,
        bestStreak = bestStreak,
        tradesCompleted = trades,
        shiniesCaught = shinies,
        e4Clears = e4Clears,
        e4BestMoves = e4BestMoves,
        party = partyLevels.mapIndexed { idx, lv ->
            HubMonSummary(species = idx + 1, name = "Mon$idx", level = lv)
        },
    )

    @Test
    fun regionBadgeCountsSplitsJohtoAndKanto() {
        // 8 Johto (0xFF) + 5 Kanto (0x1F shl 8) = 13 total
        val (johto, kanto) = regionBadgeCounts(0x1FFF)
        assertEquals(8, johto)
        assertEquals(5, kanto)
    }

    @Test
    fun formatPlaytimePadsMinutes() {
        assertEquals("0h00m", formatPlaytimeCompact(0))
        assertEquals("0h05m", formatPlaytimeCompact(5))
        assertEquals("12h09m", formatPlaytimeCompact(12 * 60 + 9))
        assertEquals("0h00m", formatPlaytimeCompact(-10))
    }

    @Test
    fun winRateAndPartyLevelsHandleEmptyGracefully() {
        assertEquals(0, winRatePct(0, 0))
        assertEquals(75, winRatePct(3, 1))
        assertEquals(0, partyAvgLevel(emptyList()))
        assertEquals(0, partyMaxLevel(emptyList()))
    }

    @Test
    fun buildStatDeltaRowsComputesLeadersAndLowerIsBetterE4Moves() {
        val alice = samplePlayer(
            id = "hgrl_1_alice",
            name = "Alice",
            badgesMask = 0xFFFF, // 16 badges (8 Johto + 8 Kanto)
            pokedexCaught = 250,
            pokedexSeen = 310,
            playMinutes = 1800,
            wins = 12,
            losses = 4,
            bestStreak = 6,
            e4Clears = 3,
            e4BestMoves = 28,
            trades = 10,
            shinies = 4,
            partyLevels = listOf(78, 80, 76, 82, 79, 85),
        )
        val bob = samplePlayer(
            id = "hgrl_2_bob",
            name = "Bob",
            badgesMask = 0x00FF, // 8 Johto + 0 Kanto
            pokedexCaught = 120,
            pokedexSeen = 180,
            playMinutes = 900,
            wins = 5,
            losses = 5,
            bestStreak = 3,
            e4Clears = 1,
            e4BestMoves = 40,
            trades = 10,
            shinies = 1,
            partyLevels = listOf(55, 58, 60),
        )

        val rows = buildStatDeltaRows(alice, bob).associateBy { it.label }
        assertEquals(1, rows.getValue("Total Badges").leader)
        assertEquals("+8", rows.getValue("Total Badges").deltaText)
        assertEquals("8/8", rows.getValue("Region 1 Badges").leftText)
        assertEquals(0, rows.getValue("Region 1 Badges").leader)
        assertEquals("+8", rows.getValue("Region 2 Badges").deltaText)
        assertEquals(1, rows.getValue("E4 Best Moves").leader) // 28 < 40 -> Alice leads
        assertEquals("-12", rows.getValue("E4 Best Moves").deltaText)
        assertEquals(0, rows.getValue("Trades Done").leader)
        assertEquals("TIE", rows.getValue("Trades Done").deltaText)
        assertTrue(progressionScore(alice) > progressionScore(bob))
    }
}
