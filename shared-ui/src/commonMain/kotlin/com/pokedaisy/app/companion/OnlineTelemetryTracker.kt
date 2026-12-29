package com.pokedaisy.app.companion

import com.pokedaisy.app.Prefs
import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.hasData
import com.pokedaisy.app.companion.data.isDsGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.time.Clock

data class PendingE4ClearSubmission(
    val movesUsed: Int,
    val team: List<HubMonSummary>,
    val playMinutes: Int = 0,
    val clearedAt: Long = 0L,
)

/**
 * Flicker-proof, offline-persistent telemetry state machine for Online Hub heartbeats,
 * exact Gym-win team/level recording, and Elite 4 Hall of Fame tracking.
 *
 * Lives outside Composable `remember(game, playerId)` so 1-frame black fades, map loads,
 * saves, or companion panel open/close transitions NEVER wipe `lastBadges`, `activeBattleTeam`,
 * `inE4Run`, or cancel in-flight gym-clear HTTP submissions.
 */
class OnlineTelemetryEngine(
    private val loadPersistedJson: () -> String? = { null },
    private val savePersistedJson: (String?) -> Unit = {},
) {
    internal class PlayerState {
        var lastBadges: Int = -1
        var hasSyncedOnce: Boolean = false
        var inBattle: Boolean = false
        var activeBattleTeam: List<HubMonSummary> = emptyList()
        var lastBattleEndedAtMs: Long = 0L
        var lastHeartbeatAtMs: Long = 0L

        var inE4Run: Boolean = false
        var e4MovesUsed: Int = 0
        var e4LastSeenAtMs: Long = 0L
        var lastPartyPp: List<List<Int>> = emptyList()
        var e4ReportedInHof: Boolean = false

        val pendingGymClears: MutableMap<Int, HubGymClearSubmission> = LinkedHashMap()
        val pendingE4Clears: MutableList<PendingE4ClearSubmission> = mutableListOf()
    }

    data class ObserveResult(
        val playerId: String,
        val urgentFlush: Boolean,
        val periodicDue: Boolean,
    )

    private val sessions = HashMap<String, PlayerState>()
    private var hydrated = false

    fun hydrateIfNeeded() {
        if (hydrated) return
        hydrated = true
        val raw = runCatching { loadPersistedJson() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        runCatching {
            val root = Json.parseToJsonElement(raw).jsonObject
            for ((pid, el) in root) {
                val obj = el as? JsonObject ?: continue
                val st = sessions.getOrPut(pid) { PlayerState() }
                (obj["gym_clears"] as? JsonArray)?.forEach { item ->
                    val o = item as? JsonObject ?: return@forEach
                    val idx = o["badge_index"]?.jsonPrimitive?.intOrNull ?: return@forEach
                    val team = parseMons(o["team"] as? JsonArray)
                    if (idx in 0..15 && team.isNotEmpty()) {
                        st.pendingGymClears[idx] = HubGymClearSubmission(
                            badgeIndex = idx,
                            team = team,
                            playMinutes = o["play_minutes"]?.jsonPrimitive?.intOrNull ?: 0,
                            clearedAt = o["cleared_at"]?.jsonPrimitive?.longOrNull ?: 0L,
                        )
                    }
                }
                (obj["e4_clears"] as? JsonArray)?.forEach { item ->
                    val o = item as? JsonObject ?: return@forEach
                    val moves = o["moves_used"]?.jsonPrimitive?.intOrNull ?: 1
                    val team = parseMons(o["team"] as? JsonArray)
                    if (team.isNotEmpty()) {
                        st.pendingE4Clears.add(
                            PendingE4ClearSubmission(
                                movesUsed = moves.coerceAtLeast(1),
                                team = team,
                                playMinutes = o["play_minutes"]?.jsonPrimitive?.intOrNull ?: 0,
                                clearedAt = o["cleared_at"]?.jsonPrimitive?.longOrNull ?: 0L,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun persistPending() {
        val out = buildJsonObject {
            for ((pid, st) in sessions) {
                if (st.pendingGymClears.isEmpty() && st.pendingE4Clears.isEmpty()) continue
                put(
                    pid,
                    buildJsonObject {
                        if (st.pendingGymClears.isNotEmpty()) {
                            put(
                                "gym_clears",
                                buildJsonArray {
                                    st.pendingGymClears.values.forEach { gc ->
                                        add(
                                            buildJsonObject {
                                                put("badge_index", gc.badgeIndex)
                                                put("play_minutes", gc.playMinutes)
                                                put("cleared_at", gc.clearedAt)
                                                put("team", encodeMons(gc.team))
                                            },
                                        )
                                    }
                                },
                            )
                        }
                        if (st.pendingE4Clears.isNotEmpty()) {
                            put(
                                "e4_clears",
                                buildJsonArray {
                                    st.pendingE4Clears.forEach { e4 ->
                                        add(
                                            buildJsonObject {
                                                put("moves_used", e4.movesUsed)
                                                put("play_minutes", e4.playMinutes)
                                                put("cleared_at", e4.clearedAt)
                                                put("team", encodeMons(e4.team))
                                            },
                                        )
                                    }
                                },
                            )
                        }
                    },
                )
            }
        }
        val text = if (out.isEmpty()) null else out.toString()
        runCatching { savePersistedJson(text) }
    }

    private fun parseMons(arr: JsonArray?): List<HubMonSummary> =
        arr?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val sp = o["species"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            HubMonSummary(
                species = sp,
                name = o["name"]?.jsonPrimitive?.content ?: "#$sp",
                level = o["level"]?.jsonPrimitive?.intOrNull ?: 1,
                shiny = o["shiny"]?.jsonPrimitive?.booleanOrNull ?: false,
                moves = (o["moves"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.content }.orEmpty(),
            )
        }.orEmpty()

    private fun encodeMons(mons: List<HubMonSummary>): JsonArray = buildJsonArray {
        mons.take(6).forEach { m ->
            add(
                buildJsonObject {
                    put("species", m.species)
                    put("name", m.name)
                    put("level", m.level)
                    put("shiny", m.shiny)
                    put("moves", buildJsonArray { m.moves.forEach { add(JsonPrimitive(it)) } })
                },
            )
        }
    }

    /**
     * Feed every new [SnapshotView] frame.
     * Transient invalid/fade snapshots return `null` WITHOUT resetting any session state.
     */
    fun observe(snapshot: SnapshotView, nowMs: Long): ObserveResult? {
        hydrateIfNeeded()
        if (!isEligible(snapshot)) return null

        val playerId = OnlineHubClient.playerIdFor(snapshot)
        val st = sessions.getOrPut(playerId) { PlayerState() }
        val liveTeam = OnlineHubClient.partySummaries(snapshot.party)
        var urgent = false

        // 1. Track live battle team continuously during battle (captures exact mid-battle level ups!)
        // and freeze the winning snapshot as battle ends so post-battle swaps never corrupt gym records.
        if (snapshot.inBattle) {
            if (liveTeam.isNotEmpty()) {
                st.activeBattleTeam = liveTeam
            }
            st.inBattle = true
        } else if (st.inBattle) {
            st.inBattle = false
            st.lastBattleEndedAtMs = nowMs
            // Capture final post-KO EXP level-ups right as battle closes if same party composition
            if (liveTeam.isNotEmpty() &&
                (st.activeBattleTeam.isEmpty() ||
                    liveTeam.map { it.species } == st.activeBattleTeam.map { it.species })
            ) {
                st.activeBattleTeam = liveTeam
            }
        }

        val locLower = snapshot.location.mapSecName.lowercase()

        // 2. Elite 4 & Hall of Fame tracking (survives room-to-room black screen fades!)
        val isHof = locLower.contains("hall of fame")
        val isLeague = locLower.contains("indigo plateau") ||
            locLower.contains("pokemon league") ||
            locLower.contains("pokémon league") ||
            locLower.contains("ever grande") ||
            locLower.contains("champion") ||
            locLower.contains("will") ||
            locLower.contains("koga") ||
            locLower.contains("bruno") ||
            locLower.contains("karen") ||
            locLower.contains("lance") ||
            locLower.contains("shauntal") ||
            locLower.contains("grimsley") ||
            locLower.contains("caitlin") ||
            locLower.contains("marshal") ||
            locLower.contains("iris") ||
            locLower.contains("alder") ||
            locLower.contains("sidney") ||
            locLower.contains("phoebe") ||
            locLower.contains("glacia") ||
            locLower.contains("drake") ||
            locLower.contains("wallace")

        if (isLeague) {
            st.e4LastSeenAtMs = nowMs
            if (snapshot.inBattle && !st.inE4Run) {
                st.inE4Run = true
                st.e4MovesUsed = 0
                st.e4ReportedInHof = false
            }
        }
        val partyPp = snapshot.party.map { m -> m.moves.map { it.pp } }
        if (st.inE4Run && snapshot.inBattle && st.lastPartyPp.size == partyPp.size) {
            var deltaMoves = 0
            for (i in partyPp.indices) {
                val curM = partyPp[i]
                val prevM = st.lastPartyPp[i]
                val n = minOf(curM.size, prevM.size)
                for (j in 0 until n) {
                    if (prevM[j] > curM[j]) deltaMoves++
                }
            }
            if (deltaMoves in 1..4) st.e4MovesUsed += deltaMoves
        }
        st.lastPartyPp = partyPp

        if (isHof && !st.e4ReportedInHof) {
            st.e4ReportedInHof = true
            val moves = st.e4MovesUsed.coerceAtLeast(1)
            val team = if (liveTeam.isNotEmpty()) liveTeam else st.activeBattleTeam
            st.inE4Run = false
            st.e4MovesUsed = 0
            if (team.isNotEmpty()) {
                st.pendingE4Clears.add(
                    PendingE4ClearSubmission(
                        movesUsed = moves,
                        team = team,
                        playMinutes = snapshot.playMinutes,
                        clearedAt = nowMs / 1000L,
                    ),
                )
                persistPending()
                urgent = true
            }
        } else if (!isHof && !isLeague && locLower.isNotBlank() && (nowMs - st.e4LastSeenAtMs > E4_FADE_GRACE_MS)) {
            st.e4ReportedInHof = false
            if (st.inE4Run) {
                st.inE4Run = false
                st.e4MovesUsed = 0
            }
        }

        // 3. Detect a single newly earned badge bit (0 -> 1) during live play (never on initial save load)
        val currentBadges = OnlineHubClient.badgesMaskFor(snapshot)
        val prev = st.lastBadges
        if (prev > 0 && currentBadges == 0) {
            // Ignore transient zero-read glitch during transitions/saves
        } else if (prev < 0) {
            st.lastBadges = currentBadges
        } else if (currentBadges != prev) {
            st.lastBadges = currentBadges
            val newlyEarned = (0 until 16).filter { bit ->
                ((prev shr bit) and 1) == 0 && ((currentBadges shr bit) and 1) == 1
            }
            val recentBattle = st.inBattle || (st.lastBattleEndedAtMs > 0L && (nowMs - st.lastBattleEndedAtMs) <= RECENT_BATTLE_WINDOW_MS)
            val livePlayEligible = recentBattle || locLower.contains("gym") || st.hasSyncedOnce
            if (newlyEarned.size == 1 && livePlayEligible) {
                val badgeIdx = newlyEarned.first()
                // Prefer the exact battle-end team if we just finished a battle (immune to post-battle swaps/candies)
                val team = if (recentBattle && st.activeBattleTeam.isNotEmpty()) {
                    st.activeBattleTeam
                } else {
                    liveTeam.ifEmpty { st.activeBattleTeam }
                }
                if (team.isNotEmpty()) {
                    st.pendingGymClears[badgeIdx] = HubGymClearSubmission(
                        badgeIndex = badgeIdx,
                        team = team,
                        playMinutes = snapshot.playMinutes,
                        clearedAt = nowMs / 1000L,
                    )
                    persistPending()
                    urgent = true
                }
            }
        }

        val periodicDue = st.lastHeartbeatAtMs == 0L || (nowMs - st.lastHeartbeatAtMs) >= HEARTBEAT_INTERVAL_MS
        return ObserveResult(playerId = playerId, urgentFlush = urgent, periodicDue = periodicDue)
    }

    fun pendingGymClearsFor(playerId: String): List<HubGymClearSubmission> =
        sessions[playerId]?.pendingGymClears?.values?.toList().orEmpty()

    fun pendingE4ClearFor(playerId: String): PendingE4ClearSubmission? =
        sessions[playerId]?.pendingE4Clears?.firstOrNull()

    fun markSyncStarted(playerId: String, nowMs: Long) {
        sessions[playerId]?.lastHeartbeatAtMs = nowMs
    }

    fun markSyncSucceeded(
        playerId: String,
        flushedGymBadges: Collection<Int>,
        flushedE4: PendingE4ClearSubmission?,
    ) {
        val st = sessions[playerId] ?: return
        st.hasSyncedOnce = true
        var changed = false
        for (b in flushedGymBadges) {
            if (st.pendingGymClears.remove(b) != null) changed = true
        }
        if (flushedE4 != null && st.pendingE4Clears.firstOrNull() == flushedE4) {
            st.pendingE4Clears.removeAt(0)
            changed = true
        }
        if (changed) persistPending()
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 25_000L
        const val RECENT_BATTLE_WINDOW_MS = 300_000L // 5 min (covers Whitney crying, Clair Dragon's Den, etc.)
        const val E4_FADE_GRACE_MS = 15_000L

        fun isEligible(snapshot: SnapshotView): Boolean =
            snapshot.hasData &&
                (snapshot.game.isDsGame || snapshot.game == GameKind.QUETZAL) &&
                snapshot.party.isNotEmpty() &&
                !snapshot.trainerName.isNullOrBlank() &&
                snapshot.trainerId != 0
    }
}

/**
 * Process-wide singleton coordinator used by `OnlineHeartbeatEffect` on Android and iOS.
 * Owns its own independent IO scope so screen transitions never cancel gym-clear POSTs.
 */
object OnlineTelemetryTracker {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var boundPrefs: Prefs? = null
    private var inFlight = false

    val engine: OnlineTelemetryEngine = OnlineTelemetryEngine(
        loadPersistedJson = { boundPrefs?.pokeflowerPendingClearsJson },
        savePersistedJson = { boundPrefs?.pokeflowerPendingClearsJson = it },
    )

    fun bindPrefs(prefs: Prefs) {
        if (boundPrefs !== prefs) {
            boundPrefs = prefs
            engine.hydrateIfNeeded()
        }
    }

    fun onSnapshot(snapshot: SnapshotView) {
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val res = engine.observe(snapshot, nowMs) ?: return
        if (res.urgentFlush || (res.periodicDue && !inFlight)) {
            flush(res.playerId, snapshot, nowMs)
        }
    }

    private fun flush(playerId: String, snapshot: SnapshotView, nowMs: Long) {
        inFlight = true
        engine.markSyncStarted(playerId, nowMs)
        val gymClears = engine.pendingGymClearsFor(playerId)
        val e4Clear = engine.pendingE4ClearFor(playerId)
        scope.launch {
            try {
                val ok = runCatching {
                    OnlineHubClient.heartbeat(
                        snapshot = snapshot,
                        gymClearSubmissions = gymClears,
                        newElite4Clear = e4Clear?.let { it.movesUsed to it.team },
                    )
                    true
                }.getOrDefault(false)
                if (ok) {
                    engine.markSyncSucceeded(
                        playerId = playerId,
                        flushedGymBadges = gymClears.map { it.badgeIndex },
                        flushedE4 = e4Clear,
                    )
                }
            } finally {
                inFlight = false
            }
        }
    }
}
