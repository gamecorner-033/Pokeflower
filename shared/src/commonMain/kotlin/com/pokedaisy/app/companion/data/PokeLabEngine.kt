package com.pokedaisy.app.companion.data

/**
 * PF-3B — PokeLab: In-game-currency PKHeX-inspired Pokémon editor for
 * HeartGold Reloaded (Gen 4) and Boundless Black 2 (Gen 5).
 *
 * Every modification deducts real in-game Pokédollars directly from live RAM,
 * respects badge progression gates, enforces legal EV (<= 252 / <= 510 total)
 * and IV (0..31) caps, recalculates full PK4/PK5 encryption & CRC16 checksums,
 * and marks the PC Box dirty so the next in-game Save flushes it cleanly.
 */
enum class PokeLabStat(val label: String, val ivShift: Int) {
    HP("HP", 0),
    ATK("Atk", 5),
    DEF("Def", 10),
    SPD("Spd", 15),
    SPA("SpA", 20),
    SPDEF("SpD", 25),
}

val POKELAB_NATURES: List<String> = listOf(
    "Hardy", "Lonely", "Brave", "Adamant", "Naughty",
    "Bold", "Docile", "Relaxed", "Impish", "Lax",
    "Timid", "Hasty", "Serious", "Jolly", "Naive",
    "Modest", "Mild", "Quiet", "Bashful", "Rash",
    "Calm", "Gentle", "Sassy", "Careful", "Quirky",
)

val POKELAB_BALLS: List<Pair<Int, String>> = listOf(
    4 to "Poké Ball",
    3 to "Great Ball",
    2 to "Ultra Ball",
    12 to "Premier Ball",
    11 to "Luxury Ball",
    13 to "Dusk Ball",
    14 to "Heal Ball",
    15 to "Quick Ball",
    7 to "Net Ball",
    8 to "Dive Ball",
    10 to "Timer Ball",
    1 to "Master Ball",
)

sealed class PokeLabAction(val title: String, val costMoney: Long, val minBadges: Int) {
    data class SetNature(val nature: Int) :
        PokeLabAction("Nature Mint (${POKELAB_NATURES.getOrElse(nature) { "?" }})", 15_000L, 3)

    data object ResetEvs :
        PokeLabAction("EV Reset (All → 0)", 5_000L, 0)

    data class BoostEv(val stat: PokeLabStat, val amount: Int = 100) :
        PokeLabAction("EV Boost ${stat.label} (+$amount)", 5_000L, 0)

    data class HyperTrainIv(val stat: PokeLabStat) :
        PokeLabAction("Hyper Train ${stat.label} → 31", 25_000L, 8)

    data class SetPokeBall(val ballId: Int, val ballName: String) :
        PokeLabAction("Poké Ball → $ballName", 2_000L, 0)

    data object MaxFriendship :
        PokeLabAction("Max Friendship (255)", 5_000L, 0)

    data object ShinyPolish :
        PokeLabAction("Shiny Polish ★", 100_000L, 8)
}

data class PokeLabResult(
    val ok: Boolean,
    val message: String,
    val newMoney: Long? = null,
)

enum class PokeGenEvPreset(
    val label: String,
    val hp: Int,
    val atk: Int,
    val def: Int,
    val spd: Int,
    val spa: Int,
    val spdef: Int,
) {
    CLEAN("0 EVs", 0, 0, 0, 0, 0, 0),
    PHYS_SWEEP("252 Atk/Spd", 4, 252, 0, 252, 0, 0),
    SPEC_SWEEP("252 SpA/Spd", 4, 0, 0, 252, 252, 0),
    BULKY_ATK("252 HP/Atk", 252, 252, 0, 0, 0, 4),
    BULKY_SPA("252 HP/SpA", 252, 0, 0, 0, 252, 4),
    PHYS_WALL("252 HP/Def", 252, 0, 252, 0, 0, 4),
    SPEC_WALL("252 HP/SpD", 252, 0, 4, 0, 0, 252),
}

