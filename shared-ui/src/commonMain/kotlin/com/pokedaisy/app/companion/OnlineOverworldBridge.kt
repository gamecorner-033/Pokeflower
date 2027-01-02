package com.pokedaisy.app.companion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pokedaisy.app.companion.data.CrossGameMon
import com.pokedaisy.app.companion.data.HubGameId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.time.TimeSource

private const val OW_RAM_TIMEOUT_MS = 2_000L

private suspend fun ItemUse.readOwRam(addr: Long, len: Int): ByteArray? =
    withTimeoutOrNull(OW_RAM_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont -> readOnlineRam(addr, len) { if (cont.isActive) cont.resume(it) } }
    }

private suspend fun ItemUse.writeOwRam(addr: Long, bytes: ByteArray): Boolean =
    withTimeoutOrNull(OW_RAM_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont -> writeOnlineRam(addr, bytes) { if (cont.isActive) cont.resume(it) } }
    } ?: false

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

    // PFO1.reserved0 (+0x16, u16) ownership & capability bitflags (zero-collision contract with Native DS Wi-Fi)
    internal const val PFO_OUTFIT_PENDING_BIT = 0x0001
    internal const val PFO_OWNER_MASK = 0x0006
    internal const val PFO_OWNER_NONE = 0x0000
    internal const val PFO_OWNER_POKEFLOWER = 0x0002
    internal const val PFO_OWNER_NATIVE_WIFI = 0x0004
    internal const val PFO_FLAG_LOCAL_WFC_READY = 0x0008
    internal const val PFO_FLAG_PF_WFC_CAPABLE = 0x0040

    // PfoRemotePlayer.active (+0x00, u8) per-peer capability bitflags
    internal const val PFO_REMOTE_ACTIVE = 0x01
    internal const val PFO_REMOTE_CLIENT_DS = 0x02
    internal const val PFO_REMOTE_WFC_CAPABLE = 0x04
    internal const val PFO_REMOTE_HAS_WFC_PID = 0x08

    // PFI1 — Overworld Multiplayer Interaction & Vanilla DS Textbox Bridge (0x023C74E0..0x023C751F, 64 B)
    private const val PFOI_MAILBOX_ADDR = 0x023C74E0L
    private const val PFOI_MAGIC = 0x50464931L // "PFI1"
    private const val PFOI_VERSION = 1
    private const val PFOI_MAILBOX_SIZE = 0x40

    private const val PFOI_OUT_NONE = 0
    private const val PFOI_OUT_BATTLE_SINGLE = 1
    private const val PFOI_OUT_BATTLE_DOUBLE = 2
    private const val PFOI_OUT_TRADE = 3
    private const val PFOI_OUT_WFC_INVITE = 4

    private const val PFOI_IN_NONE = 0
    private const val PFOI_IN_BATTLE_INVITE = 1
    private const val PFOI_IN_TRADE_INVITE = 2
    private const val PFOI_IN_NOTICE = 3

    private const val PFOI_NOTICE_BATTLE_SENT = 1
    private const val PFOI_NOTICE_BATTLE_ACCEPTED = 2
    private const val PFOI_NOTICE_BATTLE_DECLINED = 3
    private const val PFOI_NOTICE_TRADE_SENT = 4
    private const val PFOI_NOTICE_TRADE_READY = 5
    private const val PFOI_NOTICE_TRADE_DECLINED = 6
    private const val PFOI_NOTICE_CONNECT_FAILED = 7
    private const val PFOI_NOTICE_WFC_CLUB_INVITE = 8
    private const val PFOI_NOTICE_WFC_CLUB_ACCEPTED = 9

    private const val PFOI_RESP_NONE = 0
    private const val PFOI_RESP_ACCEPTED = 1
    private const val PFOI_RESP_DECLINED = 2

    // PFF1 — Overworld Multiplayer Remote Follower Pokemon Mailbox (0x023C7520..0x023C759F, 128 B)
    private const val PFOF_MAILBOX_ADDR = 0x023C7520L
    private const val PFOF_MAGIC = 0x50464631L // "PFF1"
    private const val PFOF_VERSION = 1
    private const val PFOF_HEADER_SIZE = 0x20
    private const val PFOF_SLOT_SIZE = 0x0C
    private const val PFOF_MAILBOX_SIZE = PFOF_HEADER_SIZE + PFO_MAX_REMOTE * PFOF_SLOT_SIZE // 128 B

    // PFW1 — Overworld Multiplayer WFC / Friend Code Sidecar Mailbox (0x023C75C0..0x023C75FF, 64 B)
    internal const val PFOW_MAILBOX_ADDR = 0x023C75C0L
    internal const val PFOW_MAGIC = 0x50465731L // "PFW1"
    internal const val PFOW_VERSION = 1
    internal const val PFOW_MAILBOX_SIZE = 0x40

    // Fixed ARM9 live WifiList RAM shadow (Save_WifiList_Get @ 0x0202C6F4 -> 0x021D2230; gs_profile_id at +0x1C)
    private const val HGSS_WIFILIST_MYPID_ADDR = 0x021D224CL
    internal const val GEN4_WFC_GAMECODE = 0x4144414AL // "ADAJ" (shared Gen 4 DP/Pt/HG/SS DWC gamecode @ WifiList+0x24)

    private const val POLL_INTERVAL_MS = 320L
    private const val LOBBY_POLL_INTERVAL_MS = 2_500L
    private const val KEEPALIVE_INTERVAL_MS = 6_000L
    private const val MAX_NET_ERRORS = 3
    private const val MAX_RAM_ERRORS = 6
    private const val MAX_SYNC_ERRORS = 4

    /** Observable active overworld Link Trade room code (set when initiated/accepted in overworld). */
    var activeOverworldTradeCode by mutableStateOf<String?>(null)
        private set

    var activeOverworldTradePartner by mutableStateOf("")
        private set

    fun clearOverworldTradeRoom() {
        activeOverworldTradeCode = null
        activeOverworldTradePartner = ""
    }

    private data class PendingPrompt(
        val inSeq: Int,
        val challenge: HubBattleChallenge,
        val isTrade: Boolean,
        val tradeRoomCode: String,
    )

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

    internal fun stablePlayerHash(playerId: String): Long {
        var h = 2166136261L
        for (c in playerId) {
            h = (h xor c.code.toLong()) * 16777619L
            h = h and 0xFFFFFFFFL
        }
        return if (h == 0L) 1L else h
    }

    /**
     * Exact Nintendo DS DWC 2.2 CRC-8 (MSB-first, poly 0x07, init 0x00) verified against
     * HeartGold US `DWC_GsProfileIdToFriendKey` (`0x0209FCC8` -> `0x020E37D8`/`0x020E3818`).
     */
    internal fun calcDwcCrc8(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
            }
        }
        return crc and 0xFF
    }

    /** 7-bit DWC Friend Code checksum for a 32-bit Gen 4 GameSpy PID (`0..127`). */
    internal fun dwcFriendCodeChecksum7(dwcPid: Long, gamecode: Long = GEN4_WFC_GAMECODE): Int {
        val pid = dwcPid and 0xFFFFFFFFL
        if (pid == 0L) return 0
        val buf = ByteArray(8)
        putLe32(buf, 0, pid)
        putLe32(buf, 4, gamecode and 0xFFFFFFFFL)
        return calcDwcCrc8(buf) and 0x7F
    }

    /** Format a 32-bit Gen 4 GameSpy/DWC PID as its exact 12-digit Pal Pad Friend Code (`XXXX-XXXX-XXXX`). */
    fun formatGen4FriendCode(dwcPid: Long, gamecode: Long = GEN4_WFC_GAMECODE): String {
        val pid = dwcPid and 0xFFFFFFFFL
        if (pid == 0L) return ""
        val csum7 = dwcFriendCodeChecksum7(pid, gamecode).toLong()
        val fcNum = (csum7 shl 32) or pid
        val digits = fcNum.toString().padStart(12, '0')
        return "${digits.substring(0, 4)}-${digits.substring(4, 8)}-${digits.substring(8, 12)}"
    }

    /** Extract the 32-bit GameSpy/DWC PID from a 12-digit Friend Code string (returns 0 if invalid/blank). */
    fun parseFriendCodePid(friendCode: String): Long {
        val digits = friendCode.filter { it.isDigit() }
        if (digits.length != 12) return 0L
        val num = digits.toLongOrNull() ?: return 0L
        return num and 0xFFFFFFFFL
    }

    internal fun isNativeWifiOwned(enabled: Int, reserved0: Int): Boolean =
        enabled != 0 && (reserved0 and PFO_OWNER_MASK) == PFO_OWNER_NATIVE_WIFI

    internal fun claimPokeFlowerOwner(reserved0: Int, wfcCapable: Boolean): Int {
        val base = (reserved0 and (PFO_OWNER_MASK or PFO_FLAG_PF_WFC_CAPABLE).inv()) or PFO_OWNER_POKEFLOWER
        return if (wfcCapable) base or PFO_FLAG_PF_WFC_CAPABLE else base
    }

    internal fun clearPokeFlowerOwner(reserved0: Int): Int =
        reserved0 and (PFO_OWNER_MASK or PFO_FLAG_PF_WFC_CAPABLE).inv()

    internal fun encodeGen4Name(name: String, maxChars: Int = 7): IntArray {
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
                '.' -> 0x01AE
                '!' -> 0x01AB
                '?' -> 0x01AC
                else -> 0x01DE
            }
        }
        return out
    }

    internal fun packRemotePlayerSlot(dst: ByteArray, off: Int, p: HubOverworldPlayer) {
        val effectivePid = if (p.dwcPid > 0L) p.dwcPid and 0xFFFFFFFFL else parseFriendCodePid(p.friendCode)
        val isDs = p.clientKind.equals("ds", ignoreCase = true)
        var activeFlags = PFO_REMOTE_ACTIVE
        if (isDs) activeFlags = activeFlags or PFO_REMOTE_CLIENT_DS
        if (p.wfcCapable || isDs) activeFlags = activeFlags or PFO_REMOTE_WFC_CAPABLE
        if (effectivePid > 0L) activeFlags = activeFlags or PFO_REMOTE_HAS_WFC_PID

        dst[off + 0x00] = activeFlags.toByte()
        dst[off + 0x01] = (if (p.gender != 0) 1 else 0).toByte()
        dst[off + 0x02] = (p.facing and 3).toByte()
        dst[off + 0x03] = (p.state and 0xFF).toByte()
        putLe16(dst, off + 0x04, p.mapId)
        putLe16(dst, off + 0x06, p.x)
        putLe16(dst, off + 0x08, p.z)
        putLe16(dst, off + 0x0A, p.spriteTag.coerceIn(0, 4095))
        putLe32(dst, off + 0x0C, stablePlayerHash(p.playerId))
        val enc = encodeGen4Name(p.trainerName, maxChars = 7)
        for (c in 0 until 8) {
            putLe16(dst, off + 0x10 + c * 2, enc[c])
        }
    }

    internal fun packPfw1Mailbox(
        localDwcPid: Long,
        wfcCapable: Boolean,
        remote: List<HubOverworldPlayer>,
        inFromDwcPid: Long = 0L,
    ): ByteArray {
        val buf = ByteArray(PFOW_MAILBOX_SIZE)
        putLe32(buf, 0x00, PFOW_MAGIC)
        buf[0x04] = PFOW_VERSION.toByte()
        val locPid = localDwcPid and 0xFFFFFFFFL
        var localFlags = 0
        if (locPid > 0L) localFlags = localFlags or 0x02
        if (wfcCapable) localFlags = localFlags or 0x04
        buf[0x05] = localFlags.toByte()
        buf[0x06] = (if (locPid > 0L) dwcFriendCodeChecksum7(locPid) else 0).toByte()
        putLe32(buf, 0x08, locPid)

        val count = minOf(remote.size, PFO_MAX_REMOTE)
        for (i in 0 until count) {
            val p = remote[i]
            val rPid = if (p.dwcPid > 0L) p.dwcPid and 0xFFFFFFFFL else parseFriendCodePid(p.friendCode)
            putLe32(buf, 0x0C + i * 4, rPid)
            buf[0x2C + i] = (if (rPid > 0L) dwcFriendCodeChecksum7(rPid) else 0).toByte()
        }

        val invPid = inFromDwcPid and 0xFFFFFFFFL
        putLe32(buf, 0x34, invPid)
        buf[0x38] = (if (invPid > 0L) dwcFriendCodeChecksum7(invPid) else 0).toByte()
        return buf
    }

    suspend fun readLocalSprite(itemUse: ItemUse): Int? {
        if (!itemUse.canOnlineBattle()) return null
        val hdr = itemUse.readOwRam(PFO_MAILBOX_ADDR, 0x16) ?: return null
        if (hdr.size < 0x16 || getLe32(hdr, 0x00) != PFO_MAGIC) return null
        return getLe16(hdr, 0x14).coerceIn(0, 4095)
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
        // Never touch PFO1/PFI1/PFF1/PFW1 if Native DS Wi-Fi currently owns the session!
        val hdr = itemUse.readOwRam(PFO_MAILBOX_ADDR, PFO_HEADER_SIZE)
        if (hdr != null && hdr.size >= PFO_HEADER_SIZE && getLe32(hdr, 0x00) == PFO_MAGIC) {
            val reserved0 = getLe16(hdr, 0x16)
            if ((reserved0 and PFO_OWNER_MASK) == PFO_OWNER_NATIVE_WIFI) {
                return
            }
            val clearedReserved0 = clearPokeFlowerOwner(reserved0)
            val r0Buf = ByteArray(2)
            putLe16(r0Buf, 0, clearedReserved0)
            itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x16L, r0Buf)
            itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x1CL, ByteArray(2)) // pfHeartbeat = 0
        }
        // Keep localSpriteOverride at 0x14 if user picked one; disable MP (byte 0x05 = 0) & wipe remote slots + PFOI + PFOF + PFW1.
        itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x05L, byteArrayOf(0, 0))
        itemUse.writeOwRam(PFO_MAILBOX_ADDR + PFO_HEADER_SIZE.toLong(), ByteArray(PFO_MAX_REMOTE * PFO_SLOT_SIZE))
        itemUse.writeOwRam(PFOI_MAILBOX_ADDR, ByteArray(PFOI_MAILBOX_SIZE))
        itemUse.writeOwRam(PFOF_MAILBOX_ADDR, ByteArray(PFOF_MAILBOX_SIZE))
        itemUse.writeOwRam(PFOW_MAILBOX_ADDR, ByteArray(PFOW_MAILBOX_SIZE))
    }

    private suspend fun writeInboundPrompt(
        itemUse: ItemUse,
        inType: Int,
        inNoticeId: Int,
        inSubFormat: Int,
        inSeq: Int,
        challengeId: Int,
        fromHash: Long,
        trainerName: String,
    ): Boolean {
        // Write name + metadata first (+0x10..+0x27), then trigger bytes (+0x0C..+0x0F) last so ROM sees atomic data.
        val body = ByteArray(0x18)
        putLe32(body, 0x00, challengeId.toLong() and 0xFFFFFFFFL)
        putLe32(body, 0x04, fromHash and 0xFFFFFFFFL)
        val enc = encodeGen4Name(trainerName, maxChars = 7)
        for (i in 0 until 8) {
            putLe16(body, 0x08 + i * 2, enc[i])
        }
        val okBody = itemUse.writeOwRam(PFOI_MAILBOX_ADDR + 0x10L, body)
        if (!okBody) return false
        val trig = byteArrayOf(
            (inType and 0xFF).toByte(),
            (inNoticeId and 0xFF).toByte(),
            (inSubFormat and 0xFF).toByte(),
            (inSeq and 0xFF).toByte(),
        )
        return itemUse.writeOwRam(PFOI_MAILBOX_ADDR + 0x0CL, trig)
    }

    private fun isBattleBridgeIdle(): Boolean {
        val phase = OnlineBattleBridge.state.phase
        return phase == OnlineBattlePhase.IDLE ||
            phase == OnlineBattlePhase.FINISHED ||
            phase == OnlineBattlePhase.ERROR
    }

    suspend fun runSyncLoop(
        itemUse: ItemUse,
        hub: OnlineHubClient,
        playerId: String,
        trainerName: String,
        gameId: String = HubGameId.HGRELOADED,
        wfcCapable: Boolean = true,
        localSpriteOverride: () -> Int = { 0 },
        onLocalSpriteChanged: (Int) -> Unit = {},
        isEnabled: () -> Boolean,
        onStatus: (sameMapCount: Int) -> Unit = {},
        onWfcNotice: (String) -> Unit = {},
        onDisconnected: (reason: String) -> Unit = {},
    ) {
        if (!itemUse.canOnlineBattle()) return
        var disconnectedReason: String? = null
        var ownsMailbox = false
        try {
            // Zero-collision ownership check: read full 32-byte PFO1 header before claiming PFO1.
            val initHdr = itemUse.readOwRam(PFO_MAILBOX_ADDR, PFO_HEADER_SIZE)
            val initMagicOk = initHdr != null && initHdr.size >= PFO_HEADER_SIZE && getLe32(initHdr, 0x00) == PFO_MAGIC
            val initEnabled = if (initMagicOk) (initHdr!![0x05].toInt() and 0xFF) else 0
            val initReserved0 = if (initMagicOk) getLe16(initHdr!!, 0x16) else 0
            if (initMagicOk && isNativeWifiOwned(initEnabled, initReserved0)) {
                disconnectedReason = "In-game DS Wi-Fi MP is active — disconnect via Link Radar first."
                return
            }

            // Preserve any outfit already loaded from save var 0x4029 in the ROM mailbox.
            val existingRomTag = if (initMagicOk) getLe16(initHdr!!, 0x14).coerceIn(0, 4095) else (readLocalSprite(itemUse) ?: 0)
            var lastWantedTag = localSpriteOverride().coerceIn(0, 4095)
            var lastRomTag = existingRomTag
            if (lastWantedTag == 0 && existingRomTag != 0) {
                lastWantedTag = existingRomTag
                onLocalSpriteChanged(existingRomTag)
            }

            // RMW reserved0 (+0x16) to claim PFO_OWNER_POKEFLOWER while preserving bit 0 (Outfit Case trigger).
            val claimedReserved0 = claimPokeFlowerOwner(initReserved0, wfcCapable)
            val r0Buf = ByteArray(2)
            putLe16(r0Buf, 0, claimedReserved0)
            if (!itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x16L, r0Buf)) {
                disconnectedReason = "Game bridge unavailable"
                return
            }
            // Write only bytes 0x00..0x05 (magic/version/enabled) + 0x14 (spriteTag) so reserved0 is never clobbered.
            val wakeInit = ByteArray(6)
            putLe32(wakeInit, 0x00, PFO_MAGIC)
            wakeInit[0x04] = PFO_VERSION.toByte()
            wakeInit[0x05] = 1
            if (!itemUse.writeOwRam(PFO_MAILBOX_ADDR, wakeInit)) {
                disconnectedReason = "Game bridge unavailable"
                return
            }
            ownsMailbox = true
            if (lastWantedTag != existingRomTag) {
                val tagBuf = ByteArray(2)
                putLe16(tagBuf, 0, lastWantedTag)
                itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x14L, tagBuf)
                lastRomTag = lastWantedTag
            }

            // Initialize PFI1 interaction mailbox cleanly so ROM can publish A-button ghost interactions.
            val initPfoi = ByteArray(PFOI_MAILBOX_SIZE)
            putLe32(initPfoi, 0x00, PFOI_MAGIC)
            initPfoi[0x04] = PFOI_VERSION.toByte()
            itemUse.writeOwRam(PFOI_MAILBOX_ADDR, initPfoi)

            // Initialize PFF1 follower mailbox cleanly so ROM can publish local follower & render remote followers.
            val initPfof = ByteArray(PFOF_MAILBOX_SIZE)
            putLe32(initPfof, 0x00, PFOF_MAGIC)
            initPfof[0x04] = PFOF_VERSION.toByte()
            itemUse.writeOwRam(PFOF_MAILBOX_ADDR, initPfof)

            // Initialize PFW1 WFC/Friend-Code sidecar mailbox cleanly.
            itemUse.writeOwRam(PFOW_MAILBOX_ADDR, packPfw1Mailbox(0L, wfcCapable, emptyList()))

            // Seed peer lead Pokemon map from lobby right away so remote followers appear immediately.
            val peerLeadMon = mutableMapOf<String, HubMonSummary>()
            runCatching {
                withContext(Dispatchers.IO) { hub.fetchLobby(playerId) }
            }.getOrNull()?.players?.forEach { pl ->
                pl.party.firstOrNull()?.takeIf { it.species > 0 }?.let { peerLeadMon[pl.playerId] = it }
            }

            var lastFrame = -1L
            var hasSeenValidFrame = false
            var consecutiveRamErrors = 0
            var consecutiveNetErrors = 0
            var consecutiveSyncErrors = 0
            var consecutiveCoordErrors = 0
            var lastNetCheckMark = TimeSource.Monotonic.markNow()
            var lastLobbyPollMark = TimeSource.Monotonic.markNow()
            var pfHeartbeat = 1
            var localDwcPid = if (initMagicOk) getLe32(initHdr!!, 0x18) else 0L
            var localFriendCode = if (localDwcPid > 0L) formatGen4FriendCode(localDwcPid) else ""
            if (localDwcPid > 0L) {
                hub.localDwcPid = localDwcPid
                hub.localFriendCode = localFriendCode
            }
            var pidFallbackTicks = 0
            var lastHandledServerInvSeq = 0
            var lastInFromDwcPid = 0L
            var pendingOutWfcTargetHash = 0L
            var pendingOutWfcAction = 0

            var lastRemotePlayers: List<HubOverworldPlayer> = emptyList()
            var lastOutSeq = 0
            var nextInSeq = 1
            var lastRespSeq = 0
            var pendingPrompt: PendingPrompt? = null
            val handledChallengeIds = mutableSetOf<Int>()
            val autoLaunchedChallengeIds = mutableSetOf<Int>()
            val watchedOutboundTargets = mutableSetOf<String>()
            val completedTradeCodes = mutableSetOf<String>()

            fun allocInSeq(): Int {
                val v = nextInSeq
                nextInSeq = if (nextInSeq >= 254) 1 else nextInSeq + 1
                return v
            }

            while (isEnabled()) {
                val hdr = itemUse.readOwRam(PFO_MAILBOX_ADDR, PFO_HEADER_SIZE)
                if (hdr == null || hdr.size < PFO_HEADER_SIZE) {
                    consecutiveRamErrors++
                    if (consecutiveRamErrors >= MAX_RAM_ERRORS) {
                        disconnectedReason = "Game bridge lost"
                        return
                    }
                    delay(POLL_INTERVAL_MS)
                    continue
                }
                consecutiveRamErrors = 0

                val magicOk = getLe32(hdr, 0x00) == PFO_MAGIC
                if (!magicOk && hasSeenValidFrame) {
                    consecutiveSyncErrors++
                    if (consecutiveSyncErrors >= MAX_SYNC_ERRORS) {
                        disconnectedReason = "Overworld sync error"
                        return
                    }
                }

                val curEnabled = hdr[0x05].toInt() and 0xFF
                val curReserved0 = getLe16(hdr, 0x16)
                if (magicOk && isNativeWifiOwned(curEnabled, curReserved0)) {
                    ownsMailbox = false
                    disconnectedReason = "In-game DS Wi-Fi MP is active — disconnect via Link Radar first."
                    return
                }

                // Refresh local save's WFC PID from PFO1+0x18 (fallback: fixed ARM9 WifiList+0x1C @ 0x021D224C)
                val mbPid = if (magicOk) getLe32(hdr, 0x18) else 0L
                if (mbPid > 0L && mbPid != localDwcPid) {
                    localDwcPid = mbPid
                    localFriendCode = formatGen4FriendCode(localDwcPid)
                    hub.localDwcPid = localDwcPid
                    hub.localFriendCode = localFriendCode
                } else if (localDwcPid == 0L && (pidFallbackTicks++ % 16 == 0)) {
                    val rawPid = itemUse.readOwRam(HGSS_WIFILIST_MYPID_ADDR, 4)
                    val fbPid = if (rawPid != null && rawPid.size >= 4) getLe32(rawPid, 0) else 0L
                    if (fbPid in 1L..0x7FFFFFFFL) {
                        localDwcPid = fbPid
                        localFriendCode = formatGen4FriendCode(localDwcPid)
                        hub.localDwcPid = localDwcPid
                        hub.localFriendCode = localFriendCode
                    }
                }

                val wantedTag = localSpriteOverride().coerceIn(0, 4095)
                val romTag = getLe16(hdr, 0x14).coerceIn(0, 4095)
                val expectedOwnerBits = claimPokeFlowerOwner(if (magicOk) curReserved0 else 0, wfcCapable)
                if (!magicOk || curEnabled == 0 || expectedOwnerBits != curReserved0) {
                    val r0 = ByteArray(2)
                    putLe16(r0, 0, expectedOwnerBits)
                    itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x16L, r0)
                    val wake = ByteArray(6)
                    putLe32(wake, 0x00, PFO_MAGIC)
                    wake[0x04] = PFO_VERSION.toByte()
                    wake[0x05] = 1
                    if (!itemUse.writeOwRam(PFO_MAILBOX_ADDR, wake)) {
                        consecutiveSyncErrors++
                    }
                }
                // Increment pfHeartbeat (+0x1C u16) each tick so the ROM sees an active PokeFlower bridge
                val hbBuf = ByteArray(2)
                putLe16(hbBuf, 0, pfHeartbeat)
                pfHeartbeat = if (pfHeartbeat >= 65534) 1 else pfHeartbeat + 1
                itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x1CL, hbBuf)

                if (wantedTag != lastWantedTag) {
                    val tagBuf = ByteArray(2)
                    putLe16(tagBuf, 0, wantedTag)
                    if (!itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x14L, tagBuf)) {
                        consecutiveSyncErrors++
                    } else {
                        lastWantedTag = wantedTag
                        lastRomTag = wantedTag
                    }
                } else if (romTag != lastRomTag) {
                    lastRomTag = romTag
                    lastWantedTag = romTag
                    onLocalSpriteChanged(romTag)
                }

                val gender = hdr[0x07].toInt() and 1
                val mapId = getLe16(hdr, 0x08)
                val x = getLe16(hdr, 0x0A)
                val z = getLe16(hdr, 0x0C)
                val facing = hdr[0x0E].toInt() and 3
                val state = hdr[0x0F].toInt() and 0xFF
                val frame = getLe32(hdr, 0x10)

                val coordsCorrupt = mapId > 2000 || x > 4096 || z > 4096
                if (coordsCorrupt) {
                    consecutiveCoordErrors++
                    if (consecutiveCoordErrors >= MAX_RAM_ERRORS) {
                        disconnectedReason = "Overworld sync error"
                        return
                    }
                } else {
                    consecutiveCoordErrors = 0
                }

                if ((frame != lastFrame || pendingOutWfcAction != 0) && mapId in 1..2000 && x in 1..4096 && z in 1..4096) {
                    hasSeenValidFrame = true
                    lastFrame = frame

                    // Read local follower Pokemon pose from PFF1 header (0x023C7520..0x023C753F)
                    var locFolSpecies = 0
                    var locFolForm = 0
                    var locFolShiny = false
                    var locFolTag = 0
                    var locFolX = 0
                    var locFolZ = 0
                    var locFolFacing = 0
                    val fHdr = itemUse.readOwRam(PFOF_MAILBOX_ADDR, PFOF_HEADER_SIZE)
                    if (fHdr != null && fHdr.size >= PFOF_HEADER_SIZE && getLe32(fHdr, 0x00) == PFOF_MAGIC) {
                        val fActive = (fHdr[0x05].toInt() and 0xFF) != 0
                        if (fActive) {
                            locFolFacing = fHdr[0x06].toInt() and 3
                            locFolShiny = (fHdr[0x07].toInt() and 0xFF) != 0
                            locFolSpecies = getLe16(fHdr, 0x08)
                            locFolTag = getLe16(fHdr, 0x0A)
                            locFolX = getLe16(fHdr, 0x0C)
                            locFolZ = getLe16(fHdr, 0x0E)
                            locFolForm = fHdr[0x10].toInt() and 0xFF
                        }
                    }

                    val sendInvTarget = pendingOutWfcTargetHash
                    val sendInvAction = pendingOutWfcAction
                    val syncRes = try {
                        withContext(Dispatchers.IO) {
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
                                followerSpecies = locFolSpecies,
                                followerForm = locFolForm,
                                followerShiny = locFolShiny,
                                followerSpriteTag = locFolTag,
                                followerX = locFolX,
                                followerZ = locFolZ,
                                followerFacing = locFolFacing,
                                clientKind = "pokeflower",
                                dwcPid = localDwcPid,
                                friendCode = localFriendCode,
                                wfcCapable = wfcCapable,
                                inviteTargetHash = sendInvTarget,
                                inviteAction = sendInvAction,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        HubOverworldSyncResult(ok = false, players = emptyList(), error = t.message)
                    }

                    if (!syncRes.ok) {
                        consecutiveNetErrors++
                        if (consecutiveNetErrors >= MAX_NET_ERRORS) {
                            disconnectedReason = "Connection lost"
                            return
                        }
                        delay(POLL_INTERVAL_MS)
                        continue
                    }

                    if (sendInvAction != 0) {
                        pendingOutWfcTargetHash = 0L
                        pendingOutWfcAction = 0
                    }

                    consecutiveNetErrors = 0
                    lastNetCheckMark = TimeSource.Monotonic.markNow()

                    val remote = syncRes.players
                    lastRemotePlayers = remote
                    val count = minOf(remote.size, PFO_MAX_REMOTE)
                    val slotsBuf = ByteArray(PFO_MAX_REMOTE * PFO_SLOT_SIZE)
                    val folSlotsBuf = ByteArray(PFO_MAX_REMOTE * PFOF_SLOT_SIZE)
                    for (i in 0 until count) {
                        val p = remote[i]
                        packRemotePlayerSlot(slotsBuf, i * PFO_SLOT_SIZE, p)

                        // Populate remote follower slot (direct Hub follower if echoed, else lead party mon from lobby)
                        val fOff = i * PFOF_SLOT_SIZE
                        val leadFallback = peerLeadMon[p.playerId]
                        val fSpecies = if (p.followerSpecies > 0) p.followerSpecies else (leadFallback?.species ?: 0)
                        val fTag = p.followerSpriteTag.coerceIn(0, 4095)
                        if (fTag > 0 || fSpecies > 0) {
                            val fShiny = if (p.followerSpecies > 0 || p.followerSpriteTag > 0) p.followerShiny else (leadFallback?.shiny == true)
                            folSlotsBuf[fOff + 0x00] = 1 // active
                            folSlotsBuf[fOff + 0x01] = (if (p.followerX > 0 && p.followerZ > 0) p.followerFacing else p.facing).and(3).toByte()
                            folSlotsBuf[fOff + 0x02] = if (fShiny) 1 else 0
                            folSlotsBuf[fOff + 0x03] = (p.followerForm and 0xFF).toByte()
                            putLe16(folSlotsBuf, fOff + 0x04, fSpecies.coerceIn(0, 65535))
                            putLe16(folSlotsBuf, fOff + 0x06, fTag)
                            putLe16(folSlotsBuf, fOff + 0x08, p.followerX.coerceIn(0, 4096))
                            putLe16(folSlotsBuf, fOff + 0x0A, p.followerZ.coerceIn(0, 4096))
                        }
                    }

                    val pendingInv = syncRes.pendingInvite
                    if (pendingInv != null && pendingInv.invSeq != lastHandledServerInvSeq) {
                        lastInFromDwcPid = pendingInv.fromDwcPid
                    }

                    val pfw1Buf = packPfw1Mailbox(
                        localDwcPid = localDwcPid,
                        wfcCapable = wfcCapable,
                        remote = remote,
                        inFromDwcPid = lastInFromDwcPid,
                    )

                    val w1 = itemUse.writeOwRam(PFO_MAILBOX_ADDR + 0x06L, byteArrayOf(count.toByte()))
                    val w2 = itemUse.writeOwRam(PFO_MAILBOX_ADDR + PFO_HEADER_SIZE.toLong(), slotsBuf)
                    itemUse.writeOwRam(PFOF_MAILBOX_ADDR + PFOF_HEADER_SIZE.toLong(), folSlotsBuf)
                    itemUse.writeOwRam(PFOW_MAILBOX_ADDR, pfw1Buf)
                    if (!w1 || !w2) {
                        consecutiveSyncErrors++
                    } else {
                        consecutiveSyncErrors = 0
                    }

                    // Relay inbound WFC Wi-Fi Club invite from a DS/cross-play peer into PFI1 (Script 2077 case 8/9)
                    if (pendingInv != null && pendingInv.invSeq != lastHandledServerInvSeq) {
                        lastHandledServerInvSeq = pendingInv.invSeq
                        val noticeId = if (pendingInv.invType == 4) PFOI_NOTICE_WFC_CLUB_ACCEPTED else PFOI_NOTICE_WFC_CLUB_INVITE
                        writeInboundPrompt(
                            itemUse = itemUse,
                            inType = PFOI_IN_NOTICE,
                            inNoticeId = noticeId,
                            inSubFormat = 0,
                            inSeq = allocInSeq(),
                            challengeId = 0,
                            fromHash = pendingInv.fromHash,
                            trainerName = pendingInv.fromName,
                        )
                        val fcStr = if (pendingInv.fromDwcPid > 0L) " (FC: ${formatGen4FriendCode(pendingInv.fromDwcPid)})" else ""
                        onWfcNotice("${pendingInv.fromName}$fcStr invited you to the Basement Wi-Fi Club!")
                    }

                    onStatus(count)
                } else if (lastNetCheckMark.elapsedNow().inWholeMilliseconds >= KEEPALIVE_INTERVAL_MS) {
                    // Silent lightweight Hub reachability check while idle in menus/battle/cutscene
                    val alive = try {
                        withContext(Dispatchers.IO) { hub.health() }
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        false
                    }
                    lastNetCheckMark = TimeSource.Monotonic.markNow()
                    if (alive) {
                        consecutiveNetErrors = 0
                    } else {
                        consecutiveNetErrors++
                        if (consecutiveNetErrors >= MAX_NET_ERRORS) {
                            disconnectedReason = "Connection lost"
                            return
                        }
                    }
                }

                if (consecutiveSyncErrors >= MAX_SYNC_ERRORS) {
                    disconnectedReason = "Overworld sync error"
                    return
                }

                // ---- PFI1 Overworld Interaction Bridge (Battles & Trades via Vanilla DS Text Boxes) ----
                if (hasSeenValidFrame && isBattleBridgeIdle()) {
                    val imb = itemUse.readOwRam(PFOI_MAILBOX_ADDR, PFOI_MAILBOX_SIZE)
                    if (imb != null && imb.size >= PFOI_MAILBOX_SIZE) {
                        val imbMagicOk = getLe32(imb, 0x00) == PFOI_MAGIC
                        if (!imbMagicOk) {
                            val resetImb = ByteArray(PFOI_MAILBOX_SIZE)
                            putLe32(resetImb, 0x00, PFOI_MAGIC)
                            resetImb[0x04] = PFOI_VERSION.toByte()
                            itemUse.writeOwRam(PFOI_MAILBOX_ADDR, resetImb)
                        } else {
                            val outAction = imb[0x05].toInt() and 0xFF
                            val outSlot = imb[0x06].toInt() and 0xFF
                            val outSeq = imb[0x07].toInt() and 0xFF
                            val outTargetHash = getLe32(imb, 0x08)
                            val respStatus = imb[0x38].toInt() and 0xFF
                            val respSeq = imb[0x39].toInt() and 0xFF
                            val romBusy = (imb[0x3A].toInt() and 0xFF) != 0

                            // 1. Outbound interaction initiated by pressing A on a remote ghost in-game
                            if (outAction != PFOI_OUT_NONE && outSeq != lastOutSeq) {
                                lastOutSeq = outSeq
                                itemUse.writeOwRam(PFOI_MAILBOX_ADDR + 0x05L, byteArrayOf(0))
                                val target = lastRemotePlayers.firstOrNull {
                                    stablePlayerHash(it.playerId) == outTargetHash
                                } ?: lastRemotePlayers.getOrNull(outSlot)

                                if (target == null) {
                                    writeInboundPrompt(
                                        itemUse = itemUse,
                                        inType = PFOI_IN_NOTICE,
                                        inNoticeId = PFOI_NOTICE_CONNECT_FAILED,
                                        inSubFormat = 0,
                                        inSeq = allocInSeq(),
                                        challengeId = 0,
                                        fromHash = 0L,
                                        trainerName = "Player",
                                    )
                                } else if (outAction == PFOI_OUT_BATTLE_SINGLE || outAction == PFOI_OUT_BATTLE_DOUBLE) {
                                    val fmt = if (outAction == PFOI_OUT_BATTLE_DOUBLE) "DOUBLES" else "SINGLES"
                                    val ok = try {
                                        withContext(Dispatchers.IO) {
                                            hub.battleChallenge(playerId, target.playerId, fmt, "LV50")
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        false
                                    }
                                    if (ok) watchedOutboundTargets += target.playerId
                                    writeInboundPrompt(
                                        itemUse = itemUse,
                                        inType = PFOI_IN_NOTICE,
                                        inNoticeId = if (ok) PFOI_NOTICE_BATTLE_SENT else PFOI_NOTICE_CONNECT_FAILED,
                                        inSubFormat = 0,
                                        inSeq = allocInSeq(),
                                        challengeId = 0,
                                        fromHash = stablePlayerHash(target.playerId),
                                        trainerName = target.trainerName,
                                    )
                                } else if (outAction == PFOI_OUT_TRADE) {
                                    val code = try {
                                        withContext(Dispatchers.IO) { hub.tradeCreate(playerId, trainerName) }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        null
                                    }
                                    val ok = if (code != null) {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                hub.battleChallenge(playerId, target.playerId, "TRADE", code)
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            false
                                        }
                                    } else {
                                        false
                                    }
                                    if (ok && code != null) {
                                        activeOverworldTradeCode = code
                                        activeOverworldTradePartner = target.trainerName
                                        watchedOutboundTargets += target.playerId
                                    }
                                    writeInboundPrompt(
                                        itemUse = itemUse,
                                        inType = PFOI_IN_NOTICE,
                                        inNoticeId = if (ok) PFOI_NOTICE_TRADE_SENT else PFOI_NOTICE_CONNECT_FAILED,
                                        inSubFormat = 0,
                                        inSeq = allocInSeq(),
                                        challengeId = 0,
                                        fromHash = stablePlayerHash(target.playerId),
                                        trainerName = target.trainerName,
                                    )
                                } else if (outAction == PFOI_OUT_WFC_INVITE) {
                                    // Cross-play WFC Wi-Fi Club invite to a DS/2DS/3DS peer: queue invite on next sync tick.
                                    pendingOutWfcTargetHash = stablePlayerHash(target.playerId)
                                    pendingOutWfcAction = 3
                                    val fc = if (target.dwcPid > 0L) {
                                        formatGen4FriendCode(target.dwcPid)
                                    } else {
                                        target.friendCode
                                    }
                                    val fcPart = if (fc.isNotBlank()) " (FC: $fc)" else ""
                                    onWfcNotice("Invited ${target.trainerName} [DS]$fcPart to Basement Wi-Fi Club!")
                                }
                            }

                            // 2. Inbound Yes/No response from vanilla DS script (2075 / 2076)
                            val curPrompt = pendingPrompt
                            if (curPrompt != null &&
                                respStatus != PFOI_RESP_NONE &&
                                respSeq == curPrompt.inSeq &&
                                respSeq != lastRespSeq
                            ) {
                                lastRespSeq = respSeq
                                pendingPrompt = null
                                itemUse.writeOwRam(PFOI_MAILBOX_ADDR + 0x38L, byteArrayOf(0))
                                val accepted = (respStatus == PFOI_RESP_ACCEPTED)
                                handledChallengeIds += curPrompt.challenge.id
                                try {
                                    withContext(Dispatchers.IO) {
                                        hub.battleRespond(curPrompt.challenge.id, playerId, accepted)
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                }

                                if (accepted) {
                                    if (curPrompt.isTrade) {
                                        val joined = try {
                                            withContext(Dispatchers.IO) {
                                                hub.tradeJoin(curPrompt.tradeRoomCode, playerId, trainerName)
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            null
                                        }
                                        if (joined != null) {
                                            activeOverworldTradeCode = curPrompt.tradeRoomCode
                                            activeOverworldTradePartner = curPrompt.challenge.fromName
                                        } else {
                                            writeInboundPrompt(
                                                itemUse = itemUse,
                                                inType = PFOI_IN_NOTICE,
                                                inNoticeId = PFOI_NOTICE_CONNECT_FAILED,
                                                inSubFormat = 0,
                                                inSeq = allocInSeq(),
                                                challengeId = 0,
                                                fromHash = stablePlayerHash(curPrompt.challenge.fromId),
                                                trainerName = curPrompt.challenge.fromName,
                                            )
                                        }
                                    } else {
                                        autoLaunchedChallengeIds += curPrompt.challenge.id
                                        val oppGender = lastRemotePlayers.firstOrNull {
                                            it.playerId == curPrompt.challenge.fromId
                                        }?.gender ?: 0
                                        OnlineBattleBridge.startMatch(
                                            challenge = curPrompt.challenge,
                                            playerId = playerId,
                                            trainerName = trainerName,
                                            oppGender = oppGender,
                                            itemUse = itemUse,
                                        )
                                    }
                                }
                            }

                            // 3. Periodic Lobby & Trade Room poll for incoming invites / accepted outbound invites
                            if (!romBusy &&
                                pendingPrompt == null &&
                                lastLobbyPollMark.elapsedNow().inWholeMilliseconds >= LOBBY_POLL_INTERVAL_MS
                            ) {
                                lastLobbyPollMark = TimeSource.Monotonic.markNow()
                                val lobby = try {
                                    withContext(Dispatchers.IO) { hub.fetchLobby(playerId) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    null
                                }
                                if (lobby != null) {
                                    // Refresh peer lead Pokemon cache for remote follower rendering
                                    for (pl in lobby.players) {
                                        val lead = pl.party.firstOrNull()
                                        if (lead != null && lead.species > 0) {
                                            peerLeadMon[pl.playerId] = lead
                                        }
                                    }
                                    // 3a. Incoming PENDING battle/trade invite addressed to us
                                    val incoming = lobby.challenges.firstOrNull { ch ->
                                        ch.toId == playerId &&
                                            ch.status.equals("PENDING", ignoreCase = true) &&
                                            ch.id !in handledChallengeIds
                                    }
                                    if (incoming != null) {
                                        val isTrade = incoming.format.equals("TRADE", ignoreCase = true) &&
                                            incoming.levelRule.length == 4
                                        val seq = allocInSeq()
                                        val subFmt = if (incoming.format.equals("DOUBLES", ignoreCase = true)) 1 else 0
                                        val wrote = writeInboundPrompt(
                                            itemUse = itemUse,
                                            inType = if (isTrade) PFOI_IN_TRADE_INVITE else PFOI_IN_BATTLE_INVITE,
                                            inNoticeId = 0,
                                            inSubFormat = subFmt,
                                            inSeq = seq,
                                            challengeId = incoming.id,
                                            fromHash = stablePlayerHash(incoming.fromId),
                                            trainerName = incoming.fromName,
                                        )
                                        if (wrote) {
                                            pendingPrompt = PendingPrompt(
                                                inSeq = seq,
                                                challenge = incoming,
                                                isTrade = isTrade,
                                                tradeRoomCode = if (isTrade) incoming.levelRule else "",
                                            )
                                        }
                                    } else {
                                        // 3b. Outbound challenge accepted by remote player
                                        val acceptedOut = lobby.challenges.firstOrNull { ch ->
                                            ch.fromId == playerId &&
                                                ch.status.equals("ACCEPTED", ignoreCase = true) &&
                                                ch.id !in autoLaunchedChallengeIds
                                        }
                                        if (acceptedOut != null) {
                                            autoLaunchedChallengeIds += acceptedOut.id
                                            handledChallengeIds += acceptedOut.id
                                            val isTrade = acceptedOut.format.equals("TRADE", ignoreCase = true) &&
                                                acceptedOut.levelRule.length == 4
                                            if (isTrade) {
                                                activeOverworldTradeCode = acceptedOut.levelRule
                                                activeOverworldTradePartner = acceptedOut.toName
                                                writeInboundPrompt(
                                                    itemUse = itemUse,
                                                    inType = PFOI_IN_NOTICE,
                                                    inNoticeId = PFOI_NOTICE_TRADE_READY,
                                                    inSubFormat = 0,
                                                    inSeq = allocInSeq(),
                                                    challengeId = acceptedOut.id,
                                                    fromHash = stablePlayerHash(acceptedOut.toId),
                                                    trainerName = acceptedOut.toName,
                                                )
                                            } else {
                                                writeInboundPrompt(
                                                    itemUse = itemUse,
                                                    inType = PFOI_IN_NOTICE,
                                                    inNoticeId = PFOI_NOTICE_BATTLE_ACCEPTED,
                                                    inSubFormat = 0,
                                                    inSeq = allocInSeq(),
                                                    challengeId = acceptedOut.id,
                                                    fromHash = stablePlayerHash(acceptedOut.toId),
                                                    trainerName = acceptedOut.toName,
                                                )
                                                val oppGender = lastRemotePlayers.firstOrNull {
                                                    it.playerId == acceptedOut.toId
                                                }?.gender ?: lobby.players.firstOrNull {
                                                    it.playerId == acceptedOut.toId
                                                }?.gender ?: 0
                                                OnlineBattleBridge.startMatch(
                                                    challenge = acceptedOut,
                                                    playerId = playerId,
                                                    trainerName = trainerName,
                                                    oppGender = oppGender,
                                                    itemUse = itemUse,
                                                )
                                            }
                                        } else {
                                            // 3c. Outbound challenge declined by remote player
                                            val declinedOut = lobby.challenges.firstOrNull { ch ->
                                                ch.fromId == playerId &&
                                                    ch.status.equals("DECLINED", ignoreCase = true) &&
                                                    ch.id !in handledChallengeIds &&
                                                    ch.toId in watchedOutboundTargets
                                            }
                                            if (declinedOut != null) {
                                                handledChallengeIds += declinedOut.id
                                                val isTrade = declinedOut.format.equals("TRADE", ignoreCase = true)
                                                if (isTrade && activeOverworldTradeCode == declinedOut.levelRule) {
                                                    clearOverworldTradeRoom()
                                                }
                                                writeInboundPrompt(
                                                    itemUse = itemUse,
                                                    inType = PFOI_IN_NOTICE,
                                                    inNoticeId = if (isTrade) PFOI_NOTICE_TRADE_DECLINED else PFOI_NOTICE_BATTLE_DECLINED,
                                                    inSubFormat = 0,
                                                    inSeq = allocInSeq(),
                                                    challengeId = declinedOut.id,
                                                    fromHash = stablePlayerHash(declinedOut.toId),
                                                    trainerName = declinedOut.toName,
                                                )
                                            }
                                        }
                                    }
                                }

                                // 3d. Watch active overworld trade room for completion -> trigger native PFT1 trade animation
                                val tradeCode = activeOverworldTradeCode
                                if (tradeCode != null && tradeCode !in completedTradeCodes) {
                                    val room = try {
                                        withContext(Dispatchers.IO) { hub.tradeState(tradeCode, playerId) }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Throwable) {
                                        null
                                    }
                                    if (room != null) {
                                        if (room.status.equals("CANCELLED", ignoreCase = true)) {
                                            val partner = activeOverworldTradePartner.ifBlank { "Trainer" }
                                            clearOverworldTradeRoom()
                                            writeInboundPrompt(
                                                itemUse = itemUse,
                                                inType = PFOI_IN_NOTICE,
                                                inNoticeId = PFOI_NOTICE_TRADE_DECLINED,
                                                inSubFormat = 0,
                                                inSeq = allocInSeq(),
                                                challengeId = 0,
                                                fromHash = 0L,
                                                trainerName = partner,
                                            )
                                        } else if (room.status.equals("COMPLETED", ignoreCase = true) &&
                                            !room.receivedPk4B64.isNullOrBlank()
                                        ) {
                                            completedTradeCodes += tradeCode
                                            val partner = activeOverworldTradePartner.ifBlank {
                                                if (room.hostId == playerId) room.guestName.orEmpty() else room.hostName
                                            }.ifBlank { "Trainer" }
                                            val raw = hub.decodePk4(room.receivedPk4B64)
                                            val srcGame = room.receivedSourceGame ?: HubGameId.HGRELOADED
                                            val converted = raw?.let { CrossGameMon.convertForTarget(it, srcGame, gameId).first }
                                            clearOverworldTradeRoom()
                                            if (converted != null) {
                                                OnlineTradeBridge.tryRunInGameTrade(
                                                    itemUse = itemUse,
                                                    sentPk4 = null,
                                                    recvPk4 = converted,
                                                    partnerName = partner,
                                                    isWifiGts = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                delay(POLL_INTERVAL_MS)
            }
        } finally {
            if (ownsMailbox) {
                withContext(NonCancellable) {
                    runCatching { clearMailbox(itemUse) }
                }
            }
            onStatus(0)
            disconnectedReason?.let(onDisconnected)
        }
    }
}
