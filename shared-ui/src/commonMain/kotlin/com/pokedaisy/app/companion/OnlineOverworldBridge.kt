package com.pokedaisy.app.companion

import com.pokedaisy.app.companion.data.HubGameId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private suspend fun ItemUse.readOwRam(addr: Long, len: Int): ByteArray? =
    suspendCancellableCoroutine { cont -> readOnlineRam(addr, len) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.writeOwRam(addr: Long, bytes: ByteArray): Boolean =
    suspendCancellableCoroutine { cont -> writeOnlineRam(addr, bytes) { if (cont.isActive) cont.resume(it) } }

/**
 * Experimental Phase 2 — Live Overworld Multiplayer bridge for HeartGold Reloaded.
 *
 * Syncs with the ROM's always-resident `PFO1` Main RAM mailbox at `0x023C7380`
 * (matching `include/pfo_multiplayer.h`, 288 bytes total):
 *   - Reads local player `(mapId, x, z, facing, state, gender)` published by the ROM
 *   - Posts to `POST /api/v1/overworld/sync` on the PokeFlower Hub (in-memory, 12s TTL)
 *   - Writes up to 8 same-map remote players back into `PFO1.remote[0..7]`
 *
 * Strictly opt-in; calling [clearMailbox] immediately despawns all remote ghosts.
 */
object OnlineOverworldBridge {
    private const val PFO_MAILBOX_ADDR = 0x023C7380L
    private const val PFO_MAGIC = 0x50464F31L // "PFO1"
    private const val PFO_VERSION = 1
    private const val PFO_MAX_REMOTE = 8
    private const val PFO_HEADER_SIZE = 0x20
    private const val PFO_SLOT_SIZE = 0x20
    private const val PFO_MAILBOX_SIZE = PFO_HEADER_SIZE + PFO_MAX_REMOTE * PFO_SLOT_SIZE // 288 B

    private const val POLL_INTERVAL_MS = 650L

    private fun putLe32(buf: ByteArray, off: Int, v: Long) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
        buf[off + 2] = ((v ushr 16) and 0xFF).toByte()
        buf[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun putLe16(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v and 0xFF).toByte()
        buf[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun getLe16(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8)

    private fun getLe32(buf: ByteArray, off: Int): Long =
        (buf[off].toLong() and 0xFF) or
            ((buf[off + 1].toLong() and 0xFF) shl 8) or
            ((buf[off + 2].toLong() and 0xFF) shl 16) or
            ((buf[off + 3].toLong() and 0xFF) shl 24)

    private fun stablePlayerHash(playerId: String): Long {
        var h = 2166136261L
        for (c in playerId) {
            h = (h xor c.code.toLong()) * 16777619L
            h = h and 0xFFFFFFFFL
        }
        return if (h == 0L) 1L else h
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
                '-', '_' -> 0x01BE
                '.' -> 0x01AD
                '!' -> 0x01AB
                '?' -> 0x01AC
                else -> 0x01DE
            }
        }
        return out
    }

    suspend fun applyLocalSprite(itemUse: ItemUse, spriteTag: Int): Boolean {
        if (!itemUse.canOnlineBattle()) return false
        val magicAndVer = ByteArray(6)
        putLe32(magicAndVer, 0x00, PFO_MAGIC)
        magicAndVer[0x04] = PFO_VERSION.toByte()
        // Leave byte 0x05 (enabled) untouched by writing header magic/ver then spriteTag at 0x14
        val tagBytes = ByteArray(2)
        putLe16(tagBytes, 0, spriteTag.coerceIn(0, 4095))
        val hdr = itemUse.readOwRam(PFO_MAILBOX_ADDR, 6)
        if (hdr == null || hdr.size < 6 || getLe32(hdr, 0x00) != PFO_MAGIC) {
            itemUse.writeOwRam(PFO_MAILBOX_ADDR, magicAndVer)
        }
        return itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x14L, tagBytes)
    }

    suspend fun clearMailbox(itemUse: ItemUse) {
        // Keep localSpriteOverride at 0x14 if user picked one; disable MP (byte 0x05 = 0) & wipe remote slots.
        itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x05L, byteArrayOf(0, 0))
        itemUse.writeOwRam(PFO_MAILBOX_ADDR + PFO_HEADER_SIZE.toLong(), ByteArray(PFO_MAX_REMOTE * PFO_SLOT_SIZE))
    }

    suspend fun runSyncLoop(
        itemUse: ItemUse,
        hub: OnlineHubClient,
        playerId: String,
        trainerName: String,
        gameId: String = HubGameId.HGRELOADED,
        localSpriteOverride: () -> Int = { 0 },
        isEnabled: () -> Boolean,
        onStatus: (sameMapCount: Int) -> Unit = {},
    ) {
        if (!itemUse.canOnlineBattle()) return
        try {
            // Initialize header so the ROM starts publishing local pose.
            val initHeader = ByteArray(PFO_HEADER_SIZE)
            putLe32(initHeader, 0x00, PFO_MAGIC)
            initHeader[0x04] = PFO_VERSION.toByte()
            initHeader[0x05] = 1
            putLe16(initHeader, 0x14, localSpriteOverride().coerceIn(0, 4095))
            itemUse.writeOwRam(PFO_MAILBOX_ADDR, initHeader)

            var lastFrame = -1L
            while (isEnabled()) {
                val hdr = itemUse.readOwRam(PFO_MAILBOX_ADDR, PFO_HEADER_SIZE)
                if (hdr == null || hdr.size < PFO_HEADER_SIZE) {
                    delay(POLL_INTERVAL_MS)
                    continue
                }
                val wantedTag = localSpriteOverride().coerceIn(0, 4095)
                if (getLe32(hdr, 0x00) != PFO_MAGIC || (hdr[0x05].toInt() and 0xFF) == 0) {
                    val wake = ByteArray(6)
                    putLe32(wake, 0x00, PFO_MAGIC)
                    wake[0x04] = PFO_VERSION.toByte()
                    wake[0x05] = 1
                    itemUse.writeOwRam(PFO_MAILBOX_ADDR, wake)
                }
                if (getLe16(hdr, 0x14) != wantedTag) {
                    val tagBuf = ByteArray(2)
                    putLe16(tagBuf, 0, wantedTag)
                    itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x14L, tagBuf)
                }

                val gender = hdr[0x07].toInt() and 1
                val mapId = getLe16(hdr, 0x08)
                val x = getLe16(hdr, 0x0A)
                val z = getLe16(hdr, 0x0C)
                val facing = hdr[0x0E].toInt() and 3
                val state = hdr[0x0F].toInt() and 0xFF
                val frame = getLe32(hdr, 0x10)

                if (frame != lastFrame && mapId > 0 && x > 0 && z > 0) {
                    lastFrame = frame
                    val remote = try {
                        hub.overworldSync(
                            playerId = playerId,
                            trainerName = trainerName,
                            gameId = gameId,
                            mapId = mapId,
                            x = x,
                            z = z,
                            facing = facing,
                            state = state,
                            gender = gender,
                            spriteTag = wantedTag,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        emptyList()
                    }

                    val count = minOf(remote.size, PFO_MAX_REMOTE)
                    val slotsBuf = ByteArray(PFO_MAX_REMOTE * PFO_SLOT_SIZE)
                    for (i in 0 until count) {
                        val p = remote[i]
                        val off = i * PFO_SLOT_SIZE
                        slotsBuf[off + 0x00] = 1 // active
                        slotsBuf[off + 0x01] = (if (p.gender != 0) 1 else 0).toByte()
                        slotsBuf[off + 0x02] = (p.facing and 3).toByte()
                        slotsBuf[off + 0x03] = (p.state and 0xFF).toByte()
                        putLe16(slotsBuf, off + 0x04, p.mapId)
                        putLe16(slotsBuf, off + 0x06, p.x)
                        putLe16(slotsBuf, off + 0x08, p.z)
                        putLe16(slotsBuf, off + 0x0A, p.spriteTag.coerceIn(0, 4095))
                        putLe32(slotsBuf, off + 0x0C, stablePlayerHash(p.playerId))
                        val enc = encodeGen4Name(p.trainerName, maxChars = 7)
                        for (c in 0 until 8) {
                            putLe16(slotsBuf, off + 0x10 + c * 2, enc[c])
                        }
                    }

                    itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x06L, byteArrayOf(count.toByte()))
                    itemUse.writeOwRam(PFO_MAILBOX_ADDR + PFO_HEADER_SIZE.toLong(), slotsBuf)
                    onStatus(count)
                }

                delay(POLL_INTERVAL_MS)
            }
        } finally {
            clearMailbox(itemUse)
            onStatus(0)
        }
    }
}