data class PokeGenSpec(
    val nationalSpecies: Int = 25,
    val level: Int = 50,
    val nature: Int = 3, // Adamant
    val shiny: Boolean = false,
    val ivHp: Int = 31,
    val ivAtk: Int = 31,
    val ivDef: Int = 31,
    val ivSpd: Int = 31,
    val ivSpAtk: Int = 31,
    val ivSpDef: Int = 31,
    val evHp: Int = 0,
    val evAtk: Int = 0,
    val evDef: Int = 0,
    val evSpd: Int = 0,
    val evSpAtk: Int = 0,
    val evSpDef: Int = 0,
    val pokeball: Int = 4,
    val ability: Int = 1,
    val heldItem: Int = 0,
    val moves: IntArray = intArrayOf(33, 98, 182, 216), // Tackle, Quick Attack, Protect, Return
    val nickname: String = "",
    val otName: String = "PokeFlower",
    val otId: Int = 13370,
    val secretId: Int = 42069,
    val friendship: Int = 255,
    val form: Int = 0,
    val hiddenAbility: Boolean = false,
    val seed: Long = 0x5046_4745L,
)

data class PokeGenResult(
    val mon: PfMon,
    val rawBytes: ByteArray,
    val legality: PfLegalityReport,
)

object PokeLabEngine {
    private const val GEN4_MAIN_RAM_LO = 0x0200_0000L
    private const val GEN4_MAIN_RAM_HI = 0x0240_0000L
    private const val PK_SIZE = 0x88

    private fun rU8(b: ByteArray, o: Int): Int = b[o].toInt() and 0xFF
    private fun rU32(b: ByteArray, o: Int): Long =
        rU8(b, o).toLong() or
            (rU8(b, o + 1).toLong() shl 8) or
            (rU8(b, o + 2).toLong() shl 16) or
            (rU8(b, o + 3).toLong() shl 24)

    private fun wU32Bytes(v: Long): ByteArray = byteArrayOf(
        (v and 0xFFL).toByte(),
        ((v ushr 8) and 0xFFL).toByte(),
        ((v ushr 16) and 0xFFL).toByte(),
        ((v ushr 24) and 0xFFL).toByte(),
    )

    fun ivOf(mon: PfMon, stat: PokeLabStat): Int = ((mon.ivWord ushr stat.ivShift) and 0x1FL).toInt()

    fun evOf(mon: PfMon, stat: PokeLabStat): Int = when (stat) {
        PokeLabStat.HP -> mon.evHp
        PokeLabStat.ATK -> mon.evAtk
        PokeLabStat.DEF -> mon.evDef
        PokeLabStat.SPD -> mon.evSpd
        PokeLabStat.SPA -> mon.evSpAtk
        PokeLabStat.SPDEF -> mon.evSpDef
    }

    fun totalEvs(mon: PfMon): Int =
        mon.evHp + mon.evAtk + mon.evDef + mon.evSpd + mon.evSpAtk + mon.evSpDef

    private fun findPidForNatureAndShiny(
        basePid: Long,
        otId: Int,
        secretId: Int,
        targetNature: Int,
        wantShiny: Boolean,
    ): Long {
        val idXor = (otId xor secretId) and 0xFFFF
        val startHi = ((basePid ushr 16) and 0xFFFFL).toInt()
        for (step in 0 until 65536) {
            val hi = (startHi + step) and 0xFFFF
            if (wantShiny) {
                val loBase = idXor xor hi
                for (delta in 0 until 8) {
                    val lo = (loBase xor delta) and 0xFFFF
                    val pid = ((hi.toLong() and 0xFFFFL) shl 16) or (lo.toLong() and 0xFFFFL)
                    if ((pid % 25L).toInt() == targetNature) return pid
                }
            } else {
                val lo = ((basePid and 0xFFFFL).toInt() + step) and 0xFFFF
                val pid = ((hi.toLong() and 0xFFFFL) shl 16) or (lo.toLong() and 0xFFFFL)
                val isShiny = ((idXor xor hi xor lo) and 0xFFFF) < 8
                if (!isShiny && (pid % 25L).toInt() == targetNature) return pid
            }
        }
        return basePid
    }

