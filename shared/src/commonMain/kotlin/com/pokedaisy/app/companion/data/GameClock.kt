package com.pokedaisy.app.companion.data

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant

/**
 * GAMEPLAY > GAME CLOCK (per game): the game's clock moved to a time of day ([Time]) and, in Black / White and their
 * sequels, a season ([Season]), as an offset from the device's clock ([offsetSeconds]) that the cores add to their own
 * (mGBA's wall-clock offset, melonDS's and DSperate's date set at boot / state load: pokedaisy_jni.c's pkSetClockOffset). The game's
 * clock keeps running from there; the offset is worked out again each time the game starts, so it starts at the pick.
 */
object GameClock {
    /** The time of day the game starts at. The hours are inside every game's window (Gen 2: morning 4-9, day 10-17,
     * night 18-3; Gen 4: 4-9 / 10-19 / 20-3; Gen 5's by season; Lazarus's night 20-6:59): 7:00, 13:00, 23:00. */
    enum class Time(val id: Int, val label: String, val hour: Int) {
        REAL(0, "REAL", -1), MORNING(1, "MORNING", 7), DAY(2, "DAY", 13), NIGHT(3, "NIGHT", 23);
        companion object { fun of(id: Int) = entries.firstOrNull { it.id == id } ?: REAL }
    }

    /** Gen 5's season: (month - 1) % 4, spring 0 (January, May, September) ... winter 3. */
    enum class Season(val id: Int, val label: String, val index: Int) {
        REAL(0, "REAL", -1), SPRING(1, "SPRING", 0), SUMMER(2, "SUMMER", 1), AUTUMN(3, "AUTUMN", 2), WINTER(4, "WINTER", 3);
        companion object { fun of(id: Int) = entries.firstOrNull { it.id == id } ?: REAL }
    }

    /**
     * Seconds to add to [now] so the game's clock shows [time] today and, with [season], the next month of that season
     * (this one when it already is): REAL / REAL = 0.
     */
    fun offsetSeconds(now: LocalDateTime, time: Time, season: Season, zone: TimeZone = TimeZone.currentSystemDefault()): Long {
        var date = now.date
        if (season != Season.REAL) {
            val current = (now.month.number - 1) % 4
            date = date.plus(DatePeriod(months = (season.index - current).mod(4)))
        }
        val hour = if (time == Time.REAL) now.hour else time.hour
        val target = LocalDateTime(date.year, date.month, date.day, hour, now.minute, now.second, now.nanosecond)
        return (target.toInstant(zone) - now.toInstant(zone)).inWholeSeconds
    }
}

/**
 * SET CLOCK (Gold / Silver / Crystal): the cartridge's clock only counts up from zero, and the game adds the day and time
 * its own clock was set at (wStartDay ... wStartSecond, days from Sunday). A clock that lost its count (a RetroArch save
 * without its .rtc file, GAME CLOCK before it was repaired) is off for good, so this works out the count that gives the
 * device's day and time. The save's own data stays as it is.
 */
object Gen2Clock {
    /** Where the four bytes are after wPlayerID (ram/wram.asm: ID, five names of 11, two flags), the same in all three. */
    private const val START = 0x3B
    private const val DAY = 86_400L
    private const val WEEK = 7 * DAY
    /** The games keep the day count modulo this (FixDays). */
    private const val CYCLE = 140 * DAY

    enum class Result { SET, NOT_LOADED, NO_BACKUP }

    fun supported(game: GameKind?, cfg: Gen2Config = activeGen2): Boolean =
        (game == GameKind.CRYSTAL || game == GameKind.GOLD || game == GameKind.SILVER) && Gen2TrainerCard.ramFor(cfg) != null

    /** The day and time the game's clock was set at, in seconds from Sunday 0:00, or null with no save loaded. */
    fun start(r: MemoryReader, cfg: Gen2Config = activeGen2): Long? {
        val ram = Gen2TrainerCard.ramFor(cfg) ?: return null
        if (Gen2TrainerCard.read(r, cfg) == null) return null
        val b = runCatching { r.readCoreMemory(wramx(1, ram.playerId + START), 4) }.getOrNull() ?: return null
        val (day, hour, minute, second) = b.map { it.toInt() and 0xFF }
        if (hour > 23 || minute > 59 || second > 59) return null
        return day % 7 * DAY + hour * 3600L + minute * 60L + second
    }

    /**
     * The cartridge's count for [now], from its [count] now and the game's [start]. Forwards, by less than a week: a day
     * back is 139 forwards to the game, and everything it counts in days would run out. Back only within the same day.
     */
    fun count(count: Long, start: Long, now: LocalDateTime): Long {
        val want = now.dayOfWeek.isoDayNumber % 7 * DAY + now.time.toSecondOfDay()
        val shown = (start + count).mod(WEEK)
        val back = want - shown
        val next = if (back < 0 && want / DAY == shown / DAY && count + back >= 0) count + back else count + back.mod(WEEK)
        return next.mod(CYCLE)
    }
}

/** Which games GAME CLOCK shows for (the host adds what its cores can move). */
object GameClockKinds {
    /** Every game the app plays but Gen 1's (no clock) and the PC games (their own). */
    val GameKind?.hasClock: Boolean get() = !isGen1 && !isPcGame
    /** Black / White and their sequels: SEASON too. */
    val GameKind?.hasSeasons: Boolean get() = isGen5
}
