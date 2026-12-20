package com.pokedaisy.app.companion.data

import kotlin.concurrent.Volatile

/**
 * Each move's accuracy, PP and priority in a game on pokeemerald-expansion, and what it does in the game's own words,
 * read from the ROM's gMovesInfo (the table [MoveSplit] reads the categories from, and only where that one checked out).
 * Every build keeps accuracy in the low 7 bits at +0x0C (0 = never misses) and PP at +0x0E; the priority's 4 signed
 * bits move with the build's target field, so their place is learned from moves whose sign never changes. Hacks
 * rebalance the rest, so a table is taken on its shape (every accuracy up to 100, every PP up to 64), not on values.
 * The descriptions are the games' prose: read from the player's ROM when a move is looked at, never bundled.
 */
class ExpansionMoveFacts private constructor(
    private val reader: MemoryReader,
    private val base: Long,
    private val stride: Int,
    private val stats: Array<MoveStats?>,
) {
    private val texts = LockedMap<Int, String>()

    /** Move [id]'s facts; the effect stays empty (every build numbers them its own way: [ExpansionMoveEffects]). */
    fun stats(id: Int): MoveStats? = if (id > 0) stats.getOrNull(id) else null

    /** What move [id] does, as its game says it; null without a text. */
    fun description(id: Int): String? {
        if (stats(id) == null) return null
        texts[id]?.let { return it.ifEmpty { null } }
        // A failed read isn't kept: the next look tries again.
        val text = runCatching {
            val ptr = Gfx.u32(reader.readCoreMemory(base + id.toLong() * stride + DESC_OFF, 4), 0)
            if (!Gfx.inRom(ptr)) "" else RomItemText.clean(Gen3Text.decode(reader.readCoreMemory(ptr, MAX_TEXT)))
        }.getOrNull() ?: return null
        texts[id] = text
        return text.ifEmpty { null }
    }

    companion object {
        /** The running game's (from the Poller, once per game); null for a game without an expansion move table. */
        @Volatile
        var current: ExpansionMoveFacts? = null
            private set

        fun use(f: ExpansionMoveFacts?) {
            current = f
        }

        /** Reads [count] moves' facts from gMovesInfo at [base] ([stride] bytes an entry); null when it doesn't look
         *  like one. */
        fun read(reader: MemoryReader, base: Long, stride: Int, count: Int): ExpansionMoveFacts? {
            if (base <= 0L || stride < PP_OFF + 1 || count <= PLAIN.max()) return null
            val b = runCatching { reader.readCoreMemory(base, count * stride) }.getOrNull() ?: return null
            fun at(id: Int, off: Int) = b[id * stride + off].toInt() and 0xFF
            // An empty slot (no PP) has no facts; any other that breaks the shape means this isn't the layout.
            val used = (1 until count).filter { at(it, PP_OFF) > 0 }
            if (used.size * 10 < count * 8 || used.any { at(it, ACCURACY_OFF) and 0x7F > 100 || at(it, PP_OFF) > 64 }) return null
            fun nibble(id: Int, bit: Int) = ((at(id, bit / 8) ushr (bit % 8) and 0xF) xor 8) - 8
            val priority = ((PP_OFF + 1) * 8 until stride * 8 step 4).filter { bit ->
                PLAIN.all { nibble(it, bit) == 0 } && FIRST.all { nibble(it, bit) > 0 } && LAST.all { nibble(it, bit) < 0 }
            }.singleOrNull()
            val stats = arrayOfNulls<MoveStats>(count)
            for (id in used) stats[id] = MoveStats(
                "", at(id, ACCURACY_OFF) and 0x7F, at(id, PP_OFF), 0, priority?.let { nibble(id, it) } ?: 0,
            )
            return ExpansionMoveFacts(reader, base, stride, stats)
        }

        private const val DESC_OFF = 0x04
        private const val ACCURACY_OFF = 0x0C
        private const val PP_OFF = 0x0E
        private const val MAX_TEXT = 256

        /** Tackle, Surf, Thunderbolt; Quick Attack, Protect, ExtremeSpeed; Whirlwind, Counter, Roar, Vital Throw. */
        private val PLAIN = listOf(33, 57, 85)
        private val FIRST = listOf(98, 182, 245)
        private val LAST = listOf(18, 68, 46, 233)
    }
}
