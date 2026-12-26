package com.pokedaisy.app.companion.data

/**
 * HeartGold Reloaded Mega Pokemon Overworld Tracker catalog & RAM decoder.
 *
 * Matches the ROM's canonical 46-entry Mega Manifest (`src/battle/mega.c` +
 * `overlay_0131` Mega Tracker script commands) 1-for-1:
 *  - Indices `0..45` (`MEGA_EVENT_COUNT = 46`).
 *  - Bitmask event vars (`VarsFlags`, `0x4000..0x416F`):
 *      - `0x4152..0x4154`: SEEN bitmask (3 x u16 LE; word `i >> 4`, bit `i & 15`)
 *      - `0x4155..0x4157`: CAUGHT bitmask (3 x u16 LE)
 *      - `0x4158..0x415A`: STONE_CLAIMED bitmask (3 x u16 LE)
 *      - `0x415B`: Weekly Respawn RTC week stamp (`(daysSince2000 + 6) / 7 + 1`)
 *  - Event flags (`VarsFlags`, `0x0000..0x0B5F`):
 *      - `0x0AC0..0x0AED`: Mega OW hide flags (`0` = spawned on map, `1` = cleared until Sunday respawn)
 *      - `0x09F9`: Mega Ring received (Goldenrod City Prof. Oak)
 *      - `0x0AF0..0x0AFF`: Team Rocket Guard defeat flags (permanent; never reset weekly)
 */

const val MEGA_EVENT_COUNT = 46
const val MEGA_VALID_MASK = (1L shl MEGA_EVENT_COUNT) - 1L

const val MEGA_OW_FLAG_BASE = 0x0AC0
const val MEGA_ROCKET_GUARD_FLAG_BASE = 0x0AF0
const val MEGA_ROCKET_GUARD_FLAG_COUNT = 16
const val MEGA_RING_FLAG = 0x09F9

const val MEGA_VAR_SEEN_BASE = 0x4152
const val MEGA_VAR_CAUGHT_BASE = 0x4155
const val MEGA_VAR_STONE_BASE = 0x4158
const val MEGA_VAR_WEEK_STAMP = 0x415B
const val MEGA_ROCKET_GUARD_VAR_BASE = 0x4160

enum class MegaStatus {
    UNDISCOVERED,
    SEEN,
    CAUGHT,
}

data class MegaSpec(
    /** Canonical ROM index `0..45`. */
    val index: Int,
    /** hg-engine internal species ID (matches `SpeciesPicture` & `speciesName`). */
    val speciesId: Int,
    /** National Dex number (for display & sorting reference). */
    val nationalDex: Int,
    /** Base species name. */
    val name: String,
    /** Mega form display name. */
    val megaName: String,
    /** Primary Mega Stone (or Life Orb for Rayquaza) item ID in HeartGold Reloaded. */
    val stoneItemId: Int,
    /** Human-readable Mega Stone reward name. */
    val stoneName: String,
    /** Secondary stone item ID for dual X/Y Megas (Charizardite Y = 539, Mewtwonite Y = 551), or 0. */
    val secondaryStoneItemId: Int = 0,
    /** Exact route / dungeon name where this Mega overworld event spawns. */
    val location: String,
    /** Region tag (`KANTO` or `JOHTO`). */
    val region: String,
    /** Wild battle level (35..85). */
    val level: Int,
    /** Whether a Team Rocket blocking trainer guards the path to this Mega. */
    val rocketGuarded: Boolean = false,
    /** Permanent Team Rocket guard defeat flag in `0x0AF0..0x0AFF`, or -1 if unguarded. */
    val rocketGuardFlag: Int = -1,
    /** Description of the guarding Team Rocket trainer, if guarded. */
    val rocketGuardHint: String = "",
    /** Helpful navigation hint shown in the Detail Inspector. */
    val areaHint: String = "",
)

