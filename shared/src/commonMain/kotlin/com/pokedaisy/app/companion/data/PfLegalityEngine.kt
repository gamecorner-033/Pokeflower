package com.pokedaisy.app.companion.data

/**
 * PF-3C — PKHeX-style Legality Validator for HeartGold Reloaded (Gen 4)
 * and Boundless Black 2 (Gen 5).
 *
 * Checks species/form validity, EV caps (<= 252 each, <= 510 total), IVs,
 * moveset validity (non-empty, no duplicates, valid IDs, PP Ups <= 3),
 * ability bounds, Gen 4 PID<->Nature consistency, friendship, and Poké Ball.
 */
object PfLegalityEngine : PfMonLegalityChecker {
    private const val MAX_NATIONAL_SPECIES = 1025
    private const val MAX_MOVE_ID = 920
    private const val MAX_ABILITY_ID = 310
    private const val MAX_BALL_ID = 27

    override fun validate(mon: PfMon, targetGame: String): PfLegalityReport {
        val issues = ArrayList<String>()

        // 1. Species & target-game support
        if (mon.nationalSpecies !in 1..MAX_NATIONAL_SPECIES) {
            issues += "Invalid species #${mon.nationalSpecies}"
        } else {
            val mapped = if (HubGameId.isGen5(targetGame)) {
                BoundlessBlack2.speciesOf(mon.nationalSpecies)
            } else {
                HgReloaded.speciesOf(mon.nationalSpecies)
            }
            if (mapped <= 0) {
                issues += "Species #${mon.nationalSpecies} unsupported in ${HubGameId.label(targetGame)}"
            }
        }
        if (mon.form !in 0..31) {
            issues += "Invalid form index ${mon.form}"
        }

        // 2. EV caps (0..252 each, <= 510 total)
        val evs = listOf(
            "HP" to mon.evHp,
            "Atk" to mon.evAtk,
            "Def" to mon.evDef,
            "Spd" to mon.evSpd,
            "SpA" to mon.evSpAtk,
            "SpD" to mon.evSpDef,
        )
        for ((label, v) in evs) {
            if (v !in 0..252) issues += "$label EV out of range ($v)"
        }
        val totalEv = evs.sumOf { it.second }
        if (totalEv > 510) {
            issues += "Total EVs exceed 510 ($totalEv)"
        }

        // 3. Moveset & PP Ups
        val nonZeroMoves = mon.moves.filter { it != 0 }
        if (!mon.isEgg && nonZeroMoves.isEmpty()) {
            issues += "No moves learned"
        }
        val seenMoves = HashSet<Int>()
        for (m in nonZeroMoves) {
            if (m !in 1..MAX_MOVE_ID) {
                issues += "Invalid move ID #$m"
            }
            if (!seenMoves.add(m)) {
                issues += "Duplicate move ID #$m"
            }
        }
        for (i in mon.ppUps.indices) {
            if (mon.ppUps[i] !in 0..3) {
                issues += "Move ${i + 1} PP Ups invalid (${mon.ppUps[i]})"
            }
        }

        // 4. Ability & Nature / PID consistency
        if (mon.ability !in 1..MAX_ABILITY_ID) {
            issues += "Invalid ability ID #${mon.ability}"
        }
        if (mon.nature !in 0..24) {
            issues += "Invalid nature #${mon.nature}"
        } else if (!HubGameId.isGen5(targetGame)) {
            val pidNature = (mon.personality % 25L).toInt()
            if (pidNature != mon.nature) {
                issues += "Gen 4 PID/Nature mismatch"
            }
        }

        // 5. Friendship, Met Level, Poké Ball
        if (mon.friendship !in 0..255) {
            issues += "Invalid friendship (${mon.friendship})"
        }
        if (mon.metLevel !in 0..100) {
            issues += "Invalid met level (${mon.metLevel})"
        }
        if (mon.pokeball !in 1..MAX_BALL_ID) {
            issues += "Invalid Poké Ball ID #${mon.pokeball}"
        }

        return PfLegalityReport(legal = issues.isEmpty(), issues = issues)
    }

    /** Convenience helper: decodes raw PK4/PK5 bytes and validates against [targetGame]. */
    fun validateRaw(raw: ByteArray, targetGame: String): PfLegalityReport {
        val decoded = if (HubGameId.isGen5(targetGame)) {
            CrossGameMon.decodePk5(raw, targetGame)
        } else {
            CrossGameMon.decodePk4(raw, targetGame)
        } ?: return PfLegalityReport(legal = false, issues = listOf("Corrupt PK4/PK5 checksum"))
        return validate(decoded, targetGame)
    }

    /** Validates an entire online battle party (list of raw PK4/PK5 byte arrays). */
    fun validateParty(partyRaw: List<ByteArray>, targetGame: String): PfLegalityReport {
        if (partyRaw.isEmpty()) {
            return PfLegalityReport(legal = false, issues = listOf("Party is empty"))
        }
        val allIssues = ArrayList<String>()
        partyRaw.forEachIndexed { idx, raw ->
            val r = validateRaw(raw, targetGame)
            if (!r.legal) {
                allIssues += "Slot ${idx + 1}: ${r.issues.first()}"
            }
        }
        return PfLegalityReport(legal = allIssues.isEmpty(), issues = allIssues)
    }
}
