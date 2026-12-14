package com.pokedaisy.app.companion.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PfLegalityAndLabTest {
    private fun sampleMon(
        species: Int = 6, // Charizard
        evHp: Int = 0,
        evAtk: Int = 252,
        evSpd: Int = 252,
        moves: IntArray = intArrayOf(53, 89, 349, 403),
        nature: Int = 3, // Adamant
        pid: Long = 3L,
    ) = PfMon(
        personality = pid,
        nationalSpecies = species,
        heldItem = 0,
        otId = 12345,
        secretId = 54321,
        experience = 125_000L,
        friendship = 70,
        ability = 66,
        language = 2,
        evHp = evHp,
        evAtk = evAtk,
        evDef = 0,
        evSpd = evSpd,
        evSpAtk = 0,
        evSpDef = 0,
        moves = moves,
        pp = intArrayOf(15, 10, 20, 15),
        ppUps = intArrayOf(0, 0, 0, 0),
        ivWord = 0L,
        fatefulGenderForm = 0,
        nature = nature,
        nickname = "Charizard",
        otName = "Green",
        originGame = 7,
        metLocation = 1,
        metLevel = 5,
        pokeball = 4,
        otGender = 0,
    )

    @Test
    fun legalMonPassesBothGames() {
        val mon = sampleMon()
        assertTrue(PfLegalityEngine.validate(mon, HubGameId.HGRELOADED).legal)
        assertTrue(PfLegalityEngine.validate(mon, HubGameId.BOUNDLESS_BLACK2).legal)
    }

    @Test
    fun excessiveEvsAndDuplicateMovesFlagged() {
        val bad = sampleMon(evHp = 252, evAtk = 252, evSpd = 252, moves = intArrayOf(53, 53, 0, 0))
        val rep = PfLegalityEngine.validate(bad, HubGameId.HGRELOADED)
        assertFalse(rep.legal)
        assertTrue(rep.issues.any { it.contains("510") })
        assertTrue(rep.issues.any { it.contains("Duplicate") })
    }

    @Test
    fun pokeLabEditsStayLegal() {
        val mon = sampleMon()
        val (minted, err1) = PokeLabEngine.transform(mon, PokeLabAction.SetNature(13), isGen5 = false)
        assertNotNull(minted, err1)
        assertEquals(13, (minted.personality % 25L).toInt())
        assertTrue(PfLegalityEngine.validate(minted, HubGameId.HGRELOADED).legal)

        val (trained, err2) = PokeLabEngine.transform(minted, PokeLabAction.HyperTrainIv(PokeLabStat.ATK), isGen5 = false)
        assertNotNull(trained, err2)
        assertEquals(31, PokeLabEngine.ivOf(trained, PokeLabStat.ATK))

        val (shiny, err3) = PokeLabEngine.transform(trained, PokeLabAction.ShinyPolish, isGen5 = false)
        assertNotNull(shiny, err3)
        assertTrue(shiny.shiny)
        assertEquals(13, (shiny.personality % 25L).toInt())
        assertTrue(PfLegalityEngine.validate(shiny, HubGameId.HGRELOADED).legal)
    }
}