data class MegaTrackerState(
    /** 46-bit mask: bit `i` set if Mega `i` has been seen (encountered). */
    val seenMask: Long,
    /** 46-bit mask: bit `i` set if Mega `i` has been caught. */
    val caughtMask: Long,
    /** 46-bit mask: bit `i` set if Mega `i`'s Mega Stone reward has been claimed. */
    val stoneMask: Long,
    /** 46-bit mask: bit `i` set if Mega `i`'s OW hide flag (`0x0AC0 + i`) is set (cleared until Sunday respawn). */
    val clearedMask: Long,
    /** Whether Prof. Oak in Goldenrod City has given the player the Mega Ring (`0x09F9`). */
    val hasMegaRing: Boolean = false,
    /** RTC week stamp stored in var `0x415B`. */
    val weekStamp: Int = 0,
    /** 16-bit mask of Team Rocket guard defeat flags `0x0AF0..0x0AFF`. */
    val rocketGuardsMask: Int = 0,
) {
    /** Effective discovered mask: any caught Mega is guaranteed seen. */
    val effectiveSeenMask: Long get() = (seenMask or caughtMask) and MEGA_VALID_MASK

    val totalCount: Int get() = MEGA_EVENT_COUNT
    val caughtCount: Int get() = (caughtMask and MEGA_VALID_MASK).countOneBits()
    val seenCount: Int get() = effectiveSeenMask.countOneBits()
    val seenOnlyCount: Int get() = (effectiveSeenMask and caughtMask.inv()).countOneBits()
    val undiscoveredCount: Int get() = MEGA_EVENT_COUNT - seenCount
    val stonesCount: Int get() = (stoneMask and MEGA_VALID_MASK).countOneBits()
    val activeOnMapCount: Int get() = MEGA_EVENT_COUNT - (clearedMask and MEGA_VALID_MASK).countOneBits()

    fun isCaught(index: Int): Boolean = index in 0 until MEGA_EVENT_COUNT && ((caughtMask ushr index) and 1L) != 0L

    fun isSeen(index: Int): Boolean = index in 0 until MEGA_EVENT_COUNT && ((effectiveSeenMask ushr index) and 1L) != 0L

    fun isStoneClaimed(index: Int): Boolean = index in 0 until MEGA_EVENT_COUNT && ((stoneMask ushr index) and 1L) != 0L

    /** True if this Mega's OW hide flag is set (defeated/caught this week; returns on Sunday RTC rollover). */
    fun isClearedThisWeek(index: Int): Boolean = index in 0 until MEGA_EVENT_COUNT && ((clearedMask ushr index) and 1L) != 0L

    /** True if this Mega's overworld encounter is currently spawned on its map. */
    fun isActiveOnMap(index: Int): Boolean = index in 0 until MEGA_EVENT_COUNT && !isClearedThisWeek(index)

    fun isRocketGuardCleared(flagId: Int): Boolean {
        val bit = flagId - MEGA_ROCKET_GUARD_FLAG_BASE
        return bit in 0 until MEGA_ROCKET_GUARD_FLAG_COUNT && ((rocketGuardsMask ushr bit) and 1) != 0
    }

    fun statusOf(index: Int): MegaStatus = when {
        isCaught(index) -> MegaStatus.CAUGHT
        isSeen(index) -> MegaStatus.SEEN
        else -> MegaStatus.UNDISCOVERED
    }

    companion object {
        val EMPTY = MegaTrackerState(0L, 0L, 0L, 0L)
    }
}

/** Packs three 16-bit little-endian event vars into a 46-bit mask (`0..45`). */
fun packMegaBitmask(word0: Int, word1: Int, word2: Int): Long =
    ((word0.toLong() and 0xFFFFL) or
        ((word1.toLong() and 0xFFFFL) shl 16) or
        ((word2.toLong() and 0xFFFFL) shl 32)) and MEGA_VALID_MASK

/** Pure decoder from raw event var words and flag bitmasks (ideal for unit testing). */
fun decodeMegaTrackerWords(
    seen0: Int, seen1: Int, seen2: Int,
    caught0: Int, caught1: Int, caught2: Int,
    stone0: Int, stone1: Int, stone2: Int,
    clearedMask: Long,
    hasMegaRing: Boolean = false,
    weekStamp: Int = 0,
    rocketGuardsMask: Int = 0,
): MegaTrackerState {
    val caught = packMegaBitmask(caught0, caught1, caught2)
    val seen = packMegaBitmask(seen0, seen1, seen2) or caught
    val stone = packMegaBitmask(stone0, stone1, stone2)
    return MegaTrackerState(
        seenMask = seen,
        caughtMask = caught,
        stoneMask = stone,
        clearedMask = clearedMask and MEGA_VALID_MASK,
        hasMegaRing = hasMegaRing,
        weekStamp = weekStamp and 0xFFFF,
        rocketGuardsMask = rocketGuardsMask and ((1 shl MEGA_ROCKET_GUARD_FLAG_COUNT) - 1),
    )
}

