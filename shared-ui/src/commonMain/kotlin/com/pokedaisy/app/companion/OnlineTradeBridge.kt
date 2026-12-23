package com.pokedaisy.app.companion

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.time.TimeSource

data class TradeAnimationResult(
    val usedInGameTrade: Boolean,
    val evolvedSpecies: Int = 0,
    val placedInPc: Boolean = false,
    val savedOk: Boolean = false,
)

private suspend fun ItemUse.readTradeRam(addr: Long, len: Int): ByteArray? =
    suspendCancellableCoroutine { cont -> readOnlineRam(addr, len) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.writeTradeRam(addr: Long, bytes: ByteArray): Boolean =
    suspendCancellableCoroutine { cont -> writeOnlineRam(addr, bytes) { if (cont.isActive) cont.resume(it) } }

/**
 * Triggers HeartGold Reloaded's native in-game trade sequence (`PFT1` mailbox at
 * `0x023C7340` + 472-byte staging buffer at `0x023D0600`, matching `include/pft_trade.h`).
 *
 * When the game is idle in the overworld on a PFT1-capable HG Reloaded ROM:
 *   - Plays the authentic HGSS trade animation
 *   - Registers the received Pokemon in the Pokedex
 *   - Triggers native trade evolution (including held-item evolutions)
 *   - Places the received Pokemon into the PC Box
 *   - Runs HGSS's native flash save so RAM and `.sav` stay in sync
 *
 * If the ROM does not support PFT1 or the player is not idle in the overworld,
 * clears the mailbox after a short handshake window and returns
 * `usedInGameTrade = false` so the caller falls back cleanly to PC Box delivery.
 */
object OnlineTradeBridge {
    private const val PFT_MAILBOX_ADDR = 0x023C7340L
    private const val PFT_MON_STAGE_ADDR = 0x023D0600L
    private const val PFT_MAGIC = 0x50465431L // "PFT1"
    private const val PFT_VERSION = 1

    private const val PFT_STATE_IDLE = 0
    private const val PFT_STATE_LAUNCH_REQ = 1
    private const val PFT_STATE_RUNNING = 2
    private const val PFT_STATE_DONE = 3
    private const val PFT_STATE_SAVE_REQ = 5

    /**
     * Requests HeartGold Reloaded to run its vanilla Pokécenter save sequence
     * (common script 2073: Save Stats box + "Saving a lot of data..." + flash write + save chime)
     * on the very next idle overworld frame. Safe no-op on ROMs without PFT1 support.
     */
    suspend fun triggerInGameSave(itemUse: ItemUse): Boolean {
        if (!itemUse.canOnlineBattle()) return false
        val mailbox = ByteArray(PFT_MAILBOX_SIZE)
        putLe32(mailbox, 0x00, PFT_MAGIC)
        mailbox[0x04] = PFT_VERSION.toByte()
        mailbox[0x05] = PFT_STATE_SAVE_REQ.toByte()
        return itemUse.writeTradeRam(PFT_MAILBOX_ADDR, mailbox)
    }

    private const val PFT_MAILBOX_SIZE = 0x20
    private const val PARTY_MON_SIZE = 236
    private const val HANDSHAKE_TIMEOUT_MS = 1_500L
    private const val SEQUENCE_TIMEOUT_MS = 45_000L

    private fun padTo236(pk4: ByteArray): ByteArray {
        if (pk4.size == PARTY_MON_SIZE) return pk4
        val out = ByteArray(PARTY_MON_SIZE)
        pk4.copyInto(out, 0, 0, minOf(pk4.size, PARTY_MON_SIZE))
        return out
    }

    private fun encodeGen4Name(name: String, maxChars: Int = 7): IntArray {
        val out = IntArray(maxChars + 1) { 0xFFFF }
        val trimmed = name.take(maxChars)
        for (i in trimmed.indices) {
            val c = trimmed[i]
            out[i] = when (c) {
                in '0'..'9' -> 0x0121 + (c - '0')
                in 'A'..'Z' -> 0x012B + (c - 'A')
                in 'a'..'z' -> 0x0145 + (c - 'a')
                ' ' -> 0x01DE
                '-' -> 0x01BE
                '_' -> 0x01BE
                '.' -> 0x01AD
                '!' -> 0x01AB
                '?' -> 0x01AC
                else -> 0x01DE
            }
        }
        return out
    }

    private fun putLe32(buf: ByteArray, off: Int, v: Long) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun getLe32(buf: ByteArray, off: Int): Long =
        (buf[off].toLong() and 0xFF) or
            ((buf[off + 1].toLong() and 0xFF) shl 8) or
            ((buf[off + 2].toLong() and 0xFF) shl 16) or
            ((buf[off + 3].toLong() and 0xFF) shl 24)

    private fun getLe16(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8)

    private suspend fun clearMailbox(itemUse: ItemUse) {
        itemUse.writeTradeRam(PFT_MAILBOX_ADDR, ByteArray(PFT_MAILBOX_SIZE))
    }

    suspend fun tryRunInGameTrade(
        itemUse: ItemUse,
        sentPk4: ByteArray?,
        recvPk4: ByteArray,
        partnerName: String,
        partnerGender: Int = 0,
        isWifiGts: Boolean = true,
    ): TradeAnimationResult {
        if (!itemUse.canOnlineBattle()) {
            return TradeAnimationResult(usedInGameTrade = false)
        }

        val recv236 = padTo236(recvPk4)
        val sent236 = padTo236(sentPk4 ?: recvPk4)
        val stage = ByteArray(PARTY_MON_SIZE * 2)
        sent236.copyInto(stage, 0)
        recv236.copyInto(stage, PARTY_MON_SIZE)

        if (!itemUse.writeTradeRam(PFT_MON_STAGE_ADDR, stage)) {
            return TradeAnimationResult(usedInGameTrade = false)
        }

        val mailbox = ByteArray(PFT_MAILBOX_SIZE)
        putLe32(mailbox, 0x00, PFT_MAGIC)
        mailbox[0x04] = PFT_VERSION.toByte()
        mailbox[0x05] = PFT_STATE_LAUNCH_REQ.toByte()
        mailbox[0x06] = if (isWifiGts) 1 else 0
        mailbox[0x07] = if (partnerGender != 0) 1 else 0
        val encodedName = encodeGen4Name(partnerName, maxChars = 7)
        for (i in 0 until 8) {
            val ch = if (i < encodedName.size) encodedName[i] else 0xFFFF
            mailbox[0x0C + i * 2] = (ch and 0xFF).toByte()
            mailbox[0x0C + i * 2 + 1] = ((ch ushr 8) and 0xFF).toByte()
        }

        if (!itemUse.writeTradeRam(PFT_MAILBOX_ADDR, mailbox)) {
            return TradeAnimationResult(usedInGameTrade = false)
        }

        val start = TimeSource.Monotonic.markNow()
        var accepted = false

        while (true) {
            delay(150)
            val raw = itemUse.readTradeRam(PFT_MAILBOX_ADDR, PFT_MAILBOX_SIZE)
            if (raw == null || raw.size < PFT_MAILBOX_SIZE || getLe32(raw, 0) != PFT_MAGIC) {
                return TradeAnimationResult(usedInGameTrade = accepted)
            }
            val st = raw[0x05].toInt() and 0xFF
            if (st == PFT_STATE_RUNNING || st == PFT_STATE_SAVE_REQ) {
                accepted = true
            } else if (st == PFT_STATE_DONE) {
                val evolved = getLe16(raw, 0x08)
                val placed = (raw[0x0A].toInt() and 0xFF) != 0
                val saved = (raw[0x0B].toInt() and 0xFF) != 0
                clearMailbox(itemUse)
                return TradeAnimationResult(
                    usedInGameTrade = true,
                    evolvedSpecies = evolved,
                    placedInPc = placed,
                    savedOk = saved,
                )
            }

            val elapsed = start.elapsedNow().inWholeMilliseconds
            if (!accepted && elapsed >= HANDSHAKE_TIMEOUT_MS) {
                clearMailbox(itemUse)
                return TradeAnimationResult(usedInGameTrade = false)
            }
            if (elapsed >= SEQUENCE_TIMEOUT_MS) {
                clearMailbox(itemUse)
                return TradeAnimationResult(usedInGameTrade = accepted)
            }
        }
    }
}
