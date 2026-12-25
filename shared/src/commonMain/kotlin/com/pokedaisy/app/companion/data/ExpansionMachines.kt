package com.pokedaisy.app.companion.data

import kotlin.concurrent.Volatile

/**
 * What the TMs and HMs of a pokeemerald-expansion hack teach, by item id, read from its ROM ([PokedexTables.machineItems]):
 * its items are only "TM14", so the bag and the AREA map's item balls add the move, and LEARN knows the bag's TMs.
 */
object ExpansionMachines {
    private const val MAX = 200

    /** The running game's, item id to move id (from the Poller, once per game); empty for a game without the table. */
    @Volatile
    var moves: Map<Int, Int> = emptyMap()
        private set

    fun use(m: Map<Int, Int>?) {
        moves = m.orEmpty()
    }

    val known: Boolean get() = moves.isNotEmpty()

    /** The move item [itemId] teaches, as the game names it; null = not a machine here. */
    fun moveName(itemId: Int): String? = moves[itemId]?.let { lookupMove(it).name }

    /** The HMs' moves, by the items' own names ("HM01"). */
    fun hmMoves(): Set<Int> = moves.filterKeys { itemName(it).startsWith("HM") }.values.toSet()

    /** Item id to move id. Null when the place doesn't hold the table: item ids that rise, each with a move the game has. */
    fun read(t: PokedexTables, rd: (Long, Int) -> ByteArray): Map<Int, Int>? {
        if (t.machineItems == 0L) return null
        val raw = runCatching { rd(t.machineItems, MAX * 4) }.getOrNull() ?: return null
        val out = LinkedHashMap<Int, Int>()
        var before = 0
        for (i in 0 until raw.size / 4) {
            val item = u16le(raw, i * 4)
            if (item == 0) return out.takeIf { it.isNotEmpty() }
            val move = u16le(raw, i * 4 + 2)
            if (item <= before || move == 0 || move !in activeMoveData) return null
            out[item] = move
            before = item
        }
        return null
    }
}
