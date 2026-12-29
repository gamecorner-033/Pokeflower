package com.pokedaisy.app.companion.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Verifies [BitmapTtf.buildProportional] and [NdsArt.buildGen4FontTtf] emit valid proportional TrueType fonts. */
class BitmapTtfProportionalTest {
    private fun u16(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

    private fun tables(ttf: ByteArray): Map<String, Pair<Int, Int>> {
        val n = u16(ttf, 4)
        val out = HashMap<String, Pair<Int, Int>>()
        for (i in 0 until n) {
            val at = 12 + i * 16
            val tag = (0 until 4).map { (ttf[at + it].toInt() and 0xFF).toChar() }.joinToString("")
            out[tag] = u32(ttf, at + 8).toInt() to u32(ttf, at + 12).toInt()
        }
        return out
    }

    @Test
    fun buildsValidProportionalTtfWithExactMetricsAndAdvances() {
        val glyphA = BitmapTtf.Glyph(
            advancePx = 6,
            rows = IntArray(16).apply {
                this[3] = 0b01110_00000000000
                for (r in 4..11) this[r] = 0b10001_00000000000
                this[7] = 0b11111_00000000000
            },
        )
        val glyphI = BitmapTtf.Glyph(
            advancePx = 3,
            rows = IntArray(16).apply {
                this[3] = 0b111_0000000000000
                for (r in 4..10) this[r] = 0b010_0000000000000
                this[11] = 0b111_0000000000000
            },
        )
        val glyphSpace = BitmapTtf.Glyph(advancePx = 4, rows = IntArray(16))
        val ttf = BitmapTtf.buildProportional(
            family = "Test Proportional",
            glyphs = mapOf(' ' to glyphSpace, 'A' to glyphA, 'I' to glyphI),
            baselineRow = 11,
            capHeightPx = 9,
            xHeightPx = 6,
            defaultAdvancePx = 6,
        )

        assertEquals(0x00010000L, u32(ttf, 0), "sfnt version 1.0")
        val tbl = tables(ttf)
        for (req in listOf("OS/2", "cmap", "glyf", "head", "hhea", "hmtx", "loca", "maxp", "name", "post")) {
            assertTrue(req in tbl, "missing required TTF table $req")
        }

        // head: magic 0x5F0F3CF5, UPM = 1600
        val headOff = tbl.getValue("head").first
        assertEquals(0x5F0F3CF5L, u32(ttf, headOff + 12))
        assertEquals(1600, u16(ttf, headOff + 18))

        // OS/2: version 4, sCapHeight = 900 (0.5625 of 1600 UPM), sxHeight = 600
        val os2Off = tbl.getValue("OS/2").first
        assertEquals(4, u16(ttf, os2Off))
        assertEquals(600, u16(ttf, os2Off + 86))
        assertEquals(900, u16(ttf, os2Off + 88))

        // maxp: 1 (.notdef) + 3 glyphs = 4
        val maxpOff = tbl.getValue("maxp").first
        assertEquals(4, u16(ttf, maxpOff + 4))

        // hmtx: proportional per-glyph advances (.notdef=600, ' '=400, 'A'=600, 'I'=300)
        val hmtxOff = tbl.getValue("hmtx").first
        assertEquals(600, u16(ttf, hmtxOff + 0))
        assertEquals(400, u16(ttf, hmtxOff + 4))
        assertEquals(600, u16(ttf, hmtxOff + 8))
        assertEquals(300, u16(ttf, hmtxOff + 12))

        // post: proportional (isFixedPitch = 0)
        val postOff = tbl.getValue("post").first
        assertEquals(0L, u32(ttf, postOff + 12))

        // Whole-font checksum adjustment must yield 0xB1B0AFBA
        var sum = 0L
        var i = 0
        while (i < ttf.size) {
            var w = 0L
            for (k in 0 until 4) w = (w shl 8) or (if (i + k < ttf.size) (ttf[i + k].toLong() and 0xFF) else 0L)
            sum = (sum + w) and 0xFFFFFFFFL
            i += 4
        }
        assertEquals(0xB1B0AFBAL, sum)
    }

    @Test
    fun decodesSyntheticGen4NitroFontToValidTtf() {
        val numGlyphs = 509
        val headerSize = 16
        val widthOffset = headerSize + numGlyphs * 64
        val blob = ByteArray(widthOffset + numGlyphs)
        fun putU32(o: Int, v: Int) {
            blob[o] = (v and 0xFF).toByte()
            blob[o + 1] = ((v ushr 8) and 0xFF).toByte()
            blob[o + 2] = ((v ushr 16) and 0xFF).toByte()
            blob[o + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        putU32(0, headerSize)
        putU32(4, widthOffset)
        putU32(8, numGlyphs)
        blob[12] = 16; blob[13] = 16; blob[14] = 2; blob[15] = 2

        // Populate '0' (0x0121), 'A' (0x012B), 'a' (0x0145), and ' ' (0x01DE) with foreground pixel value 1 (and shadow 2 ignored).
        fun setPixel(charmapCode: Int, x: Int, y: Int, pxVal: Int) {
            val gid = charmapCode - 1
            val tile = (if (y >= 8) 2 else 0) or (if (x >= 8) 1 else 0)
            val tx = x and 7
            val ty = y and 7
            val off = headerSize + gid * 64 + tile * 16 + ty * 2
            val shift = 14 - tx * 2
            val word = ((blob[off + 1].toInt() and 0xFF) shl 8) or (blob[off].toInt() and 0xFF)
            val updated = (word and (3 shl shift).inv()) or ((pxVal and 3) shl shift)
            blob[off] = (updated and 0xFF).toByte()
            blob[off + 1] = ((updated ushr 8) and 0xFF).toByte()
        }
        for ((code, width) in listOf(0x0121 to 6, 0x012B to 6, 0x0145 to 5, 0x01DE to 4)) {
            blob[widthOffset + (code - 1)] = width.toByte()
        }
        // Draw simple foreground ink (value 1) + drop shadow (value 2) on '0', 'A', 'a'
        for (code in listOf(0x0121, 0x012B, 0x0145)) {
            for (y in 3..11) {
                setPixel(code, 1, y, 1)
                setPixel(code, 2, y, 2) // shadow: must be ignored
            }
        }

        val ttf = NdsArt.buildGen4FontTtf(blob)
        assertNotNull(ttf)
        assertEquals(0x00010000L, u32(ttf, 0))
        val tbl = tables(ttf)
        assertEquals(1600, u16(ttf, tbl.getValue("head").first + 18))
        assertEquals(900, u16(ttf, tbl.getValue("OS/2").first + 88))
        // 4 glyphs (' ', '0', 'A', 'a') + .notdef = 5
        assertEquals(5, u16(ttf, tbl.getValue("maxp").first + 4))
    }

    @Test
    fun rejectsMalformedGen4FontBlobsGracefully() {
        assertNull(NdsArt.buildGen4FontTtf(ByteArray(8)))
        assertNull(NdsArt.buildGen4FontTtf(ByteArray(64)))
    }
}
