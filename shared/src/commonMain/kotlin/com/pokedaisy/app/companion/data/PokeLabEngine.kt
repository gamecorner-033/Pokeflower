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
}
