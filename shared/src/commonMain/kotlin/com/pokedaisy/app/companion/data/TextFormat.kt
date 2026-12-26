package com.pokedaisy.app.companion.data

/*
 * The few printf-style formats the data code used (`"%08X".format(...)` and co.), in plain Kotlin: String.format is
 * the JDK's, and this code is shared with the iPad app. TextFormatTest checks each against String.format.
 */

/** This value's bits in hex (as `%x` prints an Int, negatives as their unsigned bits), zero-padded to [width]. */
internal fun Int.hex(width: Int = 0, upper: Boolean = false): String = toUInt().toString(16).padStart(width, '0').let { if (upper) it.uppercase() else it }

/** This value's bits in hex (as `%x` prints a Long), zero-padded to [width]. */
internal fun Long.hex(width: Int = 0, upper: Boolean = false): String = toULong().toString(16).padStart(width, '0').let { if (upper) it.uppercase() else it }

/** Two lower-case hex digits a byte, as `joinToString("") { "%02x".format(it) }` gave. */
internal fun ByteArray.hex(upper: Boolean = false): String = joinToString("") { (it.toInt() and 0xFF).hex(2, upper) }

/** This number zero-padded to [width] digits (`%02d`). Public: the screens use it too. */
fun Int.pad(width: Int): String = if (this < 0) "-" + (-toLong()).toString().padStart(width - 1, '0') else toString().padStart(width, '0')

internal fun Long.pad(width: Int): String = if (this < 0) "-" + (-this).toString().padStart(width - 1, '0') else toString().padStart(width, '0')

/** [decimals] digits after the point, rounded half up (`%.2f`), always with a '.'. Public: the screens use it too. */
fun Double.fixed(decimals: Int): String {
    var scale = 1L
    repeat(decimals) { scale *= 10 }
    val neg = this < 0
    val units = kotlin.math.floor(kotlin.math.abs(this) * scale + 0.5).toLong()
    val whole = (units / scale).toString()
    val frac = if (decimals == 0) "" else "." + (units % scale).toString().padStart(decimals, '0')
    return (if (neg && units != 0L) "-" else "") + whole + frac
}

/**
 * Pure-Kotlin UI text & number auto-formatting helpers (shared across Android, iOS, and desktop).
 * Prevents overlapping prices/badges/stats and awkward mid-word clipping in PokeFlower UI containers.
 */
object UiTextFormat {
    /** Comma-grouped integer ("123,450", "-1,200"). */
    fun formatNumber(value: Long): String {
        val neg = value < 0
        val digits = if (value == Long.MIN_VALUE) "9223372036854775808" else kotlin.math.abs(value).toString()
        val sb = StringBuilder(digits.length + digits.length / 3 + 1)
        if (neg) sb.append('-')
        val first = digits.length % 3
        for (i in digits.indices) {
            if (i > 0 && (i - first) % 3 == 0) sb.append(',')
            sb.append(digits[i])
        }
        return sb.toString()
    }

    /** Compact count for tight stat pills/badges ("950", "1.2K", "3.5M"). */
    fun formatCompact(value: Long): String {
        val neg = value < 0
        val abs = if (value == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(value)
        val body = when {
            abs >= 1_000_000L -> trimZeroDecimal((abs / 1_000_000.0).fixed(1)) + "M"
            abs >= 10_000L -> "${abs / 1_000L}K"
            abs >= 1_000L -> trimZeroDecimal((abs / 1_000.0).fixed(1)) + "K"
            else -> abs.toString()
        }
        return if (neg && abs != 0L) "-$body" else body
    }

    /** PokeDollar currency with comma grouping ("₽123,450"). */
    fun formatMoney(amount: Long, symbol: String = "₽"): String =
        if (amount < 0) "-$symbol${formatNumber(-amount)}" else "$symbol${formatNumber(amount)}"

    /** Clean playtime ("42h 05m", or "45m" under an hour, "0m" for <= 0). */
    fun formatPlaytime(totalMinutes: Int): String {
        val m = totalMinutes.coerceAtLeast(0)
        val hours = m / 60
        val mins = m % 60
        return if (hours > 0) "${hours}h ${mins.pad(2)}m" else "${mins}m"
    }

    /** Battle record ("12W-3L" or "12W-3L (80%)"). */
    fun formatWinLoss(wins: Int, losses: Int, includeRate: Boolean = false): String {
        val w = wins.coerceAtLeast(0)
        val l = losses.coerceAtLeast(0)
        val base = "${w}W-${l}L"
        if (!includeRate) return base
        val total = w + l
        if (total == 0) return base
        val pct = ((w * 100.0) / total + 0.5).toInt().coerceIn(0, 100)
        return "$base ($pct%)"
    }

    /** Signed comparison delta ("+3", "-2", "0"). */
    fun formatSignedDelta(delta: Int): String = when {
        delta > 0 -> "+$delta"
        else -> delta.toString()
    }

    /**
     * Word-boundary truncation with ellipsis ("…"): avoids clipping mid-word whenever a space
     * exists in the latter half of [maxChars].
     */
    fun smartTruncate(text: String, maxChars: Int, ellipsis: String = "…"): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (maxChars <= 0) return ""
        if (clean.length <= maxChars) return clean
        val budget = (maxChars - ellipsis.length).coerceAtLeast(1)
        val cut = clean.substring(0, budget)
        val lastSpace = cut.lastIndexOf(' ')
        val base = if (lastSpace >= budget / 2) cut.substring(0, lastSpace) else cut
        return base.trimEnd(' ', ',', ';', ':', '-', '—') + ellipsis
    }

    /**
     * Word-wraps [text] into lines of at most [maxChars] characters, never splitting words mid-token
     * unless a single token exceeds [maxChars] (in which case it splits cleanly at '/' or '-' first).
     */
    fun smartWrap(text: String, maxChars: Int): List<String> {
        if (maxChars <= 0) return emptyList()
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var cur = ""
        for (rawWord in words) {
            val parts = splitOversizedToken(rawWord, maxChars)
            for (w in parts) {
                if (cur.isEmpty()) {
                    cur = w
                } else if (cur.length + 1 + w.length <= maxChars) {
                    cur = "$cur $w"
                } else {
                    lines += cur
                    cur = w
                }
            }
        }
        if (cur.isNotEmpty()) lines += cur
        return lines
    }

    private fun splitOversizedToken(token: String, maxChars: Int): List<String> {
        if (token.length <= maxChars) return listOf(token)
        val out = mutableListOf<String>()
        var rest = token
        while (rest.length > maxChars) {
            val window = rest.substring(0, maxChars)
            val breakAt = maxOf(window.lastIndexOf('/'), window.lastIndexOf('-'))
            if (breakAt >= maxChars / 3) {
                out += rest.substring(0, breakAt + 1)
                rest = rest.substring(breakAt + 1)
            } else {
                out += window
                rest = rest.substring(maxChars)
            }
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }

    private fun trimZeroDecimal(s: String): String = if (s.endsWith(".0")) s.dropLast(2) else s
}
