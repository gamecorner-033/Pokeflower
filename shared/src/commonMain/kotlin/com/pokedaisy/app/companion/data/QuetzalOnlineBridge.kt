package com.pokedaisy.app.companion.data

import kotlin.math.cbrt

/**
 * Live Pokémon Quetzal (Alpha 9 v0 / v1 / Alpha 0.8.4) Party + Pokédollar bridge
 * for PokeFlower's Online Hub (GTS, Wonder Trade, Link Trade Rooms, PokeStore Bank/Generator,
 * PokeLab, and Cross-Game Transfers with HeartGold Reloaded & Boundless Black 2).
 *
 * Operates strictly on Quetzal's verified 104-byte plaintext [QUETZAL_PARTY_MON] at
 * `cfg.playerParty` (0x020235CC) and verified XOR-encrypted Pokédollars at
 * `SaveBlock1 + cfg.moneyOff XOR SaveBlock2 + cfg.encryptionKeyOff` — avoiding Quetzal's
 * closed-source compressed PC box format for 100% save safety.
 */
object QuetzalOnlineBridge {
    const val MON_SIZE = 0x68 // 104 bytes
    private const val EWRAM_LO = 0x0200_0000L
    private const val EWRAM_HI = 0x0204_0000L

    private fun rU8(b: ByteArray, o: Int): Int = b[o].toInt() and 0xFF
    private fun rU16(b: ByteArray, o: Int): Int = rU8(b, o) or (rU8(b, o + 1) shl 8)
    private fun rU32(b: ByteArray, o: Int): Long =
        rU8(b, o).toLong() or
            (rU8(b, o + 1).toLong() shl 8) or
            (rU8(b, o + 2).toLong() shl 16) or
            (rU8(b, o + 3).toLong() shl 24)

