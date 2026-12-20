package com.pokedaisy.app.companion

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class DexNavStatus(
    val active: Boolean,
    val targetSpecies: Int,
    val targetForm: Int,
    val chainCount: Int,
    val searchLevel: Int,
    val routeMapId: Int,
    val activeCount: Int,
    val routeMaxCap: Int,
    val guaranteedIvs: Int,
    val haChancePct: Int,
    val hasDexNav: Boolean,
    val shinyOnMap: Boolean,
)

private suspend fun ItemUse.readDexNavRam(addr: Long, len: Int): ByteArray? =
    suspendCancellableCoroutine { cont -> readOnlineRam(addr, len) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.writeDexNavRam(addr: Long, bytes: ByteArray): Boolean =
    suspendCancellableCoroutine { cont -> writeOnlineRam(addr, bytes) { if (cont.isActive) cont.resume(it) } }

/**
 * Companion bridge for HeartGold Reloaded's experimental `PFD1` DexNav mailbox
 * at `0x023C74A0` (32 bytes, matching `include/pfd_dexnav.h`).
 *
 * Allows PokeFlower to:
 *   - Select a DexNav hunt target species on the current route
 *   - Trigger an immediate radar scan (`scanReq = 1`) that spawns the target
 *   - Monitor live chain count, guaranteed IVs, HA chance %, and shiny-on-map alerts
 */
object OnlineDexNavBridge {
    private const val PFD_MAILBOX_ADDR = 0x023C74A0L
    private const val PFD_MAGIC = 0x50464431L // "PFD1"
    private const val PFD_VERSION = 1
    private const val PFD_SIZE = 0x20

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

    suspend fun ensureHeader(itemUse: ItemUse): Boolean {
        if (!itemUse.canOnlineBattle()) return false
        val cur = itemUse.readDexNavRam(PFD_MAILBOX_ADDR, 6)
        if (cur != null && cur.size >= 6 && getLe32(cur, 0x00) == PFD_MAGIC) return true
        val buf = ByteArray(PFD_SIZE)
        putLe32(buf, 0x00, PFD_MAGIC)
        buf[0x04] = PFD_VERSION.toByte()
        return itemUse.writeDexNavRam(PFD_MAILBOX_ADDR, buf)
    }

    suspend fun startHuntAndScan(
        itemUse: ItemUse,
        species: Int,
        form: Int = 0,
        maxCapOverride: Int = 0,
    ): Boolean {
        if (!itemUse.canOnlineBattle()) return false
        val buf = ByteArray(PFD_SIZE)
        putLe32(buf, 0x00, PFD_MAGIC)
        buf[0x04] = PFD_VERSION.toByte()
        buf[0x05] = 1 // active
        buf[0x06] = 1 // trigger immediate scan
        buf[0x07] = maxCapOverride.coerceIn(0, 10).toByte()
        putLe16(buf, 0x08, species)
        buf[0x0A] = form.coerceIn(0, 31).toByte()
        return itemUse.writeDexNavRam(PFD_MAILBOX_ADDR, buf)
    }

    suspend fun pulseScan(itemUse: ItemUse): Boolean {
        if (!itemUse.canOnlineBattle()) return false
        return itemUse.writeDexNavRam(PFD_MAILBOX_ADDR + 0x06L, byteArrayOf(1))
    }

    suspend fun stopHunt(itemUse: ItemUse): Boolean {
        if (!itemUse.canOnlineBattle()) return false
        return itemUse.writeDexNavRam(PFD_MAILBOX_ADDR + 0x05L, byteArrayOf(0, 0))
    }

    suspend fun readStatus(itemUse: ItemUse): DexNavStatus? {
        if (!itemUse.canOnlineBattle()) return null
        val buf = itemUse.readDexNavRam(PFD_MAILBOX_ADDR, PFD_SIZE) ?: return null
        if (buf.size < PFD_SIZE || getLe32(buf, 0x00) != PFD_MAGIC) return null
        return DexNavStatus(
            active = (buf[0x05].toInt() and 0xFF) != 0,
            targetSpecies = getLe16(buf, 0x08),
            targetForm = buf[0x0A].toInt() and 0xFF,
            shinyOnMap = (buf[0x0B].toInt() and 0xFF) != 0,
            chainCount = getLe16(buf, 0x0C),
            searchLevel = getLe16(buf, 0x0E),
            routeMapId = getLe16(buf, 0x10),
            activeCount = getLe16(buf, 0x12),
            routeMaxCap = getLe16(buf, 0x14),
            guaranteedIvs = getLe16(buf, 0x16),
            haChancePct = buf[0x18].toInt() and 0xFF,
            hasDexNav = (buf[0x19].toInt() and 0xFF) != 0,
        )
    }
}
