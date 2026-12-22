package com.pokedaisy.app.companion.data

/**
 * A Gen 3 game's target cursor (gMultiUsePlayerCursor): the battler a move will hit while the game asks "which one?" in
 * a double battle, found from the game's own code rather than a table. HandleInputChooseTarget (the config's
 * `handleInputChooseTarget`) loads it far more often than anything else in IWRAM - 8 times in Emerald, 9 in FireRed and
 * Ruby, against 2 or 3 for gMain and its neighbours - so the most loaded IWRAM word in its literal pools is the cursor,
 * when it leads clearly. Checked against the decomps' symbols (Emerald 0x03005D74, FireRed rev 1 0x03004FF4, Ruby rev 1
 * 0x03004344) and headless in an Emerald double battle: LEFT / RIGHT step it through the battlers the move can hit
 * (1 -> 0 -> 3 -> 1, the one choosing left out) and A takes the one it's on.
 */
object TargetCursor {
    /** How far into the handler its loads are looked for (Emerald's is 0x3D8 bytes long, FireRed's and Ruby's 0x3A0). */
    private const val SCAN_BYTES = 0x440
    /** The cursor's loads, at the least; and how many times the next one's it must have. */
    private const val MIN_LOADS = 5
    private const val LEAD = 2

    /** The cursor's address, or null when [handler]'s code doesn't show one plainly. [read] reads the bus (ROM included). */
    fun find(handler: Long, read: (Long, Int) -> ByteArray?): Long? {
        if (handler == 0L) return null
        val start = handler and 0xFFFFFFFEL
        if (start !in 0x08000000L until 0x0A000000L) return null
        // The pools sit after the code: read past the scanned code by a pool's reach (a Thumb `ldr rX, [pc]` reaches 1 KB on).
        val code = read(start, SCAN_BYTES + 0x400) ?: return null
        val counts = HashMap<Long, Int>()
        var i = 0
        while (i + 1 < SCAN_BYTES && i + 1 < code.size) {
            val h = (code[i].toInt() and 0xFF) or ((code[i + 1].toInt() and 0xFF) shl 8)
            if (h and 0xF800 == 0x4800) {
                val at = (((start + i + 4) and 0xFFFFFFFCL) + (h and 0xFF) * 4) - start
                if (at >= 0 && at + 4 <= code.size) {
                    val o = at.toInt()
                    val w = (code[o].toLong() and 0xFF) or ((code[o + 1].toLong() and 0xFF) shl 8) or
                        ((code[o + 2].toLong() and 0xFF) shl 16) or ((code[o + 3].toLong() and 0xFF) shl 24)
                    if (w in 0x03000000L until 0x03008000L) counts[w] = (counts[w] ?: 0) + 1
                }
            }
            i += 2
        }
        val ranked = counts.entries.sortedByDescending { it.value }
        val top = ranked.firstOrNull() ?: return null
        val next = ranked.getOrNull(1)?.value ?: 0
        return top.key.takeIf { top.value >= MIN_LOADS && top.value >= next * LEAD }
    }
}

/** The box ([TargetScreen]'s numbers) battler [battler] stands in: [playerIds] / [opponentIds] are
 * [SnapshotView.battlePlayerIds] / [SnapshotView.battleOpponentIds], so box and Pokémon agree as the target picker draws them
 * (the foes' first battler on the right). -1 = not on the field. */
fun gen3TargetBox(battler: Int, playerIds: List<Int>, opponentIds: List<Int>): Int = when (battler) {
    playerIds.getOrNull(0) -> TARGET_PLAYER_LEFT
    playerIds.getOrNull(1) -> TARGET_PLAYER_RIGHT
    opponentIds.getOrNull(0) -> TARGET_FOE_RIGHT
    opponentIds.getOrNull(1) -> TARGET_FOE_LEFT
    else -> -1
}

/** [gen3TargetBox] the other way: the battler in [box], or -1. */
fun gen3TargetBattler(box: Int, playerIds: List<Int>, opponentIds: List<Int>): Int = when (box) {
    TARGET_PLAYER_LEFT -> playerIds.getOrNull(0)
    TARGET_PLAYER_RIGHT -> playerIds.getOrNull(1)
    TARGET_FOE_RIGHT -> opponentIds.getOrNull(0)
    TARGET_FOE_LEFT -> opponentIds.getOrNull(1)
    else -> null
} ?: -1

/**
 * A retail Gen 3 double battle's target screen for move [move] chosen by battler [asking]. The game opens that screen for a
 * one-target move alone (HandleInputChooseMove: MOVE_TARGET_SELECTED, the only kind of its moves that asks; a move that hits
 * both foes, everyone or the user never does), and HandleInputChooseTarget's cursor steps over every battler on the field
 * but the one choosing: both foes and the partner, one of them a time. A fainted one is skipped there too, which the picker
 * draws dark by itself. Null = [asking] isn't on the player's side of the field.
 */
fun gen3TargetScreen(move: Int, asking: Int, playerIds: List<Int>, opponentIds: List<Int>): TargetScreen? {
    val self = gen3TargetBox(asking, playerIds, opponentIds)
    if (self != TARGET_PLAYER_LEFT && self != TARGET_PLAYER_RIGHT) return null
    val boxes = (playerIds + opponentIds).map { gen3TargetBox(it, playerIds, opponentIds) }.filter { it >= 0 && it != self }.sorted()
    return TargetScreen(move, boxes, together = false)
}