/** Decodes live Mega Tracker state directly from HeartGold Reloaded's `SaveProgress` (`VarsFlags`). */
fun decodeMegaTracker(progress: SaveProgress): MegaTrackerState {
    var clearedMask = 0L
    for (i in 0 until MEGA_EVENT_COUNT) {
        if (progress.flag(MEGA_OW_FLAG_BASE + i)) {
            clearedMask = clearedMask or (1L shl i)
        }
    }
    var rocketMask = 0
    for (bit in 0 until MEGA_ROCKET_GUARD_FLAG_COUNT) {
        if (progress.flag(MEGA_ROCKET_GUARD_FLAG_BASE + bit)) {
            rocketMask = rocketMask or (1 shl bit)
        }
    }
    return decodeMegaTrackerWords(
        seen0 = progress.variable(MEGA_VAR_SEEN_BASE),
        seen1 = progress.variable(MEGA_VAR_SEEN_BASE + 1),
        seen2 = progress.variable(MEGA_VAR_SEEN_BASE + 2),
        caught0 = progress.variable(MEGA_VAR_CAUGHT_BASE),
        caught1 = progress.variable(MEGA_VAR_CAUGHT_BASE + 1),
        caught2 = progress.variable(MEGA_VAR_CAUGHT_BASE + 2),
        stone0 = progress.variable(MEGA_VAR_STONE_BASE),
        stone1 = progress.variable(MEGA_VAR_STONE_BASE + 1),
        stone2 = progress.variable(MEGA_VAR_STONE_BASE + 2),
        clearedMask = clearedMask,
        hasMegaRing = progress.flag(MEGA_RING_FLAG),
        weekStamp = progress.variable(MEGA_VAR_WEEK_STAMP),
        rocketGuardsMask = rocketMask,
    )
}

/**
 * Canonical 46-entry Mega Pokemon catalog for HeartGold Reloaded.
 * Indices `0..45`, species IDs, Mega Stone IDs, locations, levels, and Team Rocket Guards
 * match `src/battle/mega.c` and `tools/flag_tracker/custom_overworlds.json` 1-for-1.
 */