    /** Pure transform of [mon] under [action]; returns `(updatedMon, null)` or `(null, errorReason)`. */
    fun transform(mon: PfMon, action: PokeLabAction, isGen5: Boolean): Pair<PfMon?, String?> {
        if (mon.isEgg) return null to "Eggs cannot be modified in PokeLab."
        return when (action) {
            is PokeLabAction.SetNature -> {
                val n = action.nature.coerceIn(0, 24)
                if (isGen5) {
                    mon.copy(nature = n) to null
                } else {
                    val newPid = findPidForNatureAndShiny(mon.personality, mon.otId, mon.secretId, n, mon.shiny)
                    mon.copy(personality = newPid, nature = n) to null
                }
            }

            PokeLabAction.ResetEvs -> {
                if (totalEvs(mon) == 0) return null to "EVs are already all 0."
                mon.copy(evHp = 0, evAtk = 0, evDef = 0, evSpd = 0, evSpAtk = 0, evSpDef = 0) to null
            }

            is PokeLabAction.BoostEv -> {
                val cur = evOf(mon, action.stat)
                val total = totalEvs(mon)
                val remaining = (510 - total).coerceAtLeast(0)
                val statRoom = (252 - cur).coerceAtLeast(0)
                val add = minOf(action.amount, statRoom, remaining)
                if (add <= 0) return null to "${action.stat.label} EV is already maxed (or 510 total EV cap reached)."
                val next = cur + add
                val updated = when (action.stat) {
                    PokeLabStat.HP -> mon.copy(evHp = next)
                    PokeLabStat.ATK -> mon.copy(evAtk = next)
                    PokeLabStat.DEF -> mon.copy(evDef = next)
                    PokeLabStat.SPD -> mon.copy(evSpd = next)
                    PokeLabStat.SPA -> mon.copy(evSpAtk = next)
                    PokeLabStat.SPDEF -> mon.copy(evSpDef = next)
                }
                updated to null
            }

            is PokeLabAction.HyperTrainIv -> {
                if (ivOf(mon, action.stat) >= 31) return null to "${action.stat.label} IV is already 31!"
                val mask = 0x1FL shl action.stat.ivShift
                val newIvWord = (mon.ivWord and mask.inv()) or (31L shl action.stat.ivShift)
                mon.copy(ivWord = newIvWord) to null
            }

            is PokeLabAction.SetPokeBall -> {
                if (mon.pokeball == action.ballId) return null to "Already in a ${action.ballName}."
                mon.copy(pokeball = action.ballId) to null
            }

            PokeLabAction.MaxFriendship -> {
                if (mon.friendship >= 255) return null to "Friendship is already maxed (255)."
                mon.copy(friendship = 255) to null
            }

            PokeLabAction.ShinyPolish -> {
                if (mon.shiny) return null to "This Pokémon is already Shiny ★!"
                val targetNature = if (isGen5) mon.nature else (mon.personality % 25L).toInt()
                val newPid = findPidForNatureAndShiny(mon.personality, mon.otId, mon.secretId, targetNature, wantShiny = true)
                mon.copy(personality = newPid) to null
            }
        }
    }

