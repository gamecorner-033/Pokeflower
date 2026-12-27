package com.pokedaisy.app.companion.data

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class GameClockTest {
    private val utc = TimeZone.UTC
    private val noon = LocalDateTime(2026, 12, 2, 12, 30, 0)   // December: winter in Gen 5 ((12 - 1) % 4 = 3)

    @Test fun realIsNoShift() = assertEquals(0L, GameClock.offsetSeconds(noon, GameClock.Time.REAL, GameClock.Season.REAL, utc))

    @Test fun timesOfDayMoveTheHourToday() {
        assertEquals((23 - 12) * 3600L, GameClock.offsetSeconds(noon, GameClock.Time.NIGHT, GameClock.Season.REAL, utc))
        assertEquals((7 - 12) * 3600L, GameClock.offsetSeconds(noon, GameClock.Time.MORNING, GameClock.Season.REAL, utc))
        assertEquals((13 - 12) * 3600L, GameClock.offsetSeconds(noon, GameClock.Time.DAY, GameClock.Season.REAL, utc))
    }

    @Test fun seasonsMoveToTheNextMonthOfThem() {
        // Winter already: no move. Spring: January (next month). Autumn: March, three months on.
        assertEquals(0L, GameClock.offsetSeconds(noon, GameClock.Time.REAL, GameClock.Season.WINTER, utc))
        assertEquals(31 * 86400L, GameClock.offsetSeconds(noon, GameClock.Time.REAL, GameClock.Season.SPRING, utc))
        assertEquals((31 + 31 + 28) * 86400L, GameClock.offsetSeconds(noon, GameClock.Time.REAL, GameClock.Season.AUTUMN, utc))
    }

    @Test fun bothTogether() {
        val s = GameClock.offsetSeconds(noon, GameClock.Time.NIGHT, GameClock.Season.SPRING, utc)
        assertEquals(31 * 86400L + 11 * 3600L, s)
    }

    // ---- SET CLOCK (Gen2Clock) ----

    private val day = 86_400L
    /** What the game shows for a cartridge count: day of the week (Sunday 0) and seconds of the day. */
    private fun shown(start: Long, count: Long) = (start + count).mod(7 * day)
    private val saturday = LocalDateTime(2026, 12, 26, 9, 15, 30)
    private val saturdaySeconds = 6 * day + 9 * 3600 + 15 * 60 + 30

    @Test fun setClockGivesTheDevicesDayAndTime() {
        for (start in listOf(0L, 10 * 3600L, 3 * day + 23 * 3600L + 59, 6 * day + 86_399)) {
            for (count in listOf(0L, 5L, 2 * day, 139 * day + 86_399, 300 * day)) {
                val set = Gen2Clock.count(count, start, saturday)
                assertEquals("start $start, count $count", saturdaySeconds, shown(start, set))
                assertEquals("in the clock's range", true, set in 0 until 140 * day)
            }
        }
    }

    @Test fun setClockGoesForwardsUnlessItStaysTheSameDay() {
        // The game a day behind (Friday 10:00): forwards, less than a day.
        assertEquals(21 * day + 23 * 3600 + 15 * 60 + 30, Gen2Clock.count(21 * day, 5 * day + 10 * 3600L, saturday))
        // An hour ahead on the right day: back that hour, no week skipped.
        val start = 6 * day + 10 * 3600L + 15 * 60 + 30
        assertEquals(7 * day - 3600, Gen2Clock.count(7 * day, start, saturday))
        // The same, with a clock that can't go back that far: the week on instead.
        assertEquals(7 * day - 3600, Gen2Clock.count(0, start, saturday))
    }

    @Test fun setClockSundayIsTheGamesFirstDay() =
        assertEquals(0L, shown(0, Gen2Clock.count(4 * day, 0, LocalDateTime(2026, 12, 27, 0, 0, 0))))

    @Test fun setClockReadsTheStartFromTheSaves() {
        for ((fixture, cfg) in listOf("gold" to GEN2_GOLD, "gold_de_boxes" to GEN2_GOLD_DE)) {
            val start = Gen2Clock.start(FixtureMemoryReader.load(fixture), cfg) ?: error("$fixture: no start")
            assertEquals(fixture, true, start in 0 until 7 * day)
        }
        val blank = object : MemoryReader { override fun readCoreMemory(addr: Long, size: Int) = ByteArray(size) }
        assertEquals(null, Gen2Clock.start(blank, GEN2_CRYSTAL))
    }

    @Test fun setClockIsForGoldSilverAndCrystal() {
        assertEquals(true, Gen2Clock.supported(GameKind.CRYSTAL, GEN2_CRYSTAL))
        assertEquals(true, Gen2Clock.supported(GameKind.GOLD, GEN2_GOLD_DE))
        assertEquals(false, Gen2Clock.supported(GameKind.EMERALD, GEN2_CRYSTAL))
        assertEquals(false, Gen2Clock.supported(GameKind.CRYSTAL_LEGACY, GEN2_CRYSTAL))
    }
}
