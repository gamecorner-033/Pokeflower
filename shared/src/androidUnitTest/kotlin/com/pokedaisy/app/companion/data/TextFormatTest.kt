package com.pokedaisy.app.companion.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** TextFormat.kt's helpers print what the String.format calls they replaced printed (in a '.' locale). */
class TextFormatTest {
    private fun f(fmt: String, vararg a: Any?) = String.format(Locale.ROOT, fmt, *a)

    @Test fun hexMatchesPercentX() {
        for (v in listOf(0, 1, 0x7F, 0xFF, 0x1234, 0x08000000, Int.MAX_VALUE, -1, Int.MIN_VALUE)) {
            assertEquals(f("%x", v), v.hex())
            assertEquals(f("%02x", v), v.hex(2))
            assertEquals(f("%08X", v), v.hex(8, upper = true))
        }
        for (v in listOf(0L, 5L, 0x08ABCDEFL, 0xFFFFFFFFL, Long.MAX_VALUE, -1L))
            assertEquals(f("%07x", v), v.hex(7))
        val b = byteArrayOf(0, 1, 0x7F, -128, -1, 0x2A)
        assertEquals(b.joinToString("") { f("%02x", it) }, b.hex())
        assertEquals(b.joinToString("") { f("%02X", it.toInt() and 0xFF) }, b.hex(upper = true))
    }

    @Test fun padMatchesPercentD() {
        for (v in listOf(0, 3, 9, 10, 42, 99, 100, 12345, -3, -42)) assertEquals(f("%02d", v), v.pad(2))
        for (v in listOf(0L, 7L, 123L)) assertEquals(f("%02d", v), v.pad(2))
    }

    @Test fun fixedMatchesPercentF() {
        for (v in listOf(0.0, 0.5, 0.125, 0.994, 0.995, 0.9951, 1.0, 12.3456, 0.333333, 2.0 / 3)) assertEquals("$v", f("%.2f", v), v.fixed(2))
    }

    @Test fun multiplierMatchesPercentG() {
        for (pct in listOf(6, 12, 33, 66, 75, 125, 150, 300, 600, 800, 1600, 1250)) assertEquals("$pct", f("%.2gx", pct / 100.0), formatMultiplier(pct))
    }

    @Test fun uiTextFormatNumbersAndStats() {
        assertEquals("0", UiTextFormat.formatNumber(0))
        assertEquals("999", UiTextFormat.formatNumber(999))
        assertEquals("1,234", UiTextFormat.formatNumber(1234))
        assertEquals("123,450", UiTextFormat.formatNumber(123450))
        assertEquals("-1,200", UiTextFormat.formatNumber(-1200))

        assertEquals("950", UiTextFormat.formatCompact(950))
        assertEquals("1.2K", UiTextFormat.formatCompact(1240))
        assertEquals("2K", UiTextFormat.formatCompact(2000))
        assertEquals("12K", UiTextFormat.formatCompact(12500))
        assertEquals("3.5M", UiTextFormat.formatCompact(3_500_000))

        assertEquals("₽123,450", UiTextFormat.formatMoney(123450))
        assertEquals("45m", UiTextFormat.formatPlaytime(45))
        assertEquals("42h 05m", UiTextFormat.formatPlaytime(42 * 60 + 5))
        assertEquals("12W-3L", UiTextFormat.formatWinLoss(12, 3))
        assertEquals("12W-3L (80%)", UiTextFormat.formatWinLoss(12, 3, includeRate = true))
        assertEquals("+3", UiTextFormat.formatSignedDelta(3))
        assertEquals("-2", UiTextFormat.formatSignedDelta(-2))
        assertEquals("0", UiTextFormat.formatSignedDelta(0))
    }

    @Test fun uiTextFormatWrapAndTruncate() {
        assertEquals("HeartGold…", UiTextFormat.smartTruncate("HeartGold Reloaded Edition", 12))
        val wrapped = UiTextFormat.smartWrap("github.com/gamecorner-033/Pokeflower is ready", 20)
        assertEquals(true, wrapped.all { it.length <= 20 })
        assertEquals("github.com/", wrapped.first())
    }
}