    /** Atomically verifies badges & Pokédollars, edits the Gen 4 PC Box slot, deducts money, and marks box dirty. */
    fun applyGen4(
        cfg: Gen4Config,
        calls: GameCalls,
        box: Int,
        slot: Int,
        expectedPersonality: Long,
        badges: Int,
        action: PokeLabAction,
    ): PokeLabResult {
        if (badges < action.minBadges) {
            return PokeLabResult(false, "Requires ${action.minBadges} Badges (you have $badges).")
        }
        val ptr = rU32(calls.read(cfg.saveDataPtr, 4), 0)
        if (ptr !in GEN4_MAIN_RAM_LO until GEN4_MAIN_RAM_HI) {
            return PokeLabResult(false, "Save data not loaded in RAM.")
        }
        val body = ptr + cfg.bodyOff
        val moneyAddr = body + cfg.trainerOff + 0x14L
        val curMoney = rU32(calls.read(moneyAddr, 4), 0)
        if (curMoney > 999_999L) return PokeLabResult(false, "Could not read live Pokédollars.")
        if (curMoney < action.costMoney) {
            return PokeLabResult(false, "Need ₽${action.costMoney} (you have ₽$curMoney).")
        }

        // Read & verify the target PC slot via existing Gen4PcOnline layout
        val raw = takeGen4PcOnlineSlot(cfg, calls, box, slot, expectedPersonality)
            ?: return PokeLabResult(false, "Pokémon moved or slot changed. Re-open PokeLab.")

        val decoded = CrossGameMon.decodePk4(raw, HubGameId.HGRELOADED)
        if (decoded == null) {
            placeGen4PcOnlineMon(cfg, calls, raw, box, slot)
            return PokeLabResult(false, "Could not decode PK4 data.")
        }

        val (updated, err) = transform(decoded, action, isGen5 = false)
        if (updated == null) {
            placeGen4PcOnlineMon(cfg, calls, raw, box, slot)
            return PokeLabResult(false, err ?: "Modification not applicable.")
        }

        val encoded = CrossGameMon.encodePk4(updated, HubGameId.HGRELOADED)
        val placed = placeGen4PcOnlineMon(cfg, calls, encoded, box, slot)
        if (placed == null) {
            placeGen4PcOnlineMon(cfg, calls, raw, box, slot)
            return PokeLabResult(false, "Failed to write updated Pokémon to PC Box.")
        }

        val newMoney = (curMoney - action.costMoney).coerceAtLeast(0L)
        calls.write(moneyAddr, wU32Bytes(newMoney))
        return PokeLabResult(true, "${action.title} applied! Spent ₽${action.costMoney}. Save in-game.", newMoney)
    }

    /** Atomically verifies badges & Pokédollars, edits the Gen 5 PC Box slot, and deducts money. */
    fun applyGen5(
        cfg: Gen5Config,
        calls: GameCalls,
        box: Int,
        slot: Int,
        expectedPersonality: Long,
        badges: Int,
        action: PokeLabAction,
    ): PokeLabResult {
        if (badges < action.minBadges) {
            return PokeLabResult(false, "Requires ${action.minBadges} Badges (you have $badges).")
        }
        val img = gen5Image({ a, n -> calls.read(a, n) }, cfg)
        if (img < 0) return PokeLabResult(false, "Save data not loaded in RAM.")

        val moneyAddr = img + cfg.moneyOff
        val curMoney = rU32(calls.read(moneyAddr, 4), 0)
        if (curMoney > 9_999_999L) return PokeLabResult(false, "Could not read live Pokédollars.")
        if (curMoney < action.costMoney) {
            return PokeLabResult(false, "Need ₽${action.costMoney} (you have ₽$curMoney).")
        }

        val raw = takeGen5PcOnlineSlot(cfg, calls, box, slot, expectedPersonality)
            ?: return PokeLabResult(false, "Pokémon moved or slot changed. Re-open PokeLab.")

        val decoded = CrossGameMon.decodePk5(raw, HubGameId.BOUNDLESS_BLACK2)
        if (decoded == null) {
            placeGen5PcOnlineMon(cfg, calls, raw, box, slot)
            return PokeLabResult(false, "Could not decode PK5 data.")
        }

        val (updated, err) = transform(decoded, action, isGen5 = true)
        if (updated == null) {
            placeGen5PcOnlineMon(cfg, calls, raw, box, slot)
            return PokeLabResult(false, err ?: "Modification not applicable.")
        }

        val encoded = CrossGameMon.encodePk5(updated, HubGameId.BOUNDLESS_BLACK2)
        val placed = placeGen5PcOnlineMon(cfg, calls, encoded, box, slot)
        if (placed == null) {
            placeGen5PcOnlineMon(cfg, calls, raw, box, slot)
            return PokeLabResult(false, "Failed to write updated Pokémon to PC Box.")
        }

        val newMoney = (curMoney - action.costMoney).coerceAtLeast(0L)
        calls.write(moneyAddr, wU32Bytes(newMoney))
        return PokeLabResult(true, "${action.title} applied! Spent ₽${action.costMoney}. Save in-game.", newMoney)
    }

