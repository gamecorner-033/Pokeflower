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
    val lastShinySpecies: Int = 0,
    val routeSpecies: List<Int> = emptyList(),
    val routeTimeOfDay: Int = 1, // 0=Morning, 1=Day, 2=Night
    val scanResult: Int = 0,     // 0=idle, 1=spawned, 2=no tile nearby, 3=not on route/ToD
    val scanSeq: Int = 0,
    val romVersion: Int = 0,     // HGR_ROM_VERSION (e.g. 970 = v9.7, 0 = pre-9.7)
) {
    /** Effective shiny odds denominator based on HG Reloaded SHINY_ODDS (256/65536) + chain boost. */
    val effectiveShinyOddsDenom: Int
        get() {
            val bonus = if (active) (chainCount * 16).coerceAtMost(1024) else 0
            val num = (256 + bonus + 1).coerceAtLeast(1)
            return (65536 / num).coerceAtLeast(1)
        }

    val timeOfDayLabel: String
        get() = when (routeTimeOfDay) {
            0 -> "MORNING"
            2 -> "NIGHT"
            else -> "DAY"
        }
}

private suspend fun ItemUse.readDexNavRam(addr: Long, len: Int): ByteArray? =
    suspendCancellableCoroutine { cont -> readOnlineRam(addr, len) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.writeDexNavRam(addr: Long, bytes: ByteArray): Boolean =
    suspendCancellableCoroutine { cont -> writeOnlineRam(addr, bytes) { if (cont.isActive) cont.resume(it) } }

/**
 * Enhanced companion bridge for HeartGold Reloaded's `PFD1` v2 DexNav mailbox
 * at `0x023C74A0` (64 bytes, matching `include/pfd_dexnav.h`).
 *
 * The core hunting logic (route pool lookup, chain tracking, IV/HA/shiny bonuses,
 * and L+R / L+SEL / R+SEL controls) runs natively inside the ROM so standard
 * emulators and real hardware work standalone. PokeFlower reads/controls the
 * exact same state here to provide a live enhanced HUD with the current route's
 * full encounter list, effective shiny odds, and shiny-on-map species alerts.
 */
object OnlineDexNavBridge {
    private const val PFD_MAILBOX_ADDR = 0x023C74A0L
    private const val PFD_MAGIC = 0x50464431L // "PFD1"
    private const val PFD_VERSION = 2
    private const val PFD_SIZE = 0x40 // 64 bytes

    /**
     * Latest released HeartGold Reloaded ROM version code.
     * Supports both legacy 3-digit codes (970 = v9.7, 971 = v9.7.1) and 4-digit codes
     * (9732 = v9.7.3.2, 9800 = v9.8) via [normalizeRomVersion].
     */
    const val LATEST_HGR_ROM_VERSION = 9810

    fun normalizeRomVersion(code: Int): Int = when {
        code <= 0 -> 0
        code < 1000 -> code * 10
        else -> code
    }

    fun formatRomVersion(code: Int): String {
        val norm = normalizeRomVersion(code)
        if (norm <= 0) return "9.6 or older"
        val major = norm / 1000
        val minor = (norm / 100) % 10
        val patch = (norm / 10) % 10
        val rev = norm % 10
        return when {
            rev != 0 -> "$major.$minor.$patch.$rev"
            patch != 0 -> "$major.$minor.$patch"
            else -> "$major.$minor"
        }
    }

    fun isRomUpdateRecommended(detectedCode: Int, latestCode: Int = LATEST_HGR_ROM_VERSION): Boolean =
        normalizeRomVersion(detectedCode) in 0 until normalizeRomVersion(latestCode)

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
        if (cur != null && cur.size >= 6 && getLe32(cur, 0x00) == PFD_MAGIC && (cur[0x04].toInt() and 0xFF) >= PFD_VERSION) {
            return true
        }
        val buf = ByteArray(8)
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
        val buf = ByteArray(11)
        putLe32(buf, 0x00, PFD_MAGIC)
        buf[0x04] = PFD_VERSION.toByte()
        buf[0x05] = 1 // active
        buf[0x06] = 1 // scanReq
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
        if (buf.size < 0x20 || getLe32(buf, 0x00) != PFD_MAGIC) return null

        val routeList = ArrayList<Int>()
        if (buf.size >= PFD_SIZE) {
            val count = (buf[0x38].toInt() and 0xFF).coerceIn(0, 12)
            for (i in 0 until count) {
                val sp = getLe16(buf, 0x20 + i * 2)
                if (sp > 0) routeList.add(sp)
            }
        }
        val tod = if (buf.size >= 0x3A) (buf[0x39].toInt() and 0xFF) else 1
        val shinySp = if (buf.size >= 0x3C) getLe16(buf, 0x3A) else 0
        val scanResult = if (buf.size >= 0x3D) (buf[0x3C].toInt() and 0xFF) else 0
        val scanSeq = if (buf.size >= 0x3E) (buf[0x3D].toInt() and 0xFF) else 0
        val romVersion = if (buf.size >= 0x40) getLe16(buf, 0x3E) else 0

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
            lastShinySpecies = shinySp,
            routeSpecies = routeList,
            routeTimeOfDay = tod,
            scanResult = scanResult,
            scanSeq = scanSeq,
            romVersion = romVersion,
        )
    }
}
