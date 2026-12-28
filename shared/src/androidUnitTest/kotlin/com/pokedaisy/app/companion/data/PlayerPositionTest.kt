package com.pokedaisy.app.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** LivePosition's readers between samples give the map and tile the full sample reads. */
class PlayerPositionTest {
    private fun of(t: Telemetry) = PlayerPosition(t.mapGroup, t.mapNum, t.x, t.y)

    @Test fun gbaPositionMatchesTheSample() {
        val r = FixtureMemoryReader.load("firered_vanilla")
        assertEquals(of(readNativeTelemetry(r, NATIVE_FIRERED_REV1)), readNativePosition(r, NATIVE_FIRERED_REV1))
    }

    @Test fun gen2PositionMatchesTheSample() {
        val r = FixtureMemoryReader.load("gold")
        assertEquals(of(readGen2Telemetry(r, GEN2_GOLD)), readGen2Position(r, GEN2_GOLD))
    }

    /** AUTO REFILL's read between samples ([activeRepelReader]) is the sample's own count, every var. */
    private fun varsMatch(fixture: String, cfg: NativeConfig) {
        val r = FixtureMemoryReader.load(fixture)
        val t = cfg.guideTables!!
        val all = readSaveProgress(r, cfg, t)!!
        val ids = 0x4000 until 0x4000 + t.varCount
        assertTrue(ids.any { all.variable(it) != 0 })
        for (id in ids) assertEquals("%04x".format(id), all.variable(id), readSaveVariable(r, cfg, t, id))
        for (b in t.varBanks) for (id in b.firstId until b.firstId + b.count) assertEquals("%04x".format(id), all.variable(id), readSaveVariable(r, cfg, t, id))
    }

    @Test fun aVarAloneMatchesTheSampleInEmerald() = varsMatch("emerald_double_battle", NATIVE_EMERALD_RETAIL)
    @Test fun aVarAloneMatchesTheSampleInFireRed() = varsMatch("firered_rev0_card", NATIVE_FIRERED_REV0_RETAIL)
    /** Its SaveBlock1 is at a fixed address. */
    @Test fun aVarAloneMatchesTheSampleInSapphiresCode() = varsMatch("royal_sapphire", NATIVE_ROYAL_SAPPHIRE)
    @Test fun aVarAloneMatchesTheSampleInHeartAndSoul() = varsMatch("heart_and_soul_goldenrod", NATIVE_HEART_AND_SOUL)
}