    /** Restricted / Mythical national dex species (+₽25,000 tier). */
    private val MYTHICAL_OR_RESTRICTED: Set<Int> = setOf(
        150, 151, 249, 250, 251, 382, 383, 384, 385, 386,
        483, 484, 487, 489, 490, 491, 492, 493, 494,
        643, 644, 646, 647, 648, 649,
        716, 717, 718, 719, 720, 721,
        789, 790, 791, 792, 800, 801, 802, 807, 808, 809,
        888, 889, 890, 893, 898,
        1007, 1008, 1024, 1025,
    )

    /** Sub-legendary, Pseudo-legendary, Ultra Beast & Paradox species (+₽15,000 tier). */
    private val SUBLEGEND_OR_PSEUDO: Set<Int> = setOf(
        144, 145, 146, 147, 148, 149,
        243, 244, 245, 246, 247, 248,
        371, 372, 373, 374, 375, 376, 377, 378, 379, 380, 381,
        443, 444, 445, 480, 481, 482, 485, 486, 488,
        633, 634, 635, 638, 639, 640, 641, 642, 645,
        704, 705, 706, 772, 773, 782, 783, 784, 785, 786, 787, 788,
        793, 794, 795, 796, 797, 798, 799, 803, 804, 805, 806,
        885, 886, 887, 891, 892, 894, 895, 896, 897, 905,
        984, 985, 986, 987, 988, 989, 990, 991, 992, 993, 994, 995,
        996, 997, 998, 1001, 1002, 1003, 1004, 1005, 1006, 1009, 1010,
        1014, 1015, 1016, 1017, 1020, 1021, 1022, 1023,
    )

    /**
     * Dynamic in-game Pokédollar cost for PokeStore Generator (₽50,000 – ₽125,000)
     * scaling with species tier, level, 6×31 IVs, Hidden Ability, trained EVs, and Shiny status.
     */
    fun calculateGenerateCost(spec: PokeGenSpec): Long {
        var total = 50_000L
        val sp = spec.nationalSpecies
        if (sp in MYTHICAL_OR_RESTRICTED) total += 25_000L
        else if (sp in SUBLEGEND_OR_PSEUDO) total += 15_000L

        total += when {
            spec.level >= 80 -> 15_000L
            spec.level >= 50 -> 10_000L
            spec.level >= 25 -> 5_000L
            else -> 0L
        }

        val perfectIvs = spec.ivHp >= 31 && spec.ivAtk >= 31 && spec.ivDef >= 31 &&
            spec.ivSpd >= 31 && spec.ivSpAtk >= 31 && spec.ivSpDef >= 31
        if (perfectIvs) total += 10_000L
        if (spec.hiddenAbility) total += 10_000L
        val hasEvs = spec.evHp + spec.evAtk + spec.evDef + spec.evSpd + spec.evSpAtk + spec.evSpDef > 0
        if (hasEvs) total += 5_000L
        if (spec.shiny) total += 20_000L

        return total.coerceIn(50_000L, 125_000L)
    }

