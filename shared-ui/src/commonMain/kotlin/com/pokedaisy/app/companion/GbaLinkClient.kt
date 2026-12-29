package com.pokedaisy.app.companion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pokedaisy.app.Prefs
import com.pokedaisy.app.companion.data.EmulatorCore
import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.SnapshotView
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

data class GbaLinkRoomSummary(
    val code: String,
    val game: String,
    val host: String,
    val romSha1: String,
    val romTitle: String,
    val players: Int,
    val maxPlayers: Int = 4,
    val peerNames: List<String> = emptyList(),
)

data class GbaLinkPeerInfo(
    val slot: Int,
    val name: String,
    val rom: String = "",
)

/**
 * Live 2-4 player Gen 3 GBA Link Cable (MPK1) session client for Pokémon Quetzal ("M Player")
 * and all standard Gen 3 games/hacks. Connects over Port-80 WebSockets to PokeFlower's Oracle
 * Cloud relay (zero port-forwarding) and pumps 24-byte MPK1 packets directly into mGBA's
 * native [pk_sio_poke] GBASIODriver via [EmulatorCore].
 */
object GbaLinkClient {
    private const val MSG_ROOM_STATE = 0x01
    private const val MSG_MPK1_DATA = 0x02
    private const val MSG_PING_PONG = 0x03

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = HttpClient {
        install(HttpTimeout) {
            connectTimeoutMillis = 6_000
            requestTimeoutMillis = 8_000
            socketTimeoutMillis = 8_000
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var connected by mutableStateOf(false)
        private set
    var connecting by mutableStateOf(false)
        private set
    var roomCode by mutableStateOf("")
        private set
    var assignedSlot by mutableIntStateOf(-1)
        private set
    var peerMask by mutableIntStateOf(0)
        private set
    var peers by mutableStateOf<List<GbaLinkPeerInfo>>(emptyList())
        private set
    var romMismatch by mutableStateOf(false)
        private set
    var pingMs by mutableIntStateOf(-1)
        private set
    var sioState by mutableIntStateOf(0) // 0=OFF, 1=PREINIT, 2=HANDSHAKE, 3=CONNECTED
        private set
    var statusMessage by mutableStateOf("")
        private set
    var openRooms by mutableStateOf<List<GbaLinkRoomSummary>>(emptyList())
        private set
    var loadingRooms by mutableStateOf(false)
        private set

    private var socket: GbaLinkSocket? = null
    private var pumpJob: Job? = null
    private var pingSentMark: TimeSource.Monotonic.ValueTimeMark? = null
    private var lastAttachedSlot: Int = -1

    val isMaster: Boolean get() = assignedSlot == 0
    val playerCount: Int get() = peers.size.coerceAtLeast(if (connected) 1 else 0)
    val sioStateLabel: String
        get() = when (sioState) {
            3 -> "LINKED"
            2 -> "HANDSHAKING"
            1 -> "READY"
            else -> if (connected) "WAITING" else "OFF"
        }

    fun baseHttpUrl(): String {
        val saved = OnlineHubClient.baseUrl.trim().trimEnd('/')
        return if (saved.startsWith("http://") || saved.startsWith("https://")) saved else DEFAULT_ONLINE_HUB_URL
    }

    private fun baseWsUrl(): String {
        val h = baseHttpUrl()
        return when {
            h.startsWith("https://") -> "wss://" + h.removePrefix("https://")
            h.startsWith("http://") -> "ws://" + h.removePrefix("http://")
            else -> "ws://$h"
        }
    }

    private fun gameTagFor(game: GameKind?): String =
        if (game == GameKind.QUETZAL) "quetzal" else "gen3"

    private fun urlEncode(s: String): String = buildString(s.length) {
        for (ch in s) {
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-_.~") append(ch)
            else if (ch == ' ') append("%20")
            else {
                val b = ch.code and 0xFF
                append('%')
                append("0123456789ABCDEF"[b ushr 4])
                append("0123456789ABCDEF"[b and 0xF])
            }
        }
    }

    suspend fun refreshRooms(game: GameKind? = GameKind.QUETZAL): List<GbaLinkRoomSummary> {
        loadingRooms = true
        return try {
            val tag = gameTagFor(game)
            val bodyText: String = withContext(Dispatchers.IO) {
                http.get("${baseHttpUrl()}/api/v1/gba-link/rooms?game=$tag").body()
            }
            val obj = json.parseToJsonElement(bodyText).jsonObject
            val arr = obj["rooms"]?.jsonArray.orEmpty()
            val list = arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val code = o["code"]?.jsonPrimitive?.content ?: return@mapNotNull null
                GbaLinkRoomSummary(
                    code = code,
                    game = o["game"]?.jsonPrimitive?.content ?: tag,
                    host = o["host"]?.jsonPrimitive?.content ?: "Trainer",
                    romSha1 = o["rom_sha1"]?.jsonPrimitive?.content ?: "",
                    romTitle = o["rom_title"]?.jsonPrimitive?.content ?: "Pokemon Quetzal",
                    players = o["players"]?.jsonPrimitive?.intOrNull ?: 1,
                    maxPlayers = o["max_players"]?.jsonPrimitive?.intOrNull ?: 4,
                    peerNames = o["peer_names"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty(),
                )
            }
            openRooms = list
            list
        } catch (t: Throwable) {
            statusMessage = "Room list unavailable (${t.message ?: "offline"})"
            emptyList()
        } finally {
            loadingRooms = false
        }
    }

    suspend fun hostRoom(
        snapshot: SnapshotView,
        romSha1Prefix: String,
        romTitle: String,
        privateRoom: Boolean = false,
    ): Boolean {
        val trainer = snapshot.trainerName?.takeIf { it.isNotBlank() } ?: "Trainer"
        val tag = gameTagFor(snapshot.game)
        connecting = true
        statusMessage = "Creating Link Room..."
        return try {
            val bodyJson = buildJsonObject {
                put("game", tag)
                put("host", trainer)
                put("rom_sha1", romSha1Prefix.take(12).lowercase())
                put("rom_title", romTitle.take(32))
                put("private", privateRoom)
            }.toString()
            val respText: String = withContext(Dispatchers.IO) {
                http.post("${baseHttpUrl()}/api/v1/gba-link/rooms") {
                    contentType(ContentType.Application.Json)
                    setBody(bodyJson)
                }.body()
            }
            val obj = json.parseToJsonElement(respText).jsonObject
            val code = obj["code"]?.jsonPrimitive?.content.orEmpty()
            if (code.length < 4) {
                connecting = false
                statusMessage = "Server did not return a room code."
                return false
            }
            joinRoom(code, snapshot, romSha1Prefix, romTitle, privateRoom)
            true
        } catch (t: Throwable) {
            connecting = false
            statusMessage = "Could not create room: ${t.message ?: "network error"}"
            false
        }
    }

    fun joinRoom(
        codeRaw: String,
        snapshot: SnapshotView,
        romSha1Prefix: String,
        romTitle: String,
        privateRoom: Boolean = false,
    ) {
        val code = codeRaw.trim().uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(8)
        if (code.length < 4) {
            statusMessage = "Enter a 4-character room code."
            return
        }
        if (EmulatorCore.current.platform() != EmulatorCore.PLATFORM_GBA) {
            statusMessage = "Launch a GBA game (like Pokémon Quetzal) first."
            return
        }
        disconnect()

        val trainer = snapshot.trainerName?.takeIf { it.isNotBlank() } ?: "Trainer"
        val tag = gameTagFor(snapshot.game)
        val sha = romSha1Prefix.take(12).lowercase()
        val priv = if (privateRoom) "1" else "0"
        val wsUrl = "${baseWsUrl()}/ws/gba-link/$code?name=${urlEncode(trainer)}&game=$tag&rom=$sha&title=${urlEncode(romTitle.take(32))}&private=$priv"

        roomCode = code
        connecting = true
        statusMessage = "Connecting to room $code..."

        val ws = openGbaLinkSocket(
            wsUrl,
            object : GbaLinkSocket.Listener {
                override fun onOpen() {
                    connecting = false
                    connected = true
                    statusMessage = "Connected to room $code! Open START → M Player in-game."
                    startPumpLoop()
                }

                override fun onMessage(bytes: ByteArray) {
                    handleIncoming(bytes)
                }

                override fun onClosed(code: Int, reason: String) {
                    val wasConnected = connected || connecting
                    cleanupLocal()
                    if (wasConnected) {
                        statusMessage = if (code == 1000) "Disconnected from Link Cable." else "Link lost ($code${if (reason.isNotBlank()) ": $reason" else ""})."
                    }
                }
            },
        )
        socket = ws
    }

    fun disconnect() {
        val s = socket
        socket = null
        cleanupLocal()
        runCatching { s?.close() }
        statusMessage = "Link Cable disconnected."
    }

    private fun cleanupLocal() {
        pumpJob?.cancel()
        pumpJob = null
        if (lastAttachedSlot >= 0) {
            EmulatorCore.current.gbaLinkStop()
            lastAttachedSlot = -1
        }
        connected = false
        connecting = false
        assignedSlot = -1
        peerMask = 0
        peers = emptyList()
        romMismatch = false
        pingMs = -1
        sioState = 0
    }

    private fun handleIncoming(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        when (bytes[0].toInt() and 0xFF) {
            MSG_ROOM_STATE -> {
                if (bytes.size < 4) return
                val slot = bytes[1].toInt() and 0xFF
                val mask = bytes[2].toInt() and 0xFF
                val flags = bytes[3].toInt() and 0xFF
                assignedSlot = slot
                peerMask = mask
                romMismatch = (flags and 1) != 0

                if (slot in 0..3 && slot != lastAttachedSlot) {
                    if (EmulatorCore.current.gbaLinkStart(slot)) {
                        lastAttachedSlot = slot
                    }
                }
                if (bytes.size > 4) {
                    runCatching {
                        val metaStr = bytes.decodeToString(4, bytes.size)
                        val obj = json.parseToJsonElement(metaStr).jsonObject
                        val parsedPeers = obj["peers"]?.jsonArray?.mapNotNull { el ->
                            val po = el as? JsonObject ?: return@mapNotNull null
                            val ps = po["slot"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                            val pn = po["name"]?.jsonPrimitive?.content ?: "P${ps + 1}"
                            val pr = po["rom"]?.jsonPrimitive?.content ?: ""
                            GbaLinkPeerInfo(ps, pn, pr)
                        }.orEmpty()
                        peers = parsedPeers
                    }
                }
            }

            MSG_MPK1_DATA -> {
                if (bytes.size == 26) {
                    val fromSlot = bytes[1].toInt() and 0xFF
                    val mpk1 = bytes.copyOfRange(2, 26)
                    EmulatorCore.current.gbaLinkPushRx(fromSlot, mpk1)
                }
            }

            MSG_PING_PONG -> {
                val mark = pingSentMark
                if (mark != null) {
                    pingMs = mark.elapsedNow().inWholeMilliseconds.toInt().coerceAtLeast(1)
                    pingSentMark = null
                }
            }
        }
    }

    private fun startPumpLoop() {
        pumpJob?.cancel()
        pumpJob = scope.launch {
            val txPkt = ByteArray(24)
            val wire = ByteArray(26)
            wire[0] = MSG_MPK1_DATA.toByte()
            var ticks = 0
            while (isActive && connected) {
                val core = EmulatorCore.current
                val ws = socket ?: break
                var sentAny = false
                while (true) {
                    val n = core.gbaLinkPopTx(txPkt)
                    if (n != 24) break
                    wire[1] = (assignedSlot.coerceIn(0, 3)).toByte()
                    txPkt.copyInto(wire, 2, 0, 24)
                    ws.send(wire)
                    sentAny = true
                }
                if (++ticks % 20 == 0) {
                    val st = core.gbaLinkStatus()
                    sioState = st and 3
                }
                if (ticks % 400 == 0) {
                    pingSentMark = TimeSource.Monotonic.markNow()
                    ws.send(byteArrayOf(MSG_PING_PONG.toByte(), 0, 0, 0, 0))
                }
                delay(if (sentAny) 2L else 5L)
            }
        }
    }
}