val MEGA_CATALOG: List<MegaSpec> = listOf(
    MegaSpec(
        index = 0, speciesId = 3, nationalDex = 3, name = "Venusaur", megaName = "Mega Venusaur",
        stoneItemId = 537, stoneName = "Venusaurite",
        location = "Viridian Forest", region = "KANTO", level = 50,
        areaHint = "Explore the dense northern clearing of Viridian Forest.",
    ),
    MegaSpec(
        index = 1, speciesId = 6, nationalDex = 6, name = "Charizard", megaName = "Mega Charizard X/Y",
        stoneItemId = 538, stoneName = "Charizardite X & Y", secondaryStoneItemId = 539,
        location = "Cinnabar Island", region = "KANTO", level = 70,
        rocketGuarded = true, rocketGuardFlag = 0x0AF0,
        rocketGuardHint = "Team Rocket Pyro Kael blocks the volcanic shore on Cinnabar Island.",
        areaHint = "Defeat Rocket Pyro Kael on Cinnabar Island to challenge Charizard and claim both X & Y stones.",
    ),
    MegaSpec(
        index = 2, speciesId = 9, nationalDex = 9, name = "Blastoise", megaName = "Mega Blastoise",
        stoneItemId = 540, stoneName = "Blastoisinite",
        location = "Route 19", region = "KANTO", level = 56,
        areaHint = "Found along the southern coast south of Fuchsia City on Route 19.",
    ),
    MegaSpec(
        index = 3, speciesId = 15, nationalDex = 15, name = "Beedrill", megaName = "Mega Beedrill",
        stoneItemId = 541, stoneName = "Beedrillite",
        location = "Route 2", region = "KANTO", level = 36,
        areaHint = "Buzzing near the forest edge along Route 2 between Viridian and Pewter.",
    ),
    MegaSpec(
        index = 4, speciesId = 18, nationalDex = 18, name = "Pidgeot", megaName = "Mega Pidgeot",
        stoneItemId = 542, stoneName = "Pidgeotite",
        location = "Route 1", region = "KANTO", level = 35,
        areaHint = "Roosting along the open grass ledges of Route 1 north of Pallet Town.",
    ),
    MegaSpec(
        index = 5, speciesId = 65, nationalDex = 65, name = "Alakazam", megaName = "Mega Alakazam",
        stoneItemId = 543, stoneName = "Alakazite",
        location = "Route 8", region = "KANTO", level = 58,
        areaHint = "Meditating along Route 8 between Saffron City and Lavender Town.",
    ),
    MegaSpec(
        index = 6, speciesId = 80, nationalDex = 80, name = "Slowbro", megaName = "Mega Slowbro",
        stoneItemId = 544, stoneName = "Slowbronite",
        location = "Route 12", region = "KANTO", level = 52,
        areaHint = "Relaxing along the Silence Bridge boardwalk on Route 12.",
    ),
    MegaSpec(
        index = 7, speciesId = 94, nationalDex = 94, name = "Gengar", megaName = "Mega Gengar",
        stoneItemId = 545, stoneName = "Gengarite",
        location = "Route 10", region = "KANTO", level = 62,
        areaHint = "Lurking near the Rock Tunnel approach on Route 10.",
    ),
    MegaSpec(
        index = 8, speciesId = 115, nationalDex = 115, name = "Kangaskhan", megaName = "Mega Kangaskhan",
        stoneItemId = 546, stoneName = "Kangaskhanite",
        location = "Route 15", region = "KANTO", level = 48,
        areaHint = "Patrolling the grassy paths east of Fuchsia City on Route 15.",
    ),
    MegaSpec(
        index = 9, speciesId = 127, nationalDex = 127, name = "Pinsir", megaName = "Mega Pinsir",
        stoneItemId = 547, stoneName = "Pinsirite",
        location = "Route 14", region = "KANTO", level = 54,
        areaHint = "Stalking the tall grass along Route 14's coastal cliffs.",
    ),
    MegaSpec(
        index = 10, speciesId = 130, nationalDex = 130, name = "Gyarados", megaName = "Mega Gyarados",
        stoneItemId = 548, stoneName = "Gyaradosite",
        location = "Lake of Rage", region = "JOHTO", level = 60,
        areaHint = "Thrashing along the shoreline of the Lake of Rage north of Mahogany Town.",
    ),
    MegaSpec(
        index = 11, speciesId = 142, nationalDex = 142, name = "Aerodactyl", megaName = "Mega Aerodactyl",
        stoneItemId = 549, stoneName = "Aerodactylite",
        location = "Mt. Moon 1F", region = "KANTO", level = 66,
        areaHint = "Roosting inside the rocky caverns of Mt. Moon 1F.",
    ),
    MegaSpec(
        index = 12, speciesId = 150, nationalDex = 150, name = "Mewtwo", megaName = "Mega Mewtwo X/Y",
        stoneItemId = 550, stoneName = "Mewtwonite X & Y", secondaryStoneItemId = 551,
        location = "Mt. Silver", region = "JOHTO", level = 85,
        rocketGuarded = true, rocketGuardFlag = 0x0AF7,
        rocketGuardHint = "Team Rocket Commander Kronos guards the path to Mewtwo at Mt. Silver.",
        areaHint = "Defeat Commander Kronos at Mt. Silver to face Mewtwo and claim both X & Y stones.",
    ),
    MegaSpec(
        index = 13, speciesId = 181, nationalDex = 181, name = "Ampharos", megaName = "Mega Ampharos",
        stoneItemId = 552, stoneName = "Ampharosite",
        location = "Route 6", region = "KANTO", level = 46,
        areaHint = "Glowing brightly along Route 6 between Saffron and Vermilion City.",
    ),
    MegaSpec(
        index = 14, speciesId = 208, nationalDex = 208, name = "Steelix", megaName = "Mega Steelix",
        stoneItemId = 553, stoneName = "Steelixite",
        location = "Diglett's Cave", region = "KANTO", level = 62,
        areaHint = "Coiled deep inside Diglett's Cave connecting Vermilion and Route 2.",
    ),
    MegaSpec(
        index = 15, speciesId = 212, nationalDex = 212, name = "Scizor", megaName = "Mega Scizor",
        stoneItemId = 554, stoneName = "Scizorite",
        location = "Route 24", region = "KANTO", level = 64,
        areaHint = "Waiting past Nugget Bridge along Route 24 north of Cerulean City.",
    ),
    MegaSpec(
        index = 16, speciesId = 214, nationalDex = 214, name = "Heracross", megaName = "Mega Heracross",
        stoneItemId = 555, stoneName = "Heracronite",
        location = "Route 13", region = "KANTO", level = 54,
        areaHint = "Foraging among the fenced trails of Route 13.",
    ),
    MegaSpec(
        index = 17, speciesId = 229, nationalDex = 229, name = "Houndoom", megaName = "Mega Houndoom",
        stoneItemId = 556, stoneName = "Houndoominite",
        location = "Route 7", region = "KANTO", level = 56,
        areaHint = "Prowling the grass patch on Route 7 between Celadon and Saffron City.",
    ),
    MegaSpec(
        index = 18, speciesId = 248, nationalDex = 248, name = "Tyranitar", megaName = "Mega Tyranitar",
        stoneItemId = 557, stoneName = "Tyranitarite",
        location = "Route 9", region = "KANTO", level = 76,
        rocketGuarded = true, rocketGuardFlag = 0x0AF3,
        rocketGuardHint = "Team Rocket Enforcer Brute holds the rocky ridge on Route 9.",
        areaHint = "Defeat Rocket Enforcer Brute on Route 9 east of Cerulean City to reach Tyranitar.",
    ),
    MegaSpec(
        index = 19, speciesId = 254, nationalDex = 254, name = "Sceptile", megaName = "Mega Sceptile",
        stoneItemId = 558, stoneName = "Sceptilite",
        location = "Route 5", region = "KANTO", level = 52,
        areaHint = "Resting along the terraced paths of Route 5 south of Cerulean City.",
    ),
    MegaSpec(
        index = 20, speciesId = 257, nationalDex = 257, name = "Blaziken", megaName = "Mega Blaziken",
        stoneItemId = 559, stoneName = "Blazikenite",
        location = "Route 17", region = "KANTO", level = 58,
        areaHint = "Training along Cycling Road on Route 17.",
    ),
    MegaSpec(
        index = 21, speciesId = 260, nationalDex = 260, name = "Swampert", megaName = "Mega Swampert",
        stoneItemId = 560, stoneName = "Swampertite",
        location = "Whirl Islands", region = "JOHTO", level = 56,
        areaHint = "Guarding the watery tunnels inside the Whirl Islands.",
    ),
    MegaSpec(
        index = 22, speciesId = 282, nationalDex = 282, name = "Gardevoir", megaName = "Mega Gardevoir",
        stoneItemId = 561, stoneName = "Gardevoirite",
        location = "Route 4", region = "KANTO", level = 60,
        areaHint = "Sensing Mega Energy along Route 4 east of Mt. Moon.",
    ),
    MegaSpec(
        index = 23, speciesId = 302, nationalDex = 302, name = "Sableye", megaName = "Mega Sableye",
        stoneItemId = 562, stoneName = "Sablenite",
        location = "Dark Cave", region = "JOHTO", level = 45,
        areaHint = "Glinting in the shadows inside Johto's Dark Cave.",
    ),
    MegaSpec(
        index = 24, speciesId = 303, nationalDex = 303, name = "Mawile", megaName = "Mega Mawile",
        stoneItemId = 563, stoneName = "Mawilite",
        location = "Route 3", region = "KANTO", level = 44,
        areaHint = "Waiting near the rocky trail leading toward Mt. Moon on Route 3.",
    ),
    MegaSpec(
        index = 25, speciesId = 306, nationalDex = 306, name = "Aggron", megaName = "Mega Aggron",
        stoneItemId = 564, stoneName = "Aggronite",
        location = "Route 45", region = "JOHTO", level = 64,
        areaHint = "Claiming territory along the mountain ledges south of Blackthorn City on Route 45.",
    ),
    MegaSpec(
        index = 26, speciesId = 308, nationalDex = 308, name = "Medicham", megaName = "Mega Medicham",
        stoneItemId = 565, stoneName = "Medichamite",
        location = "Route 11", region = "KANTO", level = 48,
        areaHint = "Focusing its aura along Route 11 east of Vermilion City.",
    ),
    MegaSpec(
        index = 27, speciesId = 310, nationalDex = 310, name = "Manectric", megaName = "Mega Manectric",
        stoneItemId = 566, stoneName = "Manectite",
        location = "Power Plant", region = "KANTO", level = 50,
        areaHint = "Crackling with static energy at the Kanto Power Plant.",
    ),
    MegaSpec(
        index = 28, speciesId = 319, nationalDex = 319, name = "Sharpedo", megaName = "Mega Sharpedo",
        stoneItemId = 567, stoneName = "Sharpedonite",
        location = "Route 47", region = "JOHTO", level = 55,
        areaHint = "Circling the rugged cliffs and waterfalls of Route 47 near Cianwood.",
    ),
    MegaSpec(
        index = 29, speciesId = 323, nationalDex = 323, name = "Camerupt", megaName = "Mega Camerupt",
        stoneItemId = 568, stoneName = "Cameruptite",
        location = "Route 16", region = "KANTO", level = 54,
        areaHint = "Resting west of Celadon City along Route 16.",
    ),
    MegaSpec(
        index = 30, speciesId = 334, nationalDex = 334, name = "Altaria", megaName = "Mega Altaria",
        stoneItemId = 569, stoneName = "Altarianite",
        location = "Route 48", region = "JOHTO", level = 58,
        areaHint = "Gliding over the mountain meadows of Route 48 approaching the Safari Zone.",
    ),
    MegaSpec(
        index = 31, speciesId = 354, nationalDex = 354, name = "Banette", megaName = "Mega Banette",
        stoneItemId = 570, stoneName = "Banettite",
        location = "Route 18", region = "KANTO", level = 50,
        areaHint = "Haunting the quiet stretch of Route 18 west of Fuchsia City.",
    ),
    MegaSpec(
        index = 32, speciesId = 359, nationalDex = 359, name = "Absol", megaName = "Mega Absol",
        stoneItemId = 571, stoneName = "Absolite",
        location = "Route 43", region = "JOHTO", level = 62,
        areaHint = "Standing watch along Route 43 leading up to the Lake of Rage.",
    ),
    MegaSpec(
        index = 33, speciesId = 362, nationalDex = 362, name = "Glalie", megaName = "Mega Glalie",
        stoneItemId = 572, stoneName = "Glalitite",
        location = "Ice Path", region = "JOHTO", level = 56,
        areaHint = "Floating in the frozen chambers of Johto's Ice Path.",
    ),
    MegaSpec(
        index = 34, speciesId = 373, nationalDex = 373, name = "Salamence", megaName = "Mega Salamence",
        stoneItemId = 573, stoneName = "Salamencite",
        location = "Route 25", region = "KANTO", level = 76,
        rocketGuarded = true, rocketGuardFlag = 0x0AF2,
        rocketGuardHint = "Team Rocket Ace Drako blocks the cape trail on Route 25.",
        areaHint = "Defeat Rocket Ace Drako along Route 25 near Cerulean Cape to face Salamence.",
    ),
    MegaSpec(
        index = 35, speciesId = 376, nationalDex = 376, name = "Metagross", megaName = "Mega Metagross",
        stoneItemId = 574, stoneName = "Metagrossite",
        location = "Mt. Moon B2F", region = "KANTO", level = 78,
        rocketGuarded = true, rocketGuardFlag = 0x0AF4,
        rocketGuardHint = "Team Rocket Cyber-Tech Nova guards the deep chamber of Mt. Moon B2F.",
        areaHint = "Defeat Cyber-Tech Nova inside Mt. Moon B2F to challenge Metagross.",
    ),
    MegaSpec(
        index = 36, speciesId = 380, nationalDex = 380, name = "Latias", megaName = "Mega Latias",
        stoneItemId = 575, stoneName = "Latiasite",
        location = "Route 27", region = "JOHTO", level = 75,
        areaHint = "Hovering along the scenic cliffs of Route 27 east of New Bark Town.",
    ),
    MegaSpec(
        index = 37, speciesId = 381, nationalDex = 381, name = "Latios", megaName = "Mega Latios",
        stoneItemId = 576, stoneName = "Latiosite",
        location = "Route 26", region = "KANTO", level = 75,
        areaHint = "Soaring along the steep trail of Route 26 heading toward the Pokemon League.",
    ),
    MegaSpec(
        index = 38, speciesId = 428, nationalDex = 428, name = "Lopunny", megaName = "Mega Lopunny",
        stoneItemId = 577, stoneName = "Lopunnite",
        location = "Route 46", region = "JOHTO", level = 40,
        areaHint = "Bounding across the quiet hills of Route 46 north of Route 29.",
    ),
    MegaSpec(
        index = 39, speciesId = 445, nationalDex = 445, name = "Garchomp", megaName = "Mega Garchomp",
        stoneItemId = 578, stoneName = "Garchompite",
        location = "Victory Road", region = "KANTO", level = 78,
        rocketGuarded = true, rocketGuardFlag = 0x0AF5,
        rocketGuardHint = "Team Rocket Warden Rex guards the cavern pass inside Victory Road.",
        areaHint = "Defeat Rocket Warden Rex in Victory Road to challenge Garchomp.",
    ),
    MegaSpec(
        index = 40, speciesId = 448, nationalDex = 448, name = "Lucario", megaName = "Mega Lucario",
        stoneItemId = 579, stoneName = "Lucarionite",
        location = "Route 22", region = "KANTO", level = 72,
        rocketGuarded = true, rocketGuardFlag = 0x0AF1,
        rocketGuardHint = "Team Rocket Striker Zane blocks the League gate path on Route 22.",
        areaHint = "Defeat Rocket Striker Zane west of Viridian City on Route 22 to reach Lucario.",
    ),
    MegaSpec(
        index = 41, speciesId = 460, nationalDex = 460, name = "Abomasnow", megaName = "Mega Abomasnow",
        stoneItemId = 580, stoneName = "Abomasite",
        location = "Route 44", region = "JOHTO", level = 58,
        areaHint = "Towering beside the chilly ponds of Route 44 east of Mahogany Town.",
    ),
    MegaSpec(
        index = 42, speciesId = 475, nationalDex = 475, name = "Gallade", megaName = "Mega Gallade",
        stoneItemId = 581, stoneName = "Galladite",
        location = "Indigo Plateau", region = "KANTO", level = 68,
        areaHint = "Standing ready on the grounds of Indigo Plateau outside the Pokemon League.",
    ),
    MegaSpec(
        index = 43, speciesId = 581, nationalDex = 531, name = "Audino", megaName = "Mega Audino",
        stoneItemId = 582, stoneName = "Audinite",
        location = "Route 1", region = "KANTO", level = 38,
        areaHint = "Listening for footsteps in the northern grass of Route 1.",
    ),
    MegaSpec(
        index = 44, speciesId = 769, nationalDex = 719, name = "Diancie", megaName = "Mega Diancie",
        stoneItemId = 583, stoneName = "Diancite",
        location = "Dragon's Den", region = "JOHTO", level = 80,
        areaHint = "Shimmering like pink diamond deep inside Blackthorn's Dragon's Den.",
    ),
    MegaSpec(
        index = 45, speciesId = 384, nationalDex = 384, name = "Rayquaza", megaName = "Mega Rayquaza",
        stoneItemId = 270, stoneName = "Dragon Ascent (Life Orb)",
        location = "Route 28", region = "KANTO", level = 85,
        rocketGuarded = true, rocketGuardFlag = 0x0AF6,
        rocketGuardHint = "Team Rocket Sentinel Vesper holds the high mountain pass on Route 28.",
        areaHint = "Defeat Sentinel Vesper on Route 28 to face Rayquaza (learns Dragon Ascent + awards Life Orb).",
    ),
)