    fun generateCostBreakdown(spec: PokeGenSpec): String {
        val parts = ArrayList<String>()
        parts += "Base 50k"
        val sp = spec.nationalSpecies
        if (sp in MYTHICAL_OR_RESTRICTED) parts += "Legend +25k"
        else if (sp in SUBLEGEND_OR_PSEUDO) parts += "Rare +15k"
        when {
            spec.level >= 80 -> parts += "Lv80+ +15k"
            spec.level >= 50 -> parts += "Lv50+ +10k"
            spec.level >= 25 -> parts += "Lv25+ +5k"
        }
        val perfectIvs = spec.ivHp >= 31 && spec.ivAtk >= 31 && spec.ivDef >= 31 &&
            spec.ivSpd >= 31 && spec.ivSpAtk >= 31 && spec.ivSpDef >= 31
        if (perfectIvs) parts += "6×31 +10k"
        if (spec.hiddenAbility) parts += "HA +10k"
        if (spec.evHp + spec.evAtk + spec.evDef + spec.evSpd + spec.evSpAtk + spec.evSpDef > 0) parts += "EVs +5k"
        if (spec.shiny) parts += "Shiny +20k"
        return parts.joinToString(" · ")
    }

    /** Atomically deducts [cost] Pokédollars from live Gen 4 save RAM (or refunds if cost < 0). */
    fun spendMoneyGen4(cfg: Gen4Config, calls: GameCalls, cost: Long): PokeLabResult {
        val ptr = rU32(calls.read(cfg.saveDataPtr, 4), 0)
        if (ptr !in GEN4_MAIN_RAM_LO until GEN4_MAIN_RAM_HI) {
            return PokeLabResult(false, "Save data not loaded in RAM.")
        }
        val moneyAddr = ptr + cfg.bodyOff + cfg.trainerOff + 0x14L
        val curMoney = rU32(calls.read(moneyAddr, 4), 0)
        if (curMoney > 999_999L) return PokeLabResult(false, "Could not read live Pokédollars.")
        if (cost > 0L && curMoney < cost) {
            return PokeLabResult(false, "Need ₽$cost (you have ₽$curMoney).")
        }
        val newMoney = (curMoney - cost).coerceIn(0L, 999_999L)
        calls.write(moneyAddr, wU32Bytes(newMoney))
        return PokeLabResult(true, if (cost >= 0L) "Spent ₽$cost." else "Refunded ₽${-cost}.", newMoney)
    }

    /** Atomically deducts [cost] Pokédollars from live Gen 5 save RAM (or refunds if cost < 0). */
    fun spendMoneyGen5(cfg: Gen5Config, calls: GameCalls, cost: Long): PokeLabResult {
        val img = gen5Image({ a, n -> calls.read(a, n) }, cfg)
        if (img < 0) return PokeLabResult(false, "Save data not loaded in RAM.")
        val moneyAddr = img + cfg.moneyOff
        val curMoney = rU32(calls.read(moneyAddr, 4), 0)
        if (curMoney > 9_999_999L) return PokeLabResult(false, "Could not read live Pokédollars.")
        if (cost > 0L && curMoney < cost) {
            return PokeLabResult(false, "Need ₽$cost (you have ₽$curMoney).")
        }
        val newMoney = (curMoney - cost).coerceIn(0L, 9_999_999L)
        calls.write(moneyAddr, wU32Bytes(newMoney))
        return PokeLabResult(true, if (cost >= 0L) "Spent ₽$cost." else "Refunded ₽${-cost}.", newMoney)
    }