    private fun wU8(b: ByteArray, o: Int, v: Int) { b[o] = (v and 0xFF).toByte() }
    private fun wU16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }
    private fun wU32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v and 0xFFL).toByte()
        b[o + 1] = ((v ushr 8) and 0xFFL).toByte()
        b[o + 2] = ((v ushr 16) and 0xFFL).toByte()
        b[o + 3] = ((v ushr 24) and 0xFFL).toByte()
    }

    private fun decodeGen3Text(raw: ByteArray, off: Int, maxLen: Int): String = buildString(maxLen) {
        for (i in 0 until maxLen) {
            val c = raw[off + i].toInt() and 0xFF
            if (c == 0xFF) break
            when (c) {
                0x00 -> append(' ')
                in 0xA1..0xAA -> append(('0'.code + (c - 0xA1)).toChar())
                in 0xBB..0xD4 -> append(('A'.code + (c - 0xBB)).toChar())
                in 0xD5..0xEE -> append(('a'.code + (c - 0xD5)).toChar())
                0xAB -> append('!')
                0xAC -> append('?')
                0xAD -> append('.')
                0xAE -> append('-')
                0xB4 -> append('\'')
                0xB8 -> append(',')
                0xBA -> append('/')
                else -> {}
            }
        }
    }.trim()

    private fun encodeGen3Text(text: String, dst: ByteArray, off: Int, maxLen: Int) {
        var i = 0
        for (ch in text) {
            if (i >= maxLen) break
            val code = when (ch) {
                ' ' -> 0x00
                in '0'..'9' -> 0xA1 + (ch - '0')
                in 'A'..'Z' -> 0xBB + (ch - 'A')
                in 'a'..'z' -> 0xD5 + (ch - 'a')
                '!' -> 0xAB
                '?' -> 0xAC
                '.' -> 0xAD
                '-', '_' -> 0xAE
                '\'' -> 0xB4
                ',' -> 0xB8
                '/' -> 0xBA
                else -> 0x00
            }
            dst[off + i] = code.toByte()
            i++
        }
        while (i < maxLen) {
            dst[off + i] = 0xFF.toByte()
            i++
        }
    }

    private fun estimateLevelFromExp(exp: Long): Int {
        if (exp <= 0L) return 1
        // Medium-Fast curve (n^3) approximation used across PokeFlower's cross-game PfMon
        return cbrt(exp.toDouble()).toInt().coerceIn(1, 100)
    }

    private fun natureModifier(nature: Int, statIndex: Int): Int {
        // statIndex: 1=Atk, 2=Def, 3=Spd, 4=SpA, 5=SpD (Gen 3 order)
        val n = nature.coerceIn(0, 24)
        val up = n / 5
        val down = n % 5
        if (up == down) return 10
        // Nature table indices: 0=Atk, 1=Def, 2=Spd, 3=SpA, 4=SpD
        val idx = statIndex - 1
        return when {
            idx == up -> 11
            idx == down -> 9
            else -> 10
        }
    }

    private fun computeStats(
        species: Int,
        level: Int,
        ivWord: Long,
        evs: IntArray,
        nature: Int,
        dex: PokedexTables?,
    ): IntArray {
        val base = dex?.let { runCatching { PokedexSource.baseStats(it, species) }.getOrNull() }
            ?.takeIf { it.size == 6 && it.any { v -> v > 0 } }
            ?: intArrayOf(80, 80, 80, 80, 80, 80)
        // baseStats from PokedexSource is [HP, Atk, Def, Spd, SpA, SpD] (Gen 3 struct order)
        val lv = level.coerceIn(1, 100)
        val ivs = IntArray(6) { ((ivWord ushr (it * 5)) and 0x1FL).toInt() }
        val hp = if (species == 292) 1 else (((2 * base[0] + ivs[0] + evs[0] / 4) * lv) / 100) + lv + 10
        val out = IntArray(6)
        out[0] = hp.coerceIn(1, 999)
        for (s in 1..5) {
            val raw = (((2 * base[s] + ivs[s] + evs[s] / 4) * lv) / 100) + 5
            out[s] = ((raw * natureModifier(nature, s)) / 10).coerceIn(1, 999)
        }
        return out
    }

    /** Decodes a 104-byte plaintext [QUETZAL_PARTY_MON] record into a universal [PfMon]. */
    fun decodeQuetzalPartyMon(raw: ByteArray, off: Int = 0): PfMon? {
        if (raw.size < off + MON_SIZE) return null
        val box = off + 0x28
        val species = rU16(raw, box)
        if (species <= 0 || species > 4000) return null

        val personality = rU32(raw, off)
        val fullOt = rU32(raw, off + 4)
        val otId = (fullOt and 0xFFFFL).toInt()
        val secretId = ((fullOt ushr 16) and 0xFFFFL).toInt()
        val nickname = decodeGen3Text(raw, off + 0x08, 10)
        val language = rU8(raw, off + 0x12).takeIf { it in 1..9 } ?: 2
        val otName = decodeGen3Text(raw, off + 0x14, 7)

        val heldItem = rU16(raw, box + 0x02)
        val exp = rU32(raw, box + 0x04)
        val ppBonuses = rU8(raw, box + 0x08)
        val friendship = rU8(raw, box + 0x09)
        val moves = IntArray(4) { rU16(raw, box + 0x0C + it * 2) }
        val pp = IntArray(4) { rU8(raw, box + 0x14 + it) }
        val ppUps = IntArray(4) { (ppBonuses ushr (it * 2)) and 3 }

        val evHp = rU8(raw, box + 0x18)
        val evAtk = rU8(raw, box + 0x19)
        val evDef = rU8(raw, box + 0x1A)
        val evSpd = rU8(raw, box + 0x1B)
        val evSpAtk = rU8(raw, box + 0x1C)
        val evSpDef = rU8(raw, box + 0x1D)

        val metLocation = rU8(raw, box + 0x25)
        val origins = rU16(raw, box + 0x26)
        val metLevel = (origins and 0x7F).coerceIn(1, 100)
        val pokeball = ((origins ushr 11) and 0x0F).coerceIn(1, 15)
        val otGender = (origins ushr 15) and 1
        val ivWord = rU32(raw, box + 0x28)
        val nature = (personality % 25L).toInt()
        val abilityBit = ((ivWord ushr 31) and 1L).toInt()

        return PfMon(
            personality = personality,
            nationalSpecies = species,
            heldItem = heldItem,
            otId = otId,
            secretId = secretId,
            experience = exp,
            friendship = friendship,
            ability = abilityBit,
            language = language,
            evHp = evHp,
            evAtk = evAtk,
            evDef = evDef,
            evSpd = evSpd,
            evSpAtk = evSpAtk,
            evSpDef = evSpDef,
            moves = moves,
            pp = pp,
            ppUps = ppUps,
            ivWord = ivWord,
            fatefulGenderForm = 0,
            nature = nature,
            nickname = nickname,
            otName = otName,
            originGame = 3, // Emerald / Quetzal
            metLocation = metLocation,
            metLevel = metLevel,
            pokeball = pokeball,
            otGender = otGender,
        )
    }

    /** Encodes a universal [PfMon] into a valid 104-byte plaintext [QUETZAL_PARTY_MON]. */
    fun encodeQuetzalPartyMon(
        mon: PfMon,
        existingRaw: ByteArray? = null,
        dex: PokedexTables? = null,
        fallbackLevel: Int? = null,
    ): ByteArray {
        val out = if (existingRaw != null && existingRaw.size >= MON_SIZE) {
            existingRaw.copyOf(MON_SIZE)
        } else {
            ByteArray(MON_SIZE).also { b ->
                b[0x13] = (0x02 or (if (mon.shiny) 0x08 else 0)).toByte() // hasSpecies + isShiny (never isRadiant)
                wU16(b, 0x20, if (mon.shiny) 1 else 0xFFFF) // Quetzal shinyRoll (1..threshold = shiny; 0xFFFF = normal)
                wU16(b, 0x26, 0xFFFF) // Quetzal radiantRoll (0xFFFF = non-radiant; 0x0080 would trigger Radiant!)
                b[0x59] = 0xFF.toByte() // no mail
            }
        }

        val species = mon.nationalSpecies.coerceIn(1, 4000)
        val fullOt = (mon.otId.toLong() and 0xFFFFL) or ((mon.secretId.toLong() and 0xFFFFL) shl 16)
        wU32(out, 0x00, mon.personality)
        wU32(out, 0x04, fullOt)
        encodeGen3Text(mon.nickname.ifBlank { speciesName(species) }, out, 0x08, 10)
        wU8(out, 0x12, mon.language.coerceIn(1, 7))
        // Ensure hasSpecies (0x02) and sync Quetzal's native isShiny bit (0x08) + shinyRoll (+0x20),
        // while preserving any existing isRadiant bit (0x10) & radiantRoll (+0x26) on PokeLab edits.
        var flags13 = (out[0x13].toInt() and 0xFF) or 0x02
        if (mon.shiny) {
            flags13 = flags13 or 0x08
            val curRoll = rU16(out, 0x20)
            if (curRoll == 0 || curRoll == 0xFFFF) wU16(out, 0x20, 1)
        } else {
            flags13 = flags13 and 0x08.inv()
            wU16(out, 0x20, 0xFFFF)
        }
        out[0x13] = flags13.toByte()
        encodeGen3Text(mon.otName.ifBlank { "Trainer" }, out, 0x14, 7)
        wU16(out, 0x1C, 0) // plaintext checksum = 0 in Quetzal

        val box = 0x28
        wU16(out, box + 0x00, species)
        wU16(out, box + 0x02, mon.heldItem.coerceIn(0, 0xFFFF))
        wU32(out, box + 0x04, mon.experience.coerceAtLeast(1L))
        var ppBonuses = 0
        for (i in 0 until 4) ppBonuses = ppBonuses or ((mon.ppUps.getOrElse(i) { 0 } and 3) shl (i * 2))
        wU8(out, box + 0x08, ppBonuses)
        wU8(out, box + 0x09, mon.friendship.coerceIn(0, 255))

        for (i in 0 until 4) {
            val mv = mon.moves.getOrElse(i) { 0 }.coerceIn(0, 0xFFFF)
            wU16(out, box + 0x0C + i * 2, mv)
            val ppVal = if (mv == 0) 0 else mon.pp.getOrElse(i) { 15 }.coerceIn(1, 99)
            wU8(out, box + 0x14 + i, ppVal)
        }

        wU8(out, box + 0x18, mon.evHp.coerceIn(0, 252))
        wU8(out, box + 0x19, mon.evAtk.coerceIn(0, 252))
        wU8(out, box + 0x1A, mon.evDef.coerceIn(0, 252))
        wU8(out, box + 0x1B, mon.evSpd.coerceIn(0, 252))
        wU8(out, box + 0x1C, mon.evSpAtk.coerceIn(0, 252))
        wU8(out, box + 0x1D, mon.evSpDef.coerceIn(0, 252))

        wU8(out, box + 0x25, mon.metLocation.coerceIn(0, 255))
        val ball = mon.pokeball.coerceIn(1, 15)
        val origins = (mon.metLevel.coerceIn(1, 100) and 0x7F) or
            (3 shl 7) or // Emerald
            ((ball and 0x0F) shl 11) or
            ((mon.otGender and 1) shl 15)
        wU16(out, box + 0x26, origins)
        wU32(out, box + 0x28, mon.ivWord)

        val level = (existingRaw?.takeIf { it.size >= MON_SIZE }?.let { rU8(it, 0x58).takeIf { lv -> lv in 1..100 } }
            ?: fallbackLevel
            ?: estimateLevelFromExp(mon.experience)).coerceIn(1, 100)
        val evs = intArrayOf(mon.evHp, mon.evAtk, mon.evDef, mon.evSpd, mon.evSpAtk, mon.evSpDef)
        val stats = computeStats(species, level, mon.ivWord, evs, (mon.personality % 25L).toInt(), dex)

        wU8(out, 0x58, level)
        for (s in 0 until 6) wU16(out, 0x5A + s * 2, stats[s])

        // Write 10-bit current HP at +0x23 (preserve upper 6 bits of u16 at +0x23)
        val curHp = stats[0].coerceIn(1, 0x3FF)
        val prev23 = rU16(out, 0x23)
        wU16(out, 0x23, (prev23 and 0xFC00) or (curHp and 0x03FF))
        return out
    }

    /** Reads Quetzal's live 6-slot Party as [Gen4PcSlot] entries (box = 0, slot = 0..5) for GTS/Store/Lab UI. */
    fun readOnlinePartySlots(cfg: NativeConfig, calls: GameCalls): List<Gen4PcSlot> {
        val countBytes = calls.read(cfg.playerPartyCount, 1)
        if (countBytes.isEmpty()) return emptyList()
        val count = (countBytes[0].toInt() and 0xFF).coerceIn(0, 6)
        if (count == 0) return emptyList()
        val partyBytes = calls.read(cfg.playerParty, count * MON_SIZE)
        if (partyBytes.size < count * MON_SIZE) return emptyList()

        val out = ArrayList<Gen4PcSlot>(count)
        for (i in 0 until count) {
            val off = i * MON_SIZE
            val pf = decodeQuetzalPartyMon(partyBytes, off) ?: continue
            val lv = rU8(partyBytes, off + 0x58).coerceIn(1, 100)
            val pk4 = CrossGameMon.encodePk4(pf, HubGameId.HGRELOADED)
            out += Gen4PcSlot(
                box = 0,
                slot = i,
                personality = pf.personality,
                species = pf.nationalSpecies,
                form = pf.form,
                level = lv,
                shiny = pf.shiny,
                isEgg = pf.isEgg,
                heldItem = pf.heldItem,
                nickname = pf.nickname.ifBlank { speciesName(pf.nationalSpecies) },
                moves = pf.moves.filter { it > 0 },
                pk4 = pk4,
            )
        }
        return out
    }

    /** Takes party slot [slot] from Quetzal (requires partyCount >= 2), compacts party, returns 136-byte PK4. */
    fun takeOnlinePartySlot(
        cfg: NativeConfig,
        calls: GameCalls,
        slot: Int,
        expectedPersonality: Long,
    ): ByteArray? {
        if (slot !in 0..5) return null
        val countBytes = calls.read(cfg.playerPartyCount, 1)
        if (countBytes.isEmpty()) return null
        val count = (countBytes[0].toInt() and 0xFF).coerceIn(0, 6)
        if (count < 2 || slot >= count) return null

        val partyBytes = calls.read(cfg.playerParty, count * MON_SIZE)
        if (partyBytes.size < count * MON_SIZE) return null
        val off = slot * MON_SIZE
        if (rU32(partyBytes, off) != expectedPersonality) return null
        val pf = decodeQuetzalPartyMon(partyBytes, off) ?: return null

        // Compact remaining party slots down and zero the vacated tail slot
        val compacted = ByteArray(count * MON_SIZE)
        var dst = 0
        for (i in 0 until count) {
            if (i == slot) continue
            partyBytes.copyInto(compacted, dst * MON_SIZE, i * MON_SIZE, (i + 1) * MON_SIZE)
            dst++
        }
        if (!calls.write(cfg.playerParty, compacted)) return null
        if (!calls.write(cfg.playerPartyCount, byteArrayOf((count - 1).toByte()))) return null
        return CrossGameMon.encodePk4(pf, HubGameId.HGRELOADED)
    }

    /** Places a canonical 136-byte PK4 into the next open Quetzal party slot (requires partyCount < 6). */
    fun placeOnlinePartyMon(
        cfg: NativeConfig,
        calls: GameCalls,
        pk4: ByteArray,
    ): Pair<Int, Int>? {
        val countBytes = calls.read(cfg.playerPartyCount, 1)
        if (countBytes.isEmpty()) return null
        val count = (countBytes[0].toInt() and 0xFF).coerceIn(0, 6)
        if (count >= 6) return null

        val pf = CrossGameMon.decodePk4(pk4, HubGameId.HGRELOADED) ?: return null
        val raw104 = encodeQuetzalPartyMon(pf, existingRaw = null, dex = cfg.pokedex)
        if (!calls.write(cfg.playerParty + count.toLong() * MON_SIZE, raw104)) return null
        if (!calls.write(cfg.playerPartyCount, byteArrayOf((count + 1).toByte()))) return null
        return 0 to count
    }

    private fun readMoneyAddrAndKey(cfg: NativeConfig, calls: GameCalls): Pair<Long, Long>? {
        val sb1Bytes = calls.read(cfg.saveBlock1Ptr, 4)
        val sb2Bytes = calls.read(cfg.saveBlock2Ptr, 4)
        if (sb1Bytes.size < 4 || sb2Bytes.size < 4) return null
        val sb1 = rU32(sb1Bytes, 0)
        val sb2 = rU32(sb2Bytes, 0)
        if (sb1 !in EWRAM_LO until EWRAM_HI || sb2 !in EWRAM_LO until EWRAM_HI) return null
        val keyBytes = calls.read(sb2 + cfg.encryptionKeyOff, 4)
        if (keyBytes.size < 4) return null
        val encKey = rU32(keyBytes, 0)
        return (sb1 + cfg.moneyOff) to encKey
    }

    /** Deducts (or refunds if negative) live Pokédollars in Pokémon Quetzal. */
    fun spendMoney(cfg: NativeConfig, calls: GameCalls, cost: Long): PokeLabResult {
        if (cost == 0L) return PokeLabResult(true, "No cost.")
        val (moneyAddr, encKey) = readMoneyAddrAndKey(cfg, calls)
            ?: return PokeLabResult(false, "Save data not loaded in RAM.")
        val rawMoneyBytes = calls.read(moneyAddr, 4)
        if (rawMoneyBytes.size < 4) return PokeLabResult(false, "Could not read live Pokédollars.")
        val maxMoney = cfg.maxMoney.toLong().coerceAtLeast(999_999L)
        val curMoney = (rU32(rawMoneyBytes, 0) xor encKey) and 0xFFFF_FFFFL
        if (curMoney > maxMoney) return PokeLabResult(false, "Could not verify live Pokédollars.")
        if (cost > 0L && curMoney < cost) {
            return PokeLabResult(false, "Need ₽$cost (you have ₽$curMoney).")
        }
        val newMoney = (curMoney - cost).coerceIn(0L, maxMoney)
        val out = ByteArray(4)
        wU32(out, 0, (newMoney xor encKey) and 0xFFFF_FFFFL)
        if (!calls.write(moneyAddr, out)) {
            return PokeLabResult(false, "Could not write Pokédollars to RAM.")
        }
        return PokeLabResult(true, if (cost > 0L) "Spent ₽$cost." else "Refunded ₽${-cost}.", newMoney)
    }

    /** Applies a currency-gated PokeLab edit directly to a Quetzal party slot and recalculates stats. */
    fun applyPokeLab(
        cfg: NativeConfig,
        calls: GameCalls,
        slot: Int,
        expectedPersonality: Long,
        badges: Int,
        action: PokeLabAction,
    ): PokeLabResult {
        if (badges < action.minBadges) {
            return PokeLabResult(false, "Requires ${action.minBadges} Badges (you have $badges).")
        }
        if (slot !in 0..5) return PokeLabResult(false, "Invalid party slot.")
        val (moneyAddr, encKey) = readMoneyAddrAndKey(cfg, calls)
            ?: return PokeLabResult(false, "Save data not loaded in RAM.")
        val rawMoneyBytes = calls.read(moneyAddr, 4)
        if (rawMoneyBytes.size < 4) return PokeLabResult(false, "Could not read live Pokédollars.")
        val maxMoney = cfg.maxMoney.toLong().coerceAtLeast(999_999L)
        val curMoney = (rU32(rawMoneyBytes, 0) xor encKey) and 0xFFFF_FFFFL
        if (curMoney > maxMoney) return PokeLabResult(false, "Could not verify live Pokédollars.")
        if (curMoney < action.costMoney) {
            return PokeLabResult(false, "Need ₽${action.costMoney} (you have ₽$curMoney).")
        }

        val addr = cfg.playerParty + slot.toLong() * MON_SIZE
        val raw104 = calls.read(addr, MON_SIZE)
        if (raw104.size < MON_SIZE || rU32(raw104, 0) != expectedPersonality) {
            return PokeLabResult(false, "Pokémon moved or slot changed. Re-open PokeLab.")
        }
        val decoded = decodeQuetzalPartyMon(raw104, 0)
            ?: return PokeLabResult(false, "Could not decode Quetzal Pokémon.")
        val (updated, err) = PokeLabEngine.transform(decoded, action, isGen5 = false)
        if (updated == null) {
            return PokeLabResult(false, err ?: "Modification not applicable.")
        }

        val encoded = encodeQuetzalPartyMon(updated, existingRaw = raw104, dex = cfg.pokedex)
        if (!calls.write(addr, encoded)) {
            return PokeLabResult(false, "Failed to write updated Pokémon to RAM.")
        }
        val newMoney = (curMoney - action.costMoney).coerceIn(0L, maxMoney)
        val moneyOut = ByteArray(4)
        wU32(moneyOut, 0, (newMoney xor encKey) and 0xFFFF_FFFFL)
        calls.write(moneyAddr, moneyOut)
        return PokeLabResult(true, "${action.title} applied! Spent ₽${action.costMoney}. Save in-game.", newMoney)
    }
}
