package com.pokedaisy.app.companion.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuetzalOnlineBridgeTest {
    private class FakeGbaCalls : GameCalls {
        val mem = HashMap<Long, Byte>()
        override fun read(addr: Long, len: Int): ByteArray = ByteArray(len) { i -> mem[addr + i] ?: 0 }
        override fun write(addr: Long, bytes: ByteArray): Boolean {
            for (i in bytes.indices) mem[addr + i] = bytes[i]
            return true
        }
        override fun call(fn: Long, a0: Int, a1: Int, a2: Int, a3: Int): Long = -1L

        fun putU32(addr: Long, v: Long) {
            write(addr, byteArrayOf(
                (v and 0xFFL).toByte(),
                ((v ushr 8) and 0xFFL).toByte(),
                ((v ushr 16) and 0xFFL).toByte(),
                ((v ushr 24) and 0xFFL).toByte(),
            ))
        }
    }

    @Test
    fun roundTripQuetzalAndCrossGamePk4() {
        val mon = PfMon(
            personality = 0x12345678L,
            nationalSpecies = 248, // Tyranitar
            heldItem = 0,
            otId = 12345,
            secretId = 54321,
            experience = 125_000L, // Lv 50 medium-fast
            friendship = 200,
            ability = 1,
            language = 2,
            evHp = 4,
            evAtk = 252,
            evDef = 0,
            evSpd = 252,
            evSpAtk = 0,
            evSpDef = 0,
            moves = intArrayOf(242, 444, 89, 349),
            pp = intArrayOf(15, 5, 10, 20),
            ppUps = intArrayOf(0, 0, 0, 0),
            ivWord = 0x3FFF_FFFFL, // 6x31 IVs
            fatefulGenderForm = 0,
            nature = (0x12345678L % 25L).toInt(),
            nickname = "Rex",
            otName = "Brookes",
            originGame = 3,
            metLocation = 10,
            metLevel = 50,
            pokeball = 4,
            otGender = 0,
        )

        val raw104 = QuetzalOnlineBridge.encodeQuetzalPartyMon(mon)
        assertEquals(QuetzalOnlineBridge.MON_SIZE, raw104.size)
        val back = QuetzalOnlineBridge.decodeQuetzalPartyMon(raw104)
        assertNotNull(back)
        assertEquals(248, back.nationalSpecies)
        assertEquals("Rex", back.nickname)
        assertEquals("Brookes", back.otName)
        assertEquals(252, back.evAtk)
        assertEquals(252, back.evSpd)
        assertEquals(0x3FFF_FFFFL, back.ivWord)
        assertEquals(242, back.moves[0])

        // Cross-game PK4 round-trip (Quetzal -> HG Reloaded PK4 -> Quetzal)
        val pk4 = CrossGameMon.encodePk4(back, HubGameId.HGRELOADED)
        val fromPk4 = CrossGameMon.decodePk4(pk4, HubGameId.HGRELOADED)
        assertNotNull(fromPk4)
        assertEquals(248, fromPk4.nationalSpecies)
        assertEquals("Rex", fromPk4.nickname)
        assertEquals(252, fromPk4.evAtk)
    }

    @Test
    fun livePartyTakePlaceAndPokeLabWithXorMoney() {
        val cfg = NATIVE_QUETZAL_V1
        val calls = FakeGbaCalls()
        val sb1 = 0x0202_5000L
        val sb2 = 0x0203_0000L
        val encKey = 0xA5A5_1234L
        calls.putU32(cfg.saveBlock1Ptr, sb1)
        calls.putU32(cfg.saveBlock2Ptr, sb2)
        calls.putU32(sb2 + cfg.encryptionKeyOff, encKey)
        calls.putU32(sb1 + cfg.moneyOff, 200_000L xor encKey)

        // Start with 1 mon in party -> take must be refused so party is never emptied
        val pk4A = CrossGameMon.encodePk4(
            PfMon(
                personality = 0x0000_0064L, nationalSpecies = 6, heldItem = 0, otId = 100, secretId = 200,
                experience = 125_000L, friendship = 70, ability = 0, language = 2,
                evHp = 0, evAtk = 0, evDef = 0, evSpd = 0, evSpAtk = 0, evSpDef = 0,
                moves = intArrayOf(53, 0, 0, 0), pp = intArrayOf(15, 0, 0, 0), ppUps = intArrayOf(0, 0, 0, 0),
                ivWord = 0L, fatefulGenderForm = 0, nature = 0, nickname = "Blaze", otName = "Red",
                originGame = 3, metLocation = 1, metLevel = 5, pokeball = 4, otGender = 0,
            ),
            HubGameId.HGRELOADED,
        )
        assertEquals(0 to 0, QuetzalOnlineBridge.placeOnlinePartyMon(cfg, calls, pk4A))
        assertNull(QuetzalOnlineBridge.takeOnlinePartySlot(cfg, calls, 0, 0x0000_0064L))

        // Add second mon -> now take slot 0 succeeds and compacts slot 1 -> slot 0
        val pk4B = CrossGameMon.encodePk4(
            PfMon(
                personality = 0x0000_00C8L, nationalSpecies = 25, heldItem = 0, otId = 100, secretId = 200,
                experience = 125_000L, friendship = 70, ability = 0, language = 2,
                evHp = 0, evAtk = 0, evDef = 0, evSpd = 0, evSpAtk = 0, evSpDef = 0,
                moves = intArrayOf(85, 0, 0, 0), pp = intArrayOf(15, 0, 0, 0), ppUps = intArrayOf(0, 0, 0, 0),
                ivWord = 0L, fatefulGenderForm = 0, nature = 0, nickname = "Sparky", otName = "Red",
                originGame = 3, metLocation = 1, metLevel = 5, pokeball = 4, otGender = 0,
            ),
            HubGameId.HGRELOADED,
        )
        assertEquals(0 to 1, QuetzalOnlineBridge.placeOnlinePartyMon(cfg, calls, pk4B))
        assertEquals(2, QuetzalOnlineBridge.readOnlinePartySlots(cfg, calls).size)

        // Apply PokeLab Hyper Train HP -> 31 (costs 25,000, requires 8 badges)
        val failBadges = QuetzalOnlineBridge.applyPokeLab(cfg, calls, 1, 0x0000_00C8L, 4, PokeLabAction.HyperTrainIv(PokeLabStat.HP))
        assertFalse(failBadges.ok)
        val okLab = QuetzalOnlineBridge.applyPokeLab(cfg, calls, 1, 0x0000_00C8L, 8, PokeLabAction.HyperTrainIv(PokeLabStat.HP))
        assertTrue(okLab.ok, okLab.message)
        assertEquals(175_000L, okLab.newMoney)

        // Spend money for PokeStore Generator (50,000)
        val spend = QuetzalOnlineBridge.spendMoney(cfg, calls, 50_000L)
        assertTrue(spend.ok)
        assertEquals(125_000L, spend.newMoney)

        // Take slot 0 leaves Sparky compacted at slot 0
        val taken = QuetzalOnlineBridge.takeOnlinePartySlot(cfg, calls, 0, 0x0000_0064L)
        assertNotNull(taken)
        val remaining = QuetzalOnlineBridge.readOnlinePartySlots(cfg, calls)
        assertEquals(1, remaining.size)
        assertEquals(25, remaining[0].species)
    }

    @Test
    fun incomingGtsMonDoesNotDefaultToRadiantOrShinyAndPokeLabPreservesRadiant() {
        fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

        // 1. Non-shiny mon arriving via GTS from HG Reloaded (existingRaw == null)
        val normalMon = PfMon(
            personality = 0x12345678L, nationalSpecies = 248, heldItem = 0, otId = 12345, secretId = 54321,
            experience = 125_000L, friendship = 70, ability = 0, language = 2,
            evHp = 0, evAtk = 0, evDef = 0, evSpd = 0, evSpAtk = 0, evSpDef = 0,
            moves = intArrayOf(242, 0, 0, 0), pp = intArrayOf(15, 0, 0, 0), ppUps = intArrayOf(0, 0, 0, 0),
            ivWord = 0L, fatefulGenderForm = 0, nature = 0, nickname = "Tyranitar", otName = "Brookes",
            originGame = 7, metLocation = 1, metLevel = 50, pokeball = 4, otGender = 0,
        )
        assertFalse(normalMon.shiny)
        val rawNormal = QuetzalOnlineBridge.encodeQuetzalPartyMon(normalMon)
        assertEquals(0x02, rawNormal[0x13].toInt() and 0x1A) // hasSpecies only: neither isShiny(0x08) nor isRadiant(0x10)
        assertEquals(0xFFFF, u16(rawNormal, 0x20)) // shinyRoll = non-shiny
        assertEquals(0xFFFF, u16(rawNormal, 0x26)) // radiantRoll = non-radiant

        // 2. Shiny mon arriving via GTS (PID^OTID < 8) -> shiny only, NOT Radiant
        val shinyMon = normalMon.copy(personality = 0x0000_0000L, otId = 0, secretId = 0)
        assertTrue(shinyMon.shiny)
        val rawShiny = QuetzalOnlineBridge.encodeQuetzalPartyMon(shinyMon)
        assertEquals(0x0A, rawShiny[0x13].toInt() and 0x1A) // hasSpecies + isShiny, NOT isRadiant
        assertEquals(1, u16(rawShiny, 0x20))
        assertEquals(0xFFFF, u16(rawShiny, 0x26))

        // 3. Existing Radiant Quetzal mon edited via PokeLab preserves isRadiant + radiantRoll
        val existingRadiant = rawNormal.copyOf()
        existingRadiant[0x13] = (existingRadiant[0x13].toInt() or 0x10).toByte()
        existingRadiant[0x26] = 4
        existingRadiant[0x27] = 0
        val edited = QuetzalOnlineBridge.encodeQuetzalPartyMon(normalMon.copy(evAtk = 252), existingRaw = existingRadiant)
        assertEquals(0x10, edited[0x13].toInt() and 0x10)
        assertEquals(4, u16(edited, 0x26))
    }
}