    /**
     * Forges a brand-new, legal Gen 4 (`PK4`) or Gen 5 (`PK5`) Pokémon from scratch
     * ready to place directly into an in-game PC Box or deposit into PokeStore.
     */
    fun generateMon(spec: PokeGenSpec, targetGame: String): PokeGenResult {
        val isGen5 = HubGameId.isGen5(targetGame)
        val sp = spec.nationalSpecies.coerceIn(1, 1025)
        val lvl = spec.level.coerceIn(1, 100)
        val nat = spec.nature.coerceIn(0, 24)
        val tid = spec.otId and 0xFFFF
        val sid = spec.secretId and 0xFFFF
        val basePid = (spec.seed xor (sp.toLong() * 0x9E37_79B9L) xor (lvl.toLong() shl 16)) and 0xFFFF_FFFFL
        val pid = findPidForNatureAndShiny(basePid, tid, sid, nat, spec.shiny)

        // Clamp EVs cleanly to <= 252 each and <= 510 total
        val rawEvs = intArrayOf(
            spec.evHp.coerceIn(0, 252),
            spec.evAtk.coerceIn(0, 252),
            spec.evDef.coerceIn(0, 252),
            spec.evSpd.coerceIn(0, 252),
            spec.evSpAtk.coerceIn(0, 252),
            spec.evSpDef.coerceIn(0, 252),
        )
        var remain = 510
        for (i in rawEvs.indices) {
            val use = minOf(rawEvs[i], remain)
            rawEvs[i] = use
            remain -= use
        }

        val cleanNick = spec.nickname.trim().take(10)
        val isNick = cleanNick.isNotEmpty()
        var ivWord = (spec.ivHp.coerceIn(0, 31).toLong() and 0x1FL) or
            ((spec.ivAtk.coerceIn(0, 31).toLong() and 0x1FL) shl 5) or
            ((spec.ivDef.coerceIn(0, 31).toLong() and 0x1FL) shl 10) or
            ((spec.ivSpd.coerceIn(0, 31).toLong() and 0x1FL) shl 15) or
            ((spec.ivSpAtk.coerceIn(0, 31).toLong() and 0x1FL) shl 20) or
            ((spec.ivSpDef.coerceIn(0, 31).toLong() and 0x1FL) shl 25)
        if (isNick) ivWord = ivWord or (1L shl 31)

        val cleanMoves = IntArray(4)
        val seen = HashSet<Int>()
        var mOut = 0
        for (mv in spec.moves) {
            if (mv in 1..920 && seen.add(mv) && mOut < 4) {
                cleanMoves[mOut++] = mv
            }
        }
        if (mOut == 0) cleanMoves[0] = 33 // Tackle fallback
        val pp = IntArray(4) { if (cleanMoves[it] > 0) 20 else 0 }
        val ppUps = IntArray(4)

        val exp = if (lvl <= 1) 0L else lvl.toLong() * lvl.toLong() * lvl.toLong()
        val mon = PfMon(
            personality = pid,
            nationalSpecies = sp,
            heldItem = spec.heldItem.coerceAtLeast(0),
            otId = tid,
            secretId = sid,
            experience = exp,
            friendship = spec.friendship.coerceIn(0, 255),
            ability = spec.ability.coerceIn(1, 310),
            language = 2, // English
            evHp = rawEvs[0],
            evAtk = rawEvs[1],
            evDef = rawEvs[2],
            evSpd = rawEvs[3],
            evSpAtk = rawEvs[4],
            evSpDef = rawEvs[5],
            moves = cleanMoves,
            pp = pp,
            ppUps = ppUps,
            ivWord = ivWord,
            fatefulGenderForm = (spec.form.coerceIn(0, 31) shl 3),
            nature = nat,
            nickname = cleanNick,
            otName = spec.otName.trim().ifEmpty { "PokeFlower" }.take(7),
            originGame = if (isGen5) 23 else 7, // Black 2 (23) / HeartGold (7)
            metLocation = if (isGen5) 6 else 138, // Aspertia / New Bark
            metLevel = lvl,
            pokeball = spec.pokeball.coerceIn(1, 27),
            otGender = 0,
            hiddenAbility = spec.hiddenAbility,
        )
        val raw = if (isGen5) {
            CrossGameMon.encodePk5(mon, targetGame)
        } else {
            CrossGameMon.encodePk4(mon, targetGame)
        }
        val report = PfLegalityEngine.validate(mon, targetGame)
        return PokeGenResult(mon = mon, rawBytes = raw, legality = report)
    }
}
