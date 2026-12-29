package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing
import com.pokedaisy.app.companion.GbaLinkClient
import com.pokedaisy.app.companion.HubBankMon
import com.pokedaisy.app.companion.HubBattleChallenge
import com.pokedaisy.app.companion.HubGtsListing
import com.pokedaisy.app.companion.HubHealth
import com.pokedaisy.app.companion.HubInboxItem
import com.pokedaisy.app.companion.HubLobbyState
import com.pokedaisy.app.companion.HubMonSummary
import com.pokedaisy.app.companion.HubPlayer
import com.pokedaisy.app.companion.HubPlayerProfile
import com.pokedaisy.app.companion.HubTradeRoom
import com.pokedaisy.app.companion.ItemUse
import com.pokedaisy.app.companion.OnlineBattleBridge
import com.pokedaisy.app.companion.OnlineBattlePhase
import com.pokedaisy.app.companion.OnlineDexNavBridge
import com.pokedaisy.app.companion.OnlineHubClient
import com.pokedaisy.app.companion.OnlineOverworldBridge
import com.pokedaisy.app.companion.badgeDefsForGame
import com.pokedaisy.app.companion.data.BoundlessBlack2
import com.pokedaisy.app.companion.data.CrossGameMon
import com.pokedaisy.app.companion.data.Gen4PcSlot
import com.pokedaisy.app.companion.data.HgReloaded
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.hasData
import com.pokedaisy.app.companion.data.isDsGame
import com.pokedaisy.app.companion.data.speciesName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private enum class OnlineSubTab(val label: String) {
    LINK("LINK"),
    LOBBY("LOBBY"),
    TRADE("TRADE"),
    BANK("STORE"),
    BOARD("BOARD"),
}

private enum class TradeMode(val label: String) {
    GTS("GTS"),
    ROOM("ROOM"),
    INBOX("INBOX"),
}

private enum class LobbyView(val label: String) {
    TRAINERS("TRAINERS"),
    CHAT("CHAT"),
}

private val BOARD_GAMES = listOf(
    HubGameId.HGRELOADED to "HGRL",
    HubGameId.BOUNDLESS_BLACK2 to "BB2",
    HubGameId.QUETZAL to "QTZ",
    "all" to "ALL",
)

private val STATUS_OPTIONS = listOf("ONLINE", "LFB", "LFT")
private val LEADERBOARD_SORTS = listOf("badges" to "BADGE", "wins" to "WINS", "e4" to "E4", "dex" to "DEX", "playtime" to "TIME", "trades" to "TRD")
private val QUICK_CHATS = listOf("LF Battle!", "LF Trade!", "GG!", "Check GTS!")

/**
 * Self-contained Overworld Co-op MP state holder shared between ONLINE > LOBBY and WORLD > SPRITES
 * when the host doesn't pass hoisted co-op callbacks. Keeps sync alive across tab switches.
 */
internal object OverworldCoopController {
    var joined by mutableStateOf(false)
    var nearbyCount by mutableIntStateOf(0)
    var lastNotice by mutableStateOf<String?>(null)
    var selectedSpriteTag by mutableIntStateOf(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var syncJob: Job? = null

    fun toggle(itemUse: ItemUse?, playerId: String, trainerName: String, gameId: String) {
        if (joined) {
            joined = false
            nearbyCount = 0
            syncJob?.cancel()
            syncJob = null
            itemUse?.let { use ->
                scope.launch {
                    runCatching { OnlineOverworldBridge.clearMailbox(use) }
                    runCatching { com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use) }
                }
            }
            return
        }
        val use = itemUse ?: return
        if (!use.canOnlineBattle()) return
        lastNotice = null
        joined = true
        syncJob?.cancel()
        syncJob = scope.launch {
            runCatching { com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use) }
            OnlineOverworldBridge.runSyncLoop(
                itemUse = use,
                hub = OnlineHubClient,
                playerId = playerId,
                trainerName = trainerName,
                gameId = gameId,
                localSpriteOverride = { selectedSpriteTag },
                isEnabled = { joined },
                onStatus = { nearbyCount = it },
                onDisconnected = { reason ->
                    joined = false
                    nearbyCount = 0
                    lastNotice = "Online Overworld disconnected ($reason). Game saved — resumed in single player."
                    scope.launch {
                        runCatching { com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use) }
                    }
                },
            )
        }
    }
}

/**
 * Background telemetry heartbeat & automatic Gym Clear Team recorder.
 * Lives at the CompanionScreen level so beating a Gym Leader captures the
 * winning party even when the player is on PARTY / BATTLE / MAP.
 */
@Composable
fun OnlineHeartbeatEffect(snapshot: SnapshotView) {
    val active = snapshot.hasData &&
        (snapshot.game.isDsGame || snapshot.game == com.pokedaisy.app.companion.data.GameKind.QUETZAL) &&
        snapshot.party.isNotEmpty() &&
        !snapshot.trainerName.isNullOrBlank() &&
        snapshot.trainerId != 0
    val playerId = if (active) OnlineHubClient.playerIdFor(snapshot) else ""
    val latestSnapshot by rememberUpdatedState(snapshot)
    var lastBadges by remember(snapshot.game, playerId) { mutableIntStateOf(-1) }
    var lastSyncTick by remember(snapshot.game, playerId) { mutableIntStateOf(0) }
    var hadRecentBattle by remember(snapshot.game, playerId) { mutableStateOf(false) }
    var battleTeamSnapshot by remember(snapshot.game, playerId) { mutableStateOf<List<HubMonSummary>>(emptyList()) }
    var pendingGymClears by remember(snapshot.game, playerId) { mutableStateOf<Map<Int, List<HubMonSummary>>>(emptyMap()) }
    var pendingE4Clears by remember(snapshot.game, playerId) { mutableStateOf<List<Pair<Int, List<HubMonSummary>>>>(emptyList()) }

    // Live Elite 4 Gauntlet & Move Counter (tracks PP decreases across E4 + Champion battles)
    var inE4Run by remember(snapshot.game, playerId) { mutableStateOf(false) }
    var e4MovesUsed by remember(snapshot.game, playerId) { mutableIntStateOf(0) }
    var lastPartyPp by remember(snapshot.game, playerId) { mutableStateOf<List<List<Int>>>(emptyList()) }
    var e4ReportedInHof by remember(snapshot.game, playerId) { mutableStateOf(false) }

    val currentBadges = if (active) OnlineHubClient.badgesMaskFor(snapshot) else -1
    val locLower = snapshot.location.mapSecName.lowercase()

    // Keep hadRecentBattle armed during battle and for 3 minutes after battle ends (covers Whitney crying & post-battle dialogue)
    LaunchedEffect(active, playerId, snapshot.inBattle) {
        if (!active || playerId.isEmpty()) return@LaunchedEffect
        if (snapshot.inBattle) {
            hadRecentBattle = true
            battleTeamSnapshot = OnlineHubClient.partySummaries(latestSnapshot.party)
        } else if (hadRecentBattle) {
            delay(180_000)
            hadRecentBattle = false
        }
    }

    // Track Elite 4 gauntlet entry, live moves used (via PP deltas in battle), and Hall of Fame completion
    val partyPpKey = if (active) snapshot.party.map { m -> m.moves.map { it.pp } } else emptyList()
    LaunchedEffect(active, playerId, locLower, snapshot.inBattle, partyPpKey) {
        if (!active || playerId.isEmpty()) return@LaunchedEffect
        val isHof = locLower.contains("hall of fame")
        val isLeague = locLower.contains("indigo plateau") ||
            locLower.contains("pokemon league") ||
            locLower.contains("pokémon league") ||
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
            locLower.contains("alder")

        if (isLeague && snapshot.inBattle && !inE4Run) {
            inE4Run = true
            e4MovesUsed = 0
            e4ReportedInHof = false
        }
        if (inE4Run && snapshot.inBattle && lastPartyPp.size == partyPpKey.size) {
            var deltaMoves = 0
            for (i in partyPpKey.indices) {
                val curM = partyPpKey[i]
                val prevM = lastPartyPp[i]
                val n = minOf(curM.size, prevM.size)
                for (j in 0 until n) {
                    if (prevM[j] > curM[j]) deltaMoves++
                }
            }
            if (deltaMoves in 1..4) e4MovesUsed += deltaMoves
        }
        lastPartyPp = partyPpKey

        if (isHof && !e4ReportedInHof) {
            e4ReportedInHof = true
            val moves = e4MovesUsed.coerceAtLeast(1)
            val liveTeam = OnlineHubClient.partySummaries(latestSnapshot.party)
            val team = if (liveTeam.isNotEmpty()) liveTeam else battleTeamSnapshot
            inE4Run = false
            e4MovesUsed = 0
            if (team.isNotEmpty()) {
                val entry = moves to team
                pendingE4Clears = pendingE4Clears + entry
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        OnlineHubClient.heartbeat(
                            snapshot = latestSnapshot,
                            newElite4Clear = entry,
                        )
                        true
                    }.getOrDefault(false)
                }
                if (ok) {
                    pendingE4Clears = pendingE4Clears.drop(1)
                }
            }
        } else if (!isHof && !isLeague) {
            e4ReportedInHof = false
            if (inE4Run) {
                inE4Run = false
                e4MovesUsed = 0
            }
        }
    }

    // Detect a single newly earned badge bit (0 -> 1) during live play (never on initial save load).
    // Queues into pendingGymClears so a transient network drop never loses a gym-clear team.
    LaunchedEffect(active, playerId, currentBadges) {
        if (!active || playerId.isEmpty() || currentBadges < 0) return@LaunchedEffect
        val prev = lastBadges
        // Ignore transient zero reads after badges were already populated
        if (prev > 0 && currentBadges == 0) return@LaunchedEffect
        lastBadges = currentBadges
        val livePlayEligible = hadRecentBattle || locLower.contains("gym") || lastSyncTick >= 1
        if (prev >= 0 && currentBadges > 0 && livePlayEligible) {
            val newlyEarned = (0 until 16).filter { bit ->
                ((prev shr bit) and 1) == 0 && ((currentBadges shr bit) and 1) == 1
            }
            if (newlyEarned.size == 1) {
                val badgeIdx = newlyEarned.first()
                val liveTeam = OnlineHubClient.partySummaries(latestSnapshot.party)
                val team = if (liveTeam.isNotEmpty()) liveTeam else battleTeamSnapshot
                if (team.isNotEmpty()) {
                    pendingGymClears = pendingGymClears + (badgeIdx to team)
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            OnlineHubClient.heartbeat(
                                snapshot = latestSnapshot,
                                newGymClears = pendingGymClears.entries.map { it.key to it.value },
                            )
                            true
                        }.getOrDefault(false)
                    }
                    if (ok) {
                        pendingGymClears = pendingGymClears - badgeIdx
                    }
                }
            }
        }
    }

    // Silent Remember Me session validation / profile tracker hydration once per launch
    LaunchedEffect(OnlineHubClient.authToken, playerId) {
        if (OnlineHubClient.authToken.isNotBlank() && OnlineHubClient.authProfile == null) {
            val res = withContext(Dispatchers.IO) {
                runCatching { OnlineHubClient.authMe(playerId = playerId) }.getOrNull()
            }
            if (res?.unauthorized == true) {
                OnlineHubClient.signOutLocal()
            }
        }
    }

    // Periodic lightweight heartbeat every 25s while playing (always uses latestSnapshot; flushes pendingGymClears & pendingE4Clears)
    LaunchedEffect(active, playerId) {
        if (!active || playerId.isEmpty()) return@LaunchedEffect
        while (true) {
            val snap = latestSnapshot
            val toFlush = pendingGymClears
            val nextE4 = pendingE4Clears.firstOrNull()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    OnlineHubClient.heartbeat(
                        snapshot = snap,
                        newGymClears = toFlush.entries.map { it.key to it.value },
                        newElite4Clear = nextE4,
                    )
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                if (toFlush.isNotEmpty()) pendingGymClears = pendingGymClears - toFlush.keys
                if (nextE4 != null) pendingE4Clears = pendingE4Clears.drop(1)
            }
            lastSyncTick++
            delay(25_000)
        }
    }
}

private sealed class PcPickPurpose {
    data object GtsDeposit : PcPickPurpose()
    data object WonderTrade : PcPickPurpose()
    data object BankDeposit : PcPickPurpose()
    data object PokeLabPick : PcPickPurpose()
    data class GtsTrade(val listing: HubGtsListing) : PcPickPurpose()
    data class RoomOffer(val code: String) : PcPickPurpose()
}

private suspend fun ItemUse.readOnlinePcSuspend(): List<Gen4PcSlot> =
    suspendCancellableCoroutine { cont -> readOnlinePc { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.takeOnlinePcSuspend(box: Int, slot: Int, personality: Long): ByteArray? =
    suspendCancellableCoroutine { cont -> takeOnlinePc(box, slot, personality) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.placeOnlinePcSuspend(pk4: ByteArray, preferBox: Int = -1, preferSlot: Int = -1): Pair<Int, Int>? =
    suspendCancellableCoroutine { cont -> placeOnlinePc(pk4, preferBox, preferSlot) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.applyPokeLabSuspend(
    box: Int,
    slot: Int,
    personality: Long,
    badges: Int,
    action: com.pokedaisy.app.companion.data.PokeLabAction,
): com.pokedaisy.app.companion.data.PokeLabResult =
    suspendCancellableCoroutine { cont ->
        applyPokeLab(box, slot, personality, badges, action) { if (cont.isActive) cont.resume(it) }
    }

private suspend fun ItemUse.spendOnlineMoneySuspend(
    cost: Long,
): com.pokedaisy.app.companion.data.PokeLabResult =
    suspendCancellableCoroutine { cont ->
        spendOnlineMoney(cost) { if (cont.isActive) cont.resume(it) }
    }

private suspend fun deliverOnlineTradeMon(
    use: ItemUse,
    sentPk4: ByteArray?,
    recvPk4: ByteArray,
    partnerName: String,
    isWifiGts: Boolean,
    preferBox: Int = -1,
    preferSlot: Int = -1,
    speciesName: (Int) -> String,
): Pair<Boolean, String> {
    val anim = com.pokedaisy.app.companion.OnlineTradeBridge.tryRunInGameTrade(
        itemUse = use,
        sentPk4 = sentPk4,
        recvPk4 = recvPk4,
        partnerName = partnerName,
        isWifiGts = isWifiGts,
    )
    if (anim.usedInGameTrade) {
        if (!anim.placedInPc) {
            return false to "In-game trade finished, but all PC Boxes are full!"
        }
        val evoPart = if (anim.evolvedSpecies > 0) " It evolved into ${speciesName(anim.evolvedSpecies)}!" else ""
        val savePart = if (anim.savedOk) " Game auto-saved." else " Save in-game."
        return true to "Placed in PC Box.$evoPart$savePart"
    }
    val placed = use.placeOnlinePcSuspend(recvPk4, preferBox, preferSlot)
    return if (placed != null) {
        val saved = com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
        val saveHint = if (saved) " Auto-saving in-game..." else " Save in-game."
        true to "Placed in Box ${placed.first + 1}, Slot ${placed.second + 1}!$saveHint"
    } else {
        false to "All PC Boxes are full!"
    }
}

/**
 * The unified ONLINE tab: Lobby (+ Overworld Co-op MP & Battle Matchmaking),
 * Unified Trade (GTS + Link Trade Room + Inbox), PokeStore (with Lab/Gen picker),
 * and Leaderboard — all styled with PokeFlower's OPTION UI.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun OnlineScreen(
    snapshot: SnapshotView,
    modifier: Modifier = Modifier,
    itemUse: ItemUse? = null,
    onOpenWorld: (() -> Unit)? = null,
    onOpenGuide: (() -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    owJoined: Boolean? = null,
    owNearbyCount: Int = 0,
    selectedSpriteTag: Int = 0,
    owLastNotice: String? = null,
    onToggleJoin: (() -> Unit)? = null,
) {
    val m = rememberGbaTextMetrics()
    val small = rememberGbaTextMetrics(1f)
    val scope = rememberCoroutineScope()
    val playerId = remember(snapshot.game, snapshot.trainerId, snapshot.trainerName) { OnlineHubClient.playerIdFor(snapshot) }
    val myGameId = remember(snapshot.game) { OnlineHubClient.gameIdFor(snapshot) }
    val trainerName = remember(snapshot.trainerName) { OnlineHubClient.trainerNameFor(snapshot) }

    val isGbaGame = !snapshot.game.isDsGame
    val isQuetzal = snapshot.game == com.pokedaisy.app.companion.data.GameKind.QUETZAL
    val visibleSubTabs = remember(isGbaGame, isQuetzal) {
        when {
            !isGbaGame -> listOf(OnlineSubTab.LOBBY, OnlineSubTab.TRADE, OnlineSubTab.BANK, OnlineSubTab.BOARD)
            isQuetzal -> listOf(OnlineSubTab.LINK, OnlineSubTab.LOBBY, OnlineSubTab.TRADE, OnlineSubTab.BANK, OnlineSubTab.BOARD)
            else -> listOf(OnlineSubTab.LINK, OnlineSubTab.BOARD)
        }
    }
    var subTab by remember(isGbaGame) { mutableStateOf(if (isGbaGame) OnlineSubTab.LINK else OnlineSubTab.LOBBY) }
    var tradeMode by remember { mutableStateOf(TradeMode.GTS) }
    var lobbyView by remember { mutableStateOf(LobbyView.TRAINERS) }
    var coopExpanded by remember { mutableStateOf(false) }
    var myStatus by remember { mutableStateOf("ONLINE") }
    var health by remember { mutableStateOf<HubHealth?>(null) }
    var lobby by remember { mutableStateOf<HubLobbyState?>(null) }
    var boardSort by remember { mutableStateOf("badges") }
    var boardGame by remember(myGameId) { mutableStateOf(myGameId) }
    var boardOnlineOnly by remember { mutableStateOf(false) }
    var showBoardGamePicker by remember { mutableStateOf(false) }
    var showBoardSortPicker by remember { mutableStateOf(false) }
    var showLabPicker by remember { mutableStateOf(false) }
    var leaderboard by remember { mutableStateOf<List<HubPlayer>>(emptyList()) }
    var openProfile by remember { mutableStateOf<HubPlayerProfile?>(null) }
    var comparePair by remember { mutableStateOf<Pair<HubPlayerProfile, HubPlayerProfile>?>(null) }
    var compareLoading by remember { mutableStateOf(false) }
    var editingCardPlayer by remember { mutableStateOf<HubPlayer?>(null) }
    var savingCard by remember { mutableStateOf(false) }
    var gtsListings by remember { mutableStateOf<List<HubGtsListing>>(emptyList()) }
    var gtsShinyOnly by remember { mutableStateOf(false) }
    var inboxItems by remember { mutableStateOf<List<HubInboxItem>>(emptyList()) }
    var activeRoom by remember { mutableStateOf<HubTradeRoom?>(null) }
    var roomCodeInput by remember { mutableStateOf("") }
    var myRoomOfferSlot by remember { mutableStateOf<Gen4PcSlot?>(null) }
    var swappedRoomCodes by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pcPickPurpose by remember { mutableStateOf<PcPickPurpose?>(null) }
    var pcSlots by remember { mutableStateOf<List<Gen4PcSlot>>(emptyList()) }
    var pcLoading by remember { mutableStateOf(false) }
    var bankMons by remember { mutableStateOf<List<HubBankMon>>(emptyList()) }
    var pokeLabSlot by remember { mutableStateOf<Gen4PcSlot?>(null) }
    var showPokeGenerator by remember { mutableStateOf(false) }
    var pokeLabBusy by remember { mutableStateOf(false) }
    var pokeLabMoneyOverride by remember { mutableStateOf<Long?>(null) }
    var battleFormat by remember { mutableStateOf("SINGLES") }
    var battleLevelRule by remember { mutableStateOf("LV50") }
    var chatInput by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var offlineError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var detectedHgrRomVer by remember(myGameId) { mutableIntStateOf(-1) }
    var romBannerDismissed by remember(myGameId) { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }

    val effectiveOwJoined = owJoined ?: OverworldCoopController.joined
    val effectiveOwNearby = if (owJoined != null) owNearbyCount else OverworldCoopController.nearbyCount
    val effectiveOwNotice = if (owJoined != null) owLastNotice else OverworldCoopController.lastNotice
    val effectiveSpriteTag = if (selectedSpriteTag != 0) selectedSpriteTag else OverworldCoopController.selectedSpriteTag
    val effectiveSpriteLabel = remember(effectiveSpriteTag) {
        VERIFIED_PLAYER_SPRITES.firstOrNull { it.tag == effectiveSpriteTag }?.label ?: "Default"
    }
    val toggleOverworldCoop: () -> Unit = {
        val joining = !effectiveOwJoined
        if (onToggleJoin != null) {
            onToggleJoin()
        } else {
            OverworldCoopController.toggle(itemUse, playerId, trainerName, myGameId)
        }
        notice = if (joining) {
            "Joining Overworld Multiplayer — auto-saving in-game..."
        } else {
            "Left Overworld Multiplayer — auto-saving in-game..."
        }
    }

    // Detect HeartGold Reloaded ROM version from PFD1 mailbox so PokeFlower can recommend ROM updates
    LaunchedEffect(itemUse, myGameId) {
        val use = itemUse ?: return@LaunchedEffect
        if (HubGameId.isGen5(myGameId) || !use.canOnlineBattle()) return@LaunchedEffect
        val st = OnlineDexNavBridge.readStatus(use)
        detectedHgrRomVer = st?.romVersion ?: 0
    }

    fun showNotice(msg: String) {
        notice = msg
    }

    fun placeholderProfileFor(pid: String): HubPlayerProfile {
        val fromBoard = leaderboard.firstOrNull { it.playerId == pid }
            ?: lobby?.players?.firstOrNull { it.playerId == pid }
        val player = if (pid == playerId && snapshot.hasData) {
            OnlineHubClient.localPlayerFromSnapshot(snapshot, fromBoard)
        } else {
            fromBoard ?: HubPlayer(
                playerId = pid,
                gameId = myGameId,
                trainerName = if (pid == playerId) trainerName else "Trainer",
                trainerId = if (pid == playerId) snapshot.trainerId else 0,
                badgesMask = 0,
                badgeCount = 0,
                pokedexCaught = 0,
            )
        }
        return HubPlayerProfile(player = player, gymClears = emptyList(), elite4Clears = emptyList())
    }

    fun openCompare(leftPid: String, rightPid: String) {
        comparePair = placeholderProfileFor(leftPid) to placeholderProfileFor(rightPid)
        compareLoading = true
        scope.launch {
            val (leftFetched, rightFetched) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val lDef = async { runCatching { OnlineHubClient.fetchPlayerProfile(leftPid) }.getOrNull() }
                    val rDef = async { runCatching { OnlineHubClient.fetchPlayerProfile(rightPid) }.getOrNull() }
                    lDef.await() to rDef.await()
                }
            }
            val resolvedLeft = when {
                leftPid == playerId && snapshot.hasData -> {
                    val base = leftFetched ?: placeholderProfileFor(leftPid)
                    base.copy(player = OnlineHubClient.localPlayerFromSnapshot(snapshot, base.player))
                }
                leftFetched != null -> leftFetched
                else -> placeholderProfileFor(leftPid)
            }
            val resolvedRight = when {
                rightPid == playerId && snapshot.hasData -> {
                    val base = rightFetched ?: placeholderProfileFor(rightPid)
                    base.copy(player = OnlineHubClient.localPlayerFromSnapshot(snapshot, base.player))
                }
                rightFetched != null -> rightFetched
                else -> placeholderProfileFor(rightPid)
            }
            comparePair = resolvedLeft to resolvedRight
            compareLoading = false
        }
    }

    fun refreshAll() {
        scope.launch {
            loading = true
            offlineError = null
            try {
                withContext(Dispatchers.IO) {
                    if (snapshot.hasData) {
                        OnlineHubClient.heartbeat(snapshot, status = myStatus)
                    }
                    val h = OnlineHubClient.health()
                    health = h
                    when (subTab) {
                        OnlineSubTab.LINK -> if (!GbaLinkClient.connected) GbaLinkClient.refreshRooms(snapshot.game)
                        OnlineSubTab.LOBBY -> lobby = OnlineHubClient.fetchLobby(playerId)
                        OnlineSubTab.TRADE -> {
                            gtsListings = OnlineHubClient.fetchGts(shinyOnly = gtsShinyOnly)
                            inboxItems = OnlineHubClient.fetchInbox(playerId)
                            activeRoom?.let { r ->
                                activeRoom = OnlineHubClient.tradeState(r.code, playerId) ?: r
                            }
                        }
                        OnlineSubTab.BANK -> bankMons = OnlineHubClient.bankList(playerId)
                        OnlineSubTab.BOARD -> leaderboard = OnlineHubClient.fetchLeaderboard(boardSort, boardGame)
                    }
                }
            } catch (e: Exception) {
                offlineError = e.message ?: "Can't reach Online Hub server"
            } finally {
                loading = false
            }
        }
    }

    fun openPcPicker(purpose: PcPickPurpose) {
        val use = itemUse
        if (use == null || !use.canOnlinePc()) {
            showNotice("PC Box sync requires HeartGold Reloaded or Boundless Black 2 running.")
            return
        }
        if (snapshot.inBattle) {
            showNotice("Finish your battle before moving PC Box Pokémon.")
            return
        }
        pcPickPurpose = purpose
        pcLoading = true
        scope.launch {
            pcSlots = use.readOnlinePcSuspend().filter { !it.isEgg }
            pcLoading = false
        }
    }

    fun handlePcSlotPicked(chosen: Gen4PcSlot) {
        val purpose = pcPickPurpose ?: return
        val use = itemUse ?: return
        pcPickPurpose = null
        scope.launch {
            when (purpose) {
                is PcPickPurpose.GtsDeposit -> {
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box (slot changed).")
                        return@launch
                    }
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.gtsDeposit(playerId, trainerName, chosen, pk4, sourceGame = myGameId) }.getOrDefault(false)
                    }
                    if (ok) {
                        com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
                        showNotice("Deposited ${chosen.nickname.ifBlank { speciesName(chosen.species) }} to GTS! Auto-saving in-game...")
                        refreshAll()
                    } else {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice("GTS deposit failed — Pokémon safely returned to Box ${chosen.box + 1}.")
                    }
                }
                is PcPickPurpose.WonderTrade -> {
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box.")
                        return@launch
                    }
                    val res = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.wonderSubmit(playerId, trainerName, chosen, pk4, sourceGame = myGameId) }.getOrNull()
                    }
                    if (res == null || !res.ok) {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice("Wonder Trade failed — Pokémon returned to Box ${chosen.box + 1}.")
                    } else if (res.matched && res.receivedPk4 != null) {
                        val (converted, decision) = CrossGameMon.convertForTarget(res.receivedPk4, res.sourceGame, myGameId)
                        if (converted == null) {
                            showNotice(decision.blockReason ?: "Could not convert received Pokémon for this game.")
                        } else {
                            val (_, detail) = deliverOnlineTradeMon(
                                use = use,
                                sentPk4 = pk4,
                                recvPk4 = converted,
                                partnerName = res.fromName,
                                isWifiGts = true,
                                preferBox = chosen.box,
                                preferSlot = chosen.slot,
                                speciesName = { speciesName(it) },
                            )
                            val crossTag = if (res.sourceGame != myGameId) " [${HubGameId.shortTag(res.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                            showNotice("Wonder Trade matched$crossTag! Received ${speciesName(res.species)} Lv.${res.level} from ${res.fromName}. $detail")
                        }
                        refreshAll()
                    } else {
                        showNotice("Sent to Wonder Trade pool! When matched, claim your new Pokémon in TRADE -> INBOX.")
                        refreshAll()
                    }
                }
                is PcPickPurpose.GtsTrade -> {
                    val listing = purpose.listing
                    if (listing.wantSpecies > 0 && chosen.species != listing.wantSpecies) {
                        showNotice("This listing wants ${speciesName(listing.wantSpecies)}.")
                        return@launch
                    }
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box.")
                        return@launch
                    }
                    val res = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.gtsTrade(listing.id, playerId, trainerName, chosen, pk4, sourceGame = myGameId) }.getOrNull()
                    }
                    if (res == null || !res.ok || res.receivedPk4 == null) {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice(res?.error ?: "GTS trade failed — Pokémon returned to Box ${chosen.box + 1}.")
                    } else {
                        val (converted, decision) = CrossGameMon.convertForTarget(res.receivedPk4, res.sourceGame, myGameId)
                        if (converted == null) {
                            showNotice(decision.blockReason ?: "Could not convert received Pokémon for this game.")
                        } else {
                            val (_, detail) = deliverOnlineTradeMon(
                                use = use,
                                sentPk4 = pk4,
                                recvPk4 = converted,
                                partnerName = res.fromName,
                                isWifiGts = true,
                                preferBox = chosen.box,
                                preferSlot = chosen.slot,
                                speciesName = { speciesName(it) },
                            )
                            val crossTag = if (res.sourceGame != myGameId) " [${HubGameId.shortTag(res.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                            showNotice("Traded$crossTag! Received ${speciesName(res.species)} from ${res.fromName}. $detail")
                        }
                        refreshAll()
                    }
                }
                is PcPickPurpose.BankDeposit -> {
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box.")
                        return@launch
                    }
                    val legalStatus = if (com.pokedaisy.app.companion.data.PfLegalityEngine.validateRaw(pk4, myGameId).legal) "LEGAL" else "FLAGGED"
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.bankDeposit(playerId, trainerName, chosen, pk4, sourceGame = myGameId, legalStatus = legalStatus) }.getOrDefault(false)
                    }
                    if (ok) {
                        com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
                        showNotice("Deposited ${speciesName(chosen.species)} Lv.${chosen.level} into PokeStore! Auto-saving in-game...")
                        refreshAll()
                    } else {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice("Bank deposit failed — Pokémon returned to Box ${chosen.box + 1}.")
                    }
                }
                is PcPickPurpose.PokeLabPick -> {
                    pokeLabMoneyOverride = null
                    pokeLabSlot = chosen
                }
                is PcPickPurpose.RoomOffer -> {
                    myRoomOfferSlot = chosen
                    val updated = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.tradeOffer(purpose.code, playerId, chosen, chosen.pk4, sourceGame = myGameId) }.getOrNull()
                    }
                    if (updated != null) {
                        activeRoom = updated
                        showNotice("Offered ${chosen.nickname.ifBlank { speciesName(chosen.species) }}! Hit CONFIRM when ready.")
                    } else {
                        showNotice("Could not post trade offer.")
                    }
                }
            }
        }
    }

    LaunchedEffect(subTab, boardSort, boardGame, gtsShinyOnly, myStatus) {
        refreshAll()
    }

    // Auto-refresh active sub-tab every 12 seconds while viewing ONLINE
    LaunchedEffect(subTab, activeRoom?.code, boardGame) {
        while (true) {
            delay(12_000)
            withContext(Dispatchers.IO) {
                runCatching {
                    health = OnlineHubClient.health()
                    when (subTab) {
                        OnlineSubTab.LINK -> if (!GbaLinkClient.connected) GbaLinkClient.refreshRooms(snapshot.game)
                        OnlineSubTab.LOBBY -> lobby = OnlineHubClient.fetchLobby(playerId)
                        OnlineSubTab.BOARD -> leaderboard = OnlineHubClient.fetchLeaderboard(boardSort, boardGame)
                        OnlineSubTab.TRADE -> {
                            gtsListings = OnlineHubClient.fetchGts(shinyOnly = gtsShinyOnly)
                            inboxItems = OnlineHubClient.fetchInbox(playerId)
                            activeRoom?.let { r ->
                                activeRoom = OnlineHubClient.tradeState(r.code, playerId) ?: r
                            }
                        }
                        OnlineSubTab.BANK -> bankMons = OnlineHubClient.bankList(playerId)
                    }
                }
            }
        }
    }

    // Auto-complete Link Trade Room swap in live PC Box RAM once both trainers confirm
    LaunchedEffect(activeRoom?.code, activeRoom?.status, activeRoom?.receivedPk4B64) {
        val room = activeRoom ?: return@LaunchedEffect
        val use = itemUse ?: return@LaunchedEffect
        if (room.status == "COMPLETED" && room.code !in swappedRoomCodes && !room.receivedPk4B64.isNullOrBlank()) {
            val receivedRaw = OnlineHubClient.decodePk4(room.receivedPk4B64) ?: return@LaunchedEffect
            val srcGame = room.receivedSourceGame ?: HubGameId.HGRELOADED
            val (converted, decision) = CrossGameMon.convertForTarget(receivedRaw, srcGame, myGameId)
            val offered = myRoomOfferSlot
            swappedRoomCodes = swappedRoomCodes + room.code
            if (converted == null) {
                showNotice(decision.blockReason ?: "Could not convert trade partner's Pokémon.")
                return@LaunchedEffect
            }
            val sentPk4 = if (offered != null) {
                use.takeOnlinePcSuspend(offered.box, offered.slot, offered.personality)
            } else null
            val partnerName = if (room.hostId == playerId) (room.guestName ?: "Trainer") else room.hostName
            val (_, detail) = deliverOnlineTradeMon(
                use = use,
                sentPk4 = sentPk4,
                recvPk4 = converted,
                partnerName = partnerName,
                isWifiGts = false,
                preferBox = offered?.box ?: -1,
                preferSlot = offered?.slot ?: -1,
                speciesName = { speciesName(it) },
            )
            myRoomOfferSlot = null
            val crossTag = if (srcGame != myGameId) " [${HubGameId.shortTag(srcGame)}→${HubGameId.shortTag(myGameId)}]" else ""
            showNotice("Link Trade$crossTag complete! $detail")
        }
    }

    // Back closes PokeGenerator, PokeLab, card editor, PC picker, or open trainer profile before leaving the tab
    CompanionBackHandler(enabled = showPokeGenerator || pokeLabSlot != null || editingCardPlayer != null || pcPickPurpose != null || openProfile != null) {
        if (showPokeGenerator) showPokeGenerator = false
        else if (pokeLabSlot != null) pokeLabSlot = null
        else if (editingCardPlayer != null) editingCardPlayer = null
        else if (pcPickPurpose != null) pcPickPurpose = null
        else openProfile = null
    }

    if (showPokeGenerator) {
        val liveMoney = pokeLabMoneyOverride ?: (snapshot.money?.toLong() ?: 0L)
        val canSpendMoney = itemUse?.canOnlinePc() == true
        PokeGeneratorSheet(
            myGameId = myGameId,
            trainerName = trainerName,
            money = liveMoney,
            canSpendMoney = canSpendMoney,
            canPcPlace = itemUse?.canOnlinePc() == true,
            busy = pokeLabBusy,
            notice = notice,
            speciesNameLookup = { speciesName(it) },
            onGenerateToPc = { gen, cost ->
                val use = itemUse ?: return@PokeGeneratorSheet
                if (pokeLabBusy) return@PokeGeneratorSheet
                scope.launch {
                    pokeLabBusy = true
                    val paid = use.spendOnlineMoneySuspend(cost)
                    if (!paid.ok) {
                        showNotice(paid.message)
                        pokeLabBusy = false
                        return@launch
                    }
                    if (paid.newMoney != null) pokeLabMoneyOverride = paid.newMoney
                    val placed = use.placeOnlinePcSuspend(gen.rawBytes)
                    if (placed != null) {
                        val gSp = if (HubGameId.isGen5(myGameId)) BoundlessBlack2.speciesOf(gen.mon.nationalSpecies) else HgReloaded.speciesOf(gen.mon.nationalSpecies)
                        val spLabel = speciesName(if (gSp > 0) gSp else gen.mon.nationalSpecies)
                        com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
                        showNotice("Generated $spLabel Lv.${gen.mon.metLevel} into Box ${placed.first + 1}, Slot ${placed.second + 1} (spent ₽$cost)! Auto-saving in-game...")
                    } else {
                        val refund = use.spendOnlineMoneySuspend(-cost)
                        if (refund.newMoney != null) pokeLabMoneyOverride = refund.newMoney
                        showNotice("PC Boxes full — refunded ₽$cost.")
                    }
                    pokeLabBusy = false
                }
            },
            onGenerateToBank = { gen, cost ->
                val use = itemUse ?: return@PokeGeneratorSheet
                if (pokeLabBusy) return@PokeGeneratorSheet
                scope.launch {
                    pokeLabBusy = true
                    val paid = use.spendOnlineMoneySuspend(cost)
                    if (!paid.ok) {
                        showNotice(paid.message)
                        pokeLabBusy = false
                        return@launch
                    }
                    if (paid.newMoney != null) pokeLabMoneyOverride = paid.newMoney
                    val fakeSlot = Gen4PcSlot(
                        box = 0,
                        slot = 0,
                        species = gen.mon.nationalSpecies,
                        form = gen.mon.form,
                        level = gen.mon.metLevel,
                        shiny = gen.mon.shiny,
                        isEgg = gen.mon.isEgg,
                        nickname = gen.mon.nickname,
                        heldItem = gen.mon.heldItem,
                        moves = gen.mon.moves.toList(),
                        personality = gen.mon.personality,
                        pk4 = gen.rawBytes,
                    )
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            OnlineHubClient.bankDeposit(
                                playerId = playerId,
                                trainerName = trainerName,
                                mon = fakeSlot,
                                pk4 = gen.rawBytes,
                                sourceGame = myGameId,
                                legalStatus = if (gen.legality.legal) "LEGAL" else "FLAGGED",
                            )
                        }.getOrDefault(false)
                    }
                    if (ok) {
                        val gSp = if (HubGameId.isGen5(myGameId)) BoundlessBlack2.speciesOf(gen.mon.nationalSpecies) else HgReloaded.speciesOf(gen.mon.nationalSpecies)
                        val spLabel = speciesName(if (gSp > 0) gSp else gen.mon.nationalSpecies)
                        com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
                        showNotice("Generated $spLabel Lv.${gen.mon.metLevel} into PokeStore (spent ₽$cost)! Auto-saving in-game...")
                        refreshAll()
                    } else {
                        val refund = use.spendOnlineMoneySuspend(-cost)
                        if (refund.newMoney != null) pokeLabMoneyOverride = refund.newMoney
                        showNotice("Could not deposit to PokeStore — refunded ₽$cost.")
                    }
                    pokeLabBusy = false
                }
            },
            onClose = { showPokeGenerator = false },
            m = m,
            small = small,
        )
        return
    }

    pokeLabSlot?.let { labMon ->
        val badges = OnlineHubClient.badgesMaskFor(snapshot).countOneBits()
        val liveMoney = pokeLabMoneyOverride ?: (snapshot.money?.toLong() ?: 0L)
        PokeLabSheet(
            slot = labMon,
            myGameId = myGameId,
            money = liveMoney,
            badges = badges,
            busy = pokeLabBusy,
            notice = notice,
            onApply = { action ->
                val use = itemUse ?: return@PokeLabSheet
                if (pokeLabBusy) return@PokeLabSheet
                scope.launch {
                    pokeLabBusy = true
                    val res = use.applyPokeLabSuspend(labMon.box, labMon.slot, labMon.personality, badges, action)
                    showNotice(res.message)
                    if (res.newMoney != null) pokeLabMoneyOverride = res.newMoney
                    if (res.ok) {
                        com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
                        val refreshed = use.readOnlinePcSuspend()
                            .firstOrNull { it.box == labMon.box && it.slot == labMon.slot }
                        if (refreshed != null) pokeLabSlot = refreshed
                    }
                    pokeLabBusy = false
                }
            },
            onPickAnother = {
                pokeLabSlot = null
                openPcPicker(PcPickPurpose.PokeLabPick)
            },
            onClose = { pokeLabSlot = null },
            m = m,
            small = small,
        )
        return
    }

    // Controller B / BACK steps out of selectors, compare view, PC picker, Trainer profile, and Trade Inbox before leaving the tab.
    CompanionBackHandler(enabled = showAccountSheet) { showAccountSheet = false }
    CompanionBackHandler(enabled = !showAccountSheet && comparePair != null) { comparePair = null }
    CompanionBackHandler(enabled = !showAccountSheet && comparePair == null && pcPickPurpose != null) { pcPickPurpose = null }
    CompanionBackHandler(enabled = !showAccountSheet && comparePair == null && pcPickPurpose == null && openProfile != null) { openProfile = null }
    CompanionBackHandler(
        enabled = !showAccountSheet && comparePair == null && pcPickPurpose == null && openProfile == null &&
            !showLabPicker && !showBoardGamePicker && !showBoardSortPicker &&
            subTab == OnlineSubTab.TRADE && tradeMode == TradeMode.INBOX,
    ) { tradeMode = TradeMode.GTS }

    if (showAccountSheet && openProfile == null && editingCardPlayer == null) {
        AccountProfileSheet(
            snapshot = snapshot,
            playerId = playerId,
            m = m,
            small = small,
            onOpenUrl = onOpenUrl,
            onOpenTrainer = { targetPid ->
                scope.launch {
                    val prof = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.fetchPlayerProfile(targetPid) }.getOrNull()
                    }
                    if (prof != null) {
                        showAccountSheet = false
                        openProfile = prof
                    } else {
                        showNotice("Could not load trainer card — try syncing first.")
                    }
                }
            },
            onBack = { showAccountSheet = false },
            modifier = modifier,
        )
        return
    }

    fun stepSubTab(delta: Int) {
        if (visibleSubTabs.size <= 1) return
        val curIdx = visibleSubTabs.indexOf(subTab).coerceAtLeast(0)
        subTab = visibleSubTabs[(curIdx + delta + visibleSubTabs.size) % visibleSubTabs.size]
    }

    // Controller X / Y or L2 / R2 cycles ONLY visibleSubTabs (never hidden GBA/DS tabs!).
    CompanionKeyHandler(
        enabled = !showLabPicker && !showBoardGamePicker && !showBoardSortPicker &&
            comparePair == null && pcPickPurpose == null && openProfile == null,
    ) { key, repeat ->
        if (repeat) return@CompanionKeyHandler false
        when (key) {
            MenuKey.X, MenuKey.R2 -> {
                stepSubTab(1)
                true
            }
            MenuKey.Y, MenuKey.L2 -> {
                stepSubTab(-1)
                true
            }
            else -> false
        }
    }

    if (pcPickPurpose != null) {
        PcBoxPickerView(
            title = when (val p = pcPickPurpose!!) {
                is PcPickPurpose.GtsDeposit -> "PICK MON TO DEPOSIT"
                is PcPickPurpose.WonderTrade -> "PICK MON FOR WONDER TRADE"
                is PcPickPurpose.GtsTrade -> "PICK MON TO TRADE"
                is PcPickPurpose.RoomOffer -> "PICK MON TO OFFER (${p.code})"
                is PcPickPurpose.BankDeposit -> "PICK MON TO DEPOSIT TO POKESTORE"
                is PcPickPurpose.PokeLabPick -> "PICK MON TO EDIT IN POKELAB"
            },
            slots = pcSlots,
            loading = pcLoading,
            m = m,
            small = small,
            onPick = { handlePcSlotPicked(it) },
            onBack = { pcPickPurpose = null },
            modifier = modifier,
        )
        return
    }

    if (editingCardPlayer != null) {
        val target = editingCardPlayer!!
        TrainerCardEditor(
            player = target,
            saving = savingCard,
            m = m,
            small = small,
            onCancel = { editingCardPlayer = null },
            onSave = { newCard ->
                scope.launch {
                    savingCard = true
                    val saved = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.updateTrainerCard(target.playerId, newCard) }.getOrNull()
                    }
                    savingCard = false
                    if (saved != null) {
                        editingCardPlayer = null
                        openProfile = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.fetchPlayerProfile(target.playerId) }.getOrNull()
                        } ?: openProfile
                        showNotice("Trainer Card saved to PokeFlower Hub!")
                    } else {
                        showNotice("Could not save Trainer Card — check connection.")
                    }
                }
            },
            modifier = modifier,
        )
        return
    }

    if (comparePair != null) {
        val (leftProf, rightProf) = comparePair!!
        val candidates = remember(leaderboard, snapshot.hasData, playerId) {
            val base = leaderboard.toMutableList()
            if (snapshot.hasData && base.none { it.playerId == playerId }) {
                base.add(0, OnlineHubClient.localPlayerFromSnapshot(snapshot))
            }
            base
        }
        PlayerCompareScreen(
            leftProfile = leftProf,
            rightProfile = rightProf,
            myPlayerId = playerId,
            candidates = candidates,
            loading = compareLoading,
            onSwap = { comparePair = rightProf to leftProf },
            onPickLeft = { newPid -> openCompare(newPid, rightProf.player.playerId) },
            onPickRight = { newPid -> openCompare(leftProf.player.playerId, newPid) },
            onOpenProfile = { targetPid ->
                scope.launch {
                    val prof = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.fetchPlayerProfile(targetPid) }.getOrNull()
                    }
                    if (prof != null) {
                        comparePair = null
                        openProfile = prof
                    } else {
                        showNotice("Could not load trainer card.")
                    }
                }
            },
            onBack = { comparePair = null },
            m = m,
            small = small,
            modifier = modifier,
        )
        return
    }

    if (openProfile != null) {
        TrainerProfileView(
            profile = openProfile!!,
            myPlayerId = playerId,
            m = m,
            small = small,
            onBack = { openProfile = null },
            onEditCard = { p -> editingCardPlayer = p },
            onCompare = if (openProfile!!.player.playerId != playerId && snapshot.hasData) {
                {
                    val targetPid = openProfile!!.player.playerId
                    openProfile = null
                    openCompare(playerId, targetPid)
                }
            } else null,
            onChallenge = if (openProfile!!.player.playerId != playerId) {
                {
                    val target = openProfile!!.player
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.battleChallenge(playerId, target.playerId) }.getOrDefault(false)
                        }
                        showNotice(if (ok) "Battle challenge sent to ${target.trainerName}!" else "Could not send challenge")
                    }
                }
            } else null,
            modifier = modifier,
        )
        return
    }

    val canPcNow = itemUse?.canOnlinePc() == true
    val latestRomVer = health?.latestHgrRomVersion ?: OnlineDexNavBridge.LATEST_HGR_ROM_VERSION
    val liveCount = health?.onlineCount ?: OnlineHubClient.liveOnlineCount
    val onlineStr = liveCount?.let { "$it ON" } ?: if (offlineError != null) "OFFLINE" else "..."
    val romUpdateBanner = if (!romBannerDismissed && !HubGameId.isGen5(myGameId) && !HubGameId.isQuetzal(myGameId) &&
        detectedHgrRomVer >= 0 && OnlineDexNavBridge.isRomUpdateRecommended(detectedHgrRomVer, latestRomVer)
    ) {
        "ROM UPDATE: HeartGold Reloaded v${OnlineDexNavBridge.formatRomVersion(latestRomVer)} available (v${OnlineDexNavBridge.formatRomVersion(detectedHgrRomVer)})."
    } else null
    val bannerText = notice ?: romUpdateBanner

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Bar 1: Single title bar with compact CARD + Account/Login actions inline
            OptionTitleWindow(
                title = "ONLINE HUB",
                m = m,
                trailing = onlineStr,
            ) {
                Spacer(Modifier.width(m.u * 3))
                OptionButton(
                    label = "CARD",
                    m = small,
                    sidePadding = 4,
                    verticalPadding = 2,
                    onClick = {
                        scope.launch {
                            val prof = withContext(Dispatchers.IO) {
                                if (snapshot.hasData) runCatching { OnlineHubClient.heartbeat(snapshot, status = myStatus) }
                                runCatching { OnlineHubClient.fetchPlayerProfile(playerId) }.getOrNull()
                            }
                            if (prof != null) openProfile = prof
                            else showNotice("Syncing trainer profile — try again in a moment.")
                        }
                    },
                )
                Spacer(Modifier.width(m.u * 2))
                val accountLabel = if (OnlineHubClient.isSignedIn) {
                    "@${OnlineHubClient.authUsername.take(8)}"
                } else {
                    "LOGIN"
                }
                OptionButton(
                    label = accountLabel,
                    m = small,
                    emphasis = !OnlineHubClient.isSignedIn,
                    sidePadding = 4,
                    verticalPadding = 2,
                    onClick = { showAccountSheet = true },
                )
            }

            Spacer(Modifier.height(m.u * 2))

            // Bar 2: Slim sub-navigation bar with subtle L2 / R2 controller hints
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val showPadKeys = (PadHints.shown || LocalCompanionWindow.current || LocalShoulderHints.current) && visibleSubTabs.size > 1
                if (showPadKeys) {
                    PadKey("L2") { stepSubTab(-1) }
                }
                visibleSubTabs.forEach { tab ->
                    val label = when {
                        tab == OnlineSubTab.LINK && GbaLinkClient.connected -> "LINK ●"
                        tab == OnlineSubTab.TRADE && inboxItems.isNotEmpty() -> "${tab.label} (${inboxItems.size})"
                        else -> tab.label
                    }
                    OptionButton(
                        label = label,
                        m = small,
                        emphasis = subTab == tab,
                        sidePadding = 4,
                        verticalPadding = 3,
                        modifier = Modifier.weight(1f).focusStart(subTab == tab),
                        onClick = { subTab = tab },
                    )
                }
                if (showPadKeys) {
                    PadKey("R2") { stepSubTab(1) }
                }
            }

            // Single compact dismissible banner (notice or ROM-update alert, only when non-null)
            if (bannerText != null) {
                Spacer(Modifier.height(m.u * 2))
                OptionListWindow(small, Modifier.fillMaxWidth(), fill = OptionColors.rowSelected, margin = -1) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = m.u * 3, vertical = m.u),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText(bannerText, OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 2)
                        Spacer(Modifier.width(m.u * 3))
                        OptionButton(
                            "OK",
                            small,
                            sidePadding = 4,
                            verticalPadding = 2,
                            onClick = {
                                if (notice != null) notice = null
                                else romBannerDismissed = true
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(m.u * 2))

            if (subTab != OnlineSubTab.LINK && offlineError != null && health == null) {
                OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(m.u * 6),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        GbaText("CAN'T REACH ONLINE HUB", OptionColors.value, OptionColors.valueShadow, m)
                        Spacer(Modifier.height(m.u * 3))
                        GbaText(offlineError ?: "", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 3)
                        Spacer(Modifier.height(m.u * 5))
                        Row(horizontalArrangement = Arrangement.spacedBy(m.u * 3)) {
                            OptionButton(
                                "RETRY",
                                m,
                                emphasis = true,
                                modifier = Modifier.focusLanding("online-offline", take = true),
                                onClick = { refreshAll() },
                            )
                            if (onOpenWorld != null) {
                                OptionButton("WORLD TOOLS", m, onClick = onOpenWorld)
                            }
                        }
                        if (canPcNow) {
                            Spacer(Modifier.height(m.u * 4))
                            GbaText("OFFLINE PC TOOLS STILL AVAILABLE:", OptionColors.muted, OptionColors.mutedShadow, small)
                            Spacer(Modifier.height(m.u * 2))
                            OptionButton("LAB / GEN", small, onClick = { showLabPicker = true })
                        }
                    }
                }
            } else {
                when (subTab) {
                    OnlineSubTab.LINK -> {
                        val romCode = remember(snapshot.game) { com.pokedaisy.app.companion.data.EmulatorCore.current.romCode().orEmpty() }
                        val romSz = remember(snapshot.game) { com.pokedaisy.app.companion.data.EmulatorCore.current.romSize() }
                        val verTag = remember(snapshot.game) {
                            when {
                                snapshot.game != com.pokedaisy.app.companion.data.GameKind.QUETZAL -> "${romCode}_${romSz}"
                                com.pokedaisy.app.companion.data.quetzalV1 -> "qtz_a9v1"
                                com.pokedaisy.app.companion.data.quetzalV084 -> "qtz_084"
                                else -> "qtz_a9v0"
                            }
                        }
                        val title = if (isQuetzal) {
                            when {
                                com.pokedaisy.app.companion.data.quetzalV1 -> "Pokémon Quetzal Alpha 9 v1"
                                com.pokedaisy.app.companion.data.quetzalV084 -> "Pokémon Quetzal Alpha 0.8.4"
                                else -> "Pokémon Quetzal"
                            }
                        } else snapshot.game?.name?.replace('_', ' ') ?: "GBA"
                        Column(
                            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                        ) {
                            GbaLinkPanel(
                                snapshot = snapshot,
                                romSha1Prefix = verTag,
                                romTitle = title,
                                m = m,
                            )
                        }
                    }

                    OnlineSubTab.LOBBY -> LobbyPane(
                        playerId = playerId,
                        trainerName = trainerName,
                        myStatus = myStatus,
                        lobby = lobby,
                        lobbyView = lobbyView,
                        onSelectLobbyView = { lobbyView = it },
                        showOverworldCoop = !isGbaGame,
                        canNativeBattle = itemUse?.canOnlineBattle() == true,
                        owJoined = effectiveOwJoined,
                        owNearbyCount = effectiveOwNearby,
                        owLastNotice = effectiveOwNotice,
                        selectedSpriteLabel = effectiveSpriteLabel,
                        coopExpanded = coopExpanded,
                        onToggleCoopExpanded = { coopExpanded = !coopExpanded },
                        onToggleOverworldCoop = toggleOverworldCoop,
                        onOpenSprites = onOpenWorld,
                        battleState = OnlineBattleBridge.state,
                        battleFormat = battleFormat,
                        battleLevelRule = battleLevelRule,
                        onCycleFormat = { battleFormat = if (battleFormat == "SINGLES") "DOUBLES" else "SINGLES" },
                        onCycleLevelRule = { battleLevelRule = if (battleLevelRule == "LV50") "OPEN" else "LV50" },
                        chatInput = chatInput,
                        onChatInputChange = { chatInput = it },
                        onStatusCycle = {
                            val idx = (STATUS_OPTIONS.indexOf(myStatus) + 1) % STATUS_OPTIONS.size
                            myStatus = STATUS_OPTIONS[idx]
                        },
                        onSendChat = { msg ->
                            val clean = msg.trim()
                            if (clean.isNotEmpty()) {
                                chatInput = ""
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching { OnlineHubClient.postChat(playerId, trainerName, clean) }
                                    }
                                    refreshAll()
                                }
                            }
                        },
                        onOpenProfile = { pid ->
                            scope.launch {
                                openProfile = withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.fetchPlayerProfile(pid) }.getOrNull()
                                }
                            }
                        },
                        onChallenge = { target ->
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        OnlineHubClient.battleChallenge(playerId, target.playerId, battleFormat, battleLevelRule)
                                    }.getOrDefault(false)
                                }
                                showNotice(if (ok) "Challenged ${target.trainerName} ($battleFormat · $battleLevelRule)!" else "Challenge failed")
                                refreshAll()
                            }
                        },
                        onRespondChallenge = { ch, accept ->
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.battleRespond(ch.id, playerId, accept) }.getOrDefault(false)
                                }
                                if (ok && accept) {
                                    showNotice("Match accepted! Tap START (or use Basement Wi-Fi Club for real DS).")
                                }
                                refreshAll()
                            }
                        },
                        onStartBattle = { ch ->
                            val use = itemUse
                            if (use == null || !use.canOnlineBattle()) {
                                showNotice("Direct Wi-Fi battles require HeartGold Reloaded running in PokeFlower. Use Basement Wi-Fi Club on hardware.")
                            } else if (snapshot.inBattle) {
                                showNotice("Finish your current battle first!")
                            } else {
                                val oppId = if (ch.fromId == playerId) ch.toId else ch.fromId
                                val oppGender = lobby?.players?.firstOrNull { it.playerId == oppId }?.gender ?: 0
                                scope.launch {
                                    OnlineBattleBridge.startMatch(ch, playerId, trainerName, oppGender, use)
                                }
                            }
                        },
                        onForfeitBattle = {
                            scope.launch {
                                OnlineBattleBridge.forfeit(itemUse)
                                refreshAll()
                            }
                        },
                        onDismissBattle = { OnlineBattleBridge.dismiss() },
                        onReportWin = { ch ->
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.battleReport(ch.id, playerId) }.getOrDefault(false)
                                }
                                showNotice(if (ok) "Victory recorded on the Leaderboard!" else "Could not record result")
                                refreshAll()
                            }
                        },
                        m = m,
                        small = small,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )

                    OnlineSubTab.TRADE -> UnifiedTradePane(
                        playerId = playerId,
                        mode = tradeMode,
                        onSelectMode = { tradeMode = it },
                        listings = gtsListings,
                        inbox = inboxItems,
                        shinyOnly = gtsShinyOnly,
                        loading = loading,
                        canPc = canPcNow,
                        onToggleShiny = { gtsShinyOnly = !gtsShinyOnly },
                        onRefresh = { refreshAll() },
                        onDeposit = { openPcPicker(PcPickPurpose.GtsDeposit) },
                        onWonderTrade = { openPcPicker(PcPickPurpose.WonderTrade) },
                        onTradeListing = { l -> openPcPicker(PcPickPurpose.GtsTrade(l)) },
                        onCancelListing = { l ->
                            itemUse?.let { use ->
                                scope.launch {
                                    val claimed = withContext(Dispatchers.IO) {
                                        runCatching { OnlineHubClient.gtsCancel(l.id, playerId) }.getOrNull()
                                    }
                                    if (claimed != null) {
                                        val (converted, _) = CrossGameMon.convertForTarget(claimed.pk4, claimed.sourceGame, myGameId)
                                        val placed = converted?.let { use.placeOnlinePcSuspend(it) }
                                        if (placed != null) com.pokedaisy.app.companion.OnlineTradeBridge.triggerInGameSave(use)
                                        showNotice(
                                            if (placed != null) "Cancelled listing — Pokémon returned to Box ${placed.first + 1}! Auto-saving in-game..."
                                            else "Cancelled listing, but PC Boxes are full!"
                                        )
                                        refreshAll()
                                    } else {
                                        showNotice("Could not cancel GTS listing.")
                                    }
                                }
                            }
                        },
                        onClaimInbox = { item ->
                            itemUse?.let { use ->
                                scope.launch {
                                    val claimed = withContext(Dispatchers.IO) {
                                        runCatching { OnlineHubClient.claimInbox(item.id, playerId) }.getOrNull()
                                    }
                                    if (claimed != null) {
                                        val (converted, decision) = CrossGameMon.convertForTarget(claimed.pk4, claimed.sourceGame, myGameId)
                                        if (converted == null) {
                                            showNotice(decision.blockReason ?: "Could not convert inbox Pokémon.")
                                        } else {
                                            val (_, detail) = deliverOnlineTradeMon(
                                                use = use,
                                                sentPk4 = null,
                                                recvPk4 = converted,
                                                partnerName = item.fromName,
                                                isWifiGts = true,
                                                speciesName = { speciesName(it) },
                                            )
                                            val crossTag = if (claimed.sourceGame != myGameId) " [${HubGameId.shortTag(claimed.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                                            showNotice("Claimed$crossTag ${speciesName(item.species)} from ${item.fromName}. $detail")
                                        }
                                        refreshAll()
                                    } else {
                                        showNotice("Could not claim inbox item.")
                                    }
                                }
                            }
                        },
                        room = activeRoom,
                        codeInput = roomCodeInput,
                        onCodeInputChange = { roomCodeInput = it.uppercase().take(4) },
                        onCreateRoom = {
                            scope.launch {
                                val code = withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.tradeCreate(playerId, trainerName) }.getOrNull()
                                }
                                if (code != null) {
                                    activeRoom = withContext(Dispatchers.IO) {
                                        runCatching { OnlineHubClient.tradeState(code, playerId) }.getOrNull()
                                    }
                                    showNotice("Created Trade Room $code! Share this code with a friend.")
                                } else {
                                    showNotice("Could not create room")
                                }
                            }
                        },
                        onJoinRoom = {
                            if (roomCodeInput.length == 4) {
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) {
                                        runCatching { OnlineHubClient.tradeJoin(roomCodeInput, playerId, trainerName) }.getOrNull()
                                    }
                                    if (r != null) activeRoom = r else showNotice("Room $roomCodeInput not found")
                                }
                            }
                        },
                        onOfferMon = { code -> openPcPicker(PcPickPurpose.RoomOffer(code)) },
                        onConfirmRoom = { code ->
                            scope.launch {
                                val updated = withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.tradeConfirm(code, playerId) }.getOrNull()
                                }
                                if (updated != null) {
                                    activeRoom = updated
                                    if (updated.status != "COMPLETED") showNotice("Confirmed! Waiting on partner to confirm...")
                                } else {
                                    showNotice("Both trainers must offer a Pokémon first.")
                                }
                            }
                        },
                        onLeaveRoom = {
                            activeRoom?.let { r ->
                                scope.launch {
                                    withContext(Dispatchers.IO) { runCatching { OnlineHubClient.tradeCancel(r.code, playerId) } }
                                    activeRoom = null
                                    myRoomOfferSlot = null
                                }
                            }
                        },
                        m = m,
                        small = small,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )

                    OnlineSubTab.BANK -> BankPane(
                        mons = bankMons,
                        myGameId = myGameId,
                        canPcTrade = canPcNow,
                        loading = loading,
                        speciesName = { speciesName(it) },
                        onDeposit = { openPcPicker(PcPickPurpose.BankDeposit) },
                        onOpenLabPicker = { showLabPicker = true },
                        onWithdraw = { mon ->
                            itemUse?.let { use ->
                                scope.launch {
                                    val claimed = withContext(Dispatchers.IO) {
                                        runCatching { OnlineHubClient.bankWithdraw(mon.id, playerId) }.getOrNull()
                                    }
                                    if (claimed != null) {
                                        val (converted, decision) = CrossGameMon.convertForTarget(claimed.pk4, claimed.sourceGame, myGameId)
                                        if (converted == null) {
                                            showNotice(decision.blockReason ?: "Could not convert Pokémon for this game.")
                                        } else {
                                            val (_, detail) = deliverOnlineTradeMon(
                                                use = use,
                                                sentPk4 = null,
                                                recvPk4 = converted,
                                                partnerName = "PF Bank",
                                                isWifiGts = true,
                                                speciesName = { speciesName(it) },
                                            )
                                            val crossTag = if (claimed.sourceGame != myGameId) " [${HubGameId.shortTag(claimed.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                                            showNotice("Withdrew$crossTag ${speciesName(mon.species)} Lv.${mon.level}. $detail")
                                        }
                                        refreshAll()
                                    } else {
                                        showNotice("Could not withdraw from PokeStore.")
                                    }
                                }
                            }
                        },
                        m = m,
                        small = small,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )

                    OnlineSubTab.BOARD -> LeaderboardPane(
                        entries = leaderboard,
                        sort = boardSort,
                        gameFilter = boardGame,
                        onlineOnly = boardOnlineOnly,
                        myPlayerId = playerId,
                        localPlayer = if (snapshot.hasData) {
                            OnlineHubClient.localPlayerFromSnapshot(
                                snapshot,
                                leaderboard.firstOrNull { it.playerId == playerId },
                            )
                        } else null,
                        loading = loading,
                        onOpenGamePicker = { showBoardGamePicker = true },
                        onOpenSortPicker = { showBoardSortPicker = true },
                        onToggleOnlineOnly = { boardOnlineOnly = !boardOnlineOnly },
                        onOpenProfile = { pid ->
                            scope.launch {
                                openProfile = withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.fetchPlayerProfile(pid) }.getOrNull()
                                }
                            }
                        },
                        onCompareWith = { targetPid ->
                            if (targetPid == playerId) {
                                val rival = leaderboard.firstOrNull { it.playerId != playerId }
                                if (rival != null) {
                                    openCompare(playerId, rival.playerId)
                                } else {
                                    showNotice("Need another ranked trainer to compare!")
                                }
                            } else {
                                openCompare(playerId, targetPid)
                            }
                        },
                        onCompareTopTwo = {
                            if (leaderboard.size >= 2) {
                                val first = leaderboard[0]
                                val second = leaderboard[1]
                                openCompare(first.playerId, second.playerId)
                            } else {
                                showNotice("Need at least 2 trainers on the leaderboard to compare.")
                            }
                        },
                        m = m,
                        small = small,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
        }

        // LAB / GEN selector popup (keeps PokeStore focused on Pokémon Bank/Transfer)
        if (showLabPicker) {
            val labOptions = listOf("POKELAB", "POKE GENERATOR")
            OptionSelector(
                title = "LAB & GENERATOR",
                options = labOptions,
                selected = "",
                label = { it },
                m = m,
                enabled = { opt -> opt != "POKELAB" || canPcNow },
                subtitle = { opt ->
                    if (opt == "POKELAB") {
                        if (canPcNow) "Edit IVs, nature, moves & shiny on a PC Box Pokémon"
                        else "Launch HeartGold Reloaded or Boundless Black 2 first"
                    } else {
                        "Create a legal Pokémon into your PC Box or PokeStore"
                    }
                },
                onPick = { picked ->
                    showLabPicker = false
                    if (picked == "POKELAB") openPcPicker(PcPickPurpose.PokeLabPick)
                    else showPokeGenerator = true
                },
                onDismiss = { showLabPicker = false },
            )
        }

        // Leaderboard Game Filter selector popup
        if (showBoardGamePicker) {
            OptionSelector(
                title = "GAME FILTER",
                options = BOARD_GAMES.map { it.first },
                selected = boardGame,
                label = { key -> BOARD_GAMES.firstOrNull { it.first == key }?.second ?: key.uppercase() },
                m = m,
                onPick = { picked ->
                    boardGame = picked
                    showBoardGamePicker = false
                },
                onDismiss = { showBoardGamePicker = false },
            )
        }

        // Leaderboard Sort selector popup
        if (showBoardSortPicker) {
            OptionSelector(
                title = "SORT BY",
                options = LEADERBOARD_SORTS.map { it.first },
                selected = boardSort,
                label = { key -> LEADERBOARD_SORTS.firstOrNull { it.first == key }?.second ?: key.uppercase() },
                m = m,
                onPick = { picked ->
                    boardSort = picked
                    showBoardSortPicker = false
                },
                onDismiss = { showBoardSortPicker = false },
            )
        }
    }
}

@Composable
private fun BankPane(
    mons: List<HubBankMon>,
    myGameId: String,
    canPcTrade: Boolean,
    loading: Boolean,
    speciesName: (Int) -> String,
    onDeposit: () -> Unit,
    onOpenLabPicker: () -> Unit,
    onWithdraw: (HubBankMon) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(
            modifier = Modifier.fillMaxSize().padding(u * 4),
            verticalArrangement = Arrangement.spacedBy(u * 3),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(
                    "POKESTORE (${mons.size})",
                    OptionColors.value,
                    OptionColors.valueShadow,
                    small,
                    Modifier.weight(1f),
                )
                OptionButton(
                    label = if (canPcTrade) "DEPOSIT" else "NO PC",
                    m = small,
                    emphasis = canPcTrade,
                    enabled = canPcTrade,
                    sidePadding = 5,
                    verticalPadding = 3,
                    modifier = Modifier.focusLanding("bank-pane", take = true),
                    onClick = onDeposit,
                )
                OptionButton(
                    label = "LAB / GEN",
                    m = small,
                    sidePadding = 5,
                    verticalPadding = 3,
                    onClick = onOpenLabPicker,
                )
            }
            when {
                loading && mons.isEmpty() -> GbaText("Loading PokeStore...", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 3))
                mons.isEmpty() -> GbaText(
                    "Your PokeStore is empty. Tap DEPOSIT to store Pokémon from PC Boxes and transfer between HG Reloaded & Boundless Black 2.",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    Modifier.padding(u * 3),
                    maxLines = 3,
                )
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    itemsIndexed(mons, key = { _, it -> it.id }) { idx, mon ->
                        val name = mon.nickname.ifBlank { speciesName(mon.species) }
                        val shinyTag = if (mon.shiny) " ★" else ""
                        val originTag = HubGameId.shortTag(mon.sourceGame)
                        val crossTag = if (mon.sourceGame != myGameId) " → ${HubGameId.shortTag(myGameId)}" else ""
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .rowBand(idx % 2 == 1)
                                .focusRow()
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(horizontal = u * 3, vertical = u * 2.5f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                GbaText("$name$shinyTag  Lv.${mon.level}", OptionColors.label, OptionColors.labelShadow, small, maxLines = 1)
                                val legalTag = if (mon.legalStatus == "LEGAL" || mon.legalStatus == "FLAGGED") " · ${mon.legalStatus}" else ""
                                GbaText("[$originTag$crossTag]$legalTag", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                            }
                            OptionButton(
                                label = "WITHDRAW",
                                m = small,
                                emphasis = canPcTrade,
                                enabled = canPcTrade,
                                sidePadding = 5,
                                verticalPadding = 2,
                                onClick = { onWithdraw(mon) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LobbyPane(
    playerId: String,
    trainerName: String,
    myStatus: String,
    lobby: HubLobbyState?,
    lobbyView: LobbyView,
    onSelectLobbyView: (LobbyView) -> Unit,
    showOverworldCoop: Boolean,
    canNativeBattle: Boolean,
    owJoined: Boolean,
    owNearbyCount: Int,
    owLastNotice: String?,
    selectedSpriteLabel: String,
    coopExpanded: Boolean,
    onToggleCoopExpanded: () -> Unit,
    onToggleOverworldCoop: () -> Unit,
    onOpenSprites: (() -> Unit)?,
    battleState: com.pokedaisy.app.companion.OnlineBattleUiState,
    battleFormat: String,
    battleLevelRule: String,
    onCycleFormat: () -> Unit,
    onCycleLevelRule: () -> Unit,
    chatInput: String,
    onChatInputChange: (String) -> Unit,
    onStatusCycle: () -> Unit,
    onSendChat: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onChallenge: (HubPlayer) -> Unit,
    onRespondChallenge: (HubBattleChallenge, Boolean) -> Unit,
    onStartBattle: (HubBattleChallenge) -> Unit,
    onForfeitBattle: () -> Unit,
    onDismissBattle: () -> Unit,
    onReportWin: (HubBattleChallenge) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val shortScreen = LocalShortCompanion.current
    val players = lobby?.players.orEmpty()
    val chat = lobby?.chat.orEmpty()

    OptionListWindow(m, modifier) {
        Column(Modifier.fillMaxSize().padding(u * 4)) {
            // Compact collapsible Overworld Co-op MP strip for DS games
            if (showOverworldCoop) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(PixelRoundedShape(u * 2))
                        .background(if (owJoined) OptionColors.rowSelected else OptionColors.well)
                        .padding(horizontal = u * 3, vertical = u * 2),
                    verticalArrangement = Arrangement.spacedBy(u * 1.5f),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(u * 2),
                    ) {
                        Box(
                            Modifier
                                .size(u * 4)
                                .clip(CircleShape)
                                .background(if (owJoined) OptionColors.success else OptionColors.muted),
                        )
                        GbaText(
                            if (owJoined) "OVERWORLD MP · LIVE ($owNearbyCount NEARBY)" else "OVERWORLD MP · OFF",
                            if (owJoined) OptionColors.success else OptionColors.label,
                            OptionColors.labelShadow,
                            small,
                            Modifier.weight(1f),
                            maxLines = 1,
                        )
                        OptionButton(
                            label = if (owJoined) "LEAVE" else "JOIN",
                            m = small,
                            emphasis = canNativeBattle && !owJoined,
                            enabled = canNativeBattle,
                            sidePadding = 4,
                            verticalPadding = 2,
                            onClick = onToggleOverworldCoop,
                        )
                        OptionButton(
                            label = if (coopExpanded) "▴" else "▾",
                            m = small,
                            sidePadding = 4,
                            verticalPadding = 2,
                            onClick = onToggleCoopExpanded,
                        )
                    }
                    if (coopExpanded) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(u * 2),
                        ) {
                            GbaText(
                                "Sprite: $selectedSpriteLabel · Auto-saves safely on join/leave/disconnect.",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                                Modifier.weight(1f),
                                maxLines = 2,
                            )
                            if (onOpenSprites != null) {
                                OptionButton("SPRITES", small, sidePadding = 4, verticalPadding = 2, onClick = onOpenSprites)
                            }
                        }
                        if (!owJoined && !owLastNotice.isNullOrBlank()) {
                            GbaText(owLastNotice, OptionColors.value, OptionColors.valueShadow, small, maxLines = 2)
                        }
                    }
                }
                Spacer(Modifier.height(u * 2))
            }

            // Status + Battle Rule strip
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u * 2),
            ) {
                GbaText("$trainerName · $myStatus", OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 1)
                OptionButton(battleFormat, small, sidePadding = 4, verticalPadding = 2, onClick = onCycleFormat)
                OptionButton(battleLevelRule, small, sidePadding = 4, verticalPadding = 2, onClick = onCycleLevelRule)
                OptionButton("ST: $myStatus", small, sidePadding = 4, verticalPadding = 2, onClick = onStatusCycle)
            }
            Spacer(Modifier.height(u * 2))

            // Active PokeFlower Battle Room Card
            if (battleState.phase != OnlineBattlePhase.IDLE) {
                val accent = when (battleState.phase) {
                    OnlineBattlePhase.FINISHED -> OptionColors.success
                    OnlineBattlePhase.ERROR -> OptionColors.value
                    else -> OptionColors.value
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(PixelRoundedShape(u * 2))
                        .background(OptionColors.rowSelected)
                        .padding(u * 3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        GbaText(
                            "BATTLE ROOM: vs ${battleState.opponentName.ifBlank { "Rival" }}",
                            accent,
                            OptionColors.labelShadow,
                            small,
                        )
                        GbaText(
                            "${battleState.format} · ${battleState.levelRule} · ${battleState.statusText}",
                            OptionColors.label,
                            OptionColors.labelShadow,
                            small,
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(u * 2))
                    if (battleState.phase == OnlineBattlePhase.FINISHED || battleState.phase == OnlineBattlePhase.ERROR) {
                        OptionButton("DISMISS", small, emphasis = true, sidePadding = 4, verticalPadding = 2, onClick = onDismissBattle)
                    } else {
                        OptionButton("FORFEIT", small, sidePadding = 4, verticalPadding = 2, onClick = onForfeitBattle)
                    }
                }
                Spacer(Modifier.height(u * 2))
            }

            // Pending / Accepted Battle Challenges
            val challenges = lobby?.challenges.orEmpty()
            if (challenges.isNotEmpty()) {
                challenges.forEach { ch ->
                    val incoming = ch.toId == playerId
                    val isRoomRunning = battleState.phase != OnlineBattlePhase.IDLE && battleState.challengeId == ch.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(PixelRoundedShape(u * 2))
                            .background(OptionColors.rowSelected)
                            .padding(u * 3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            val title = if (ch.status == "ACCEPTED") {
                                "MATCH READY: ${ch.fromName} vs ${ch.toName}"
                            } else if (incoming) {
                                "${ch.fromName} CHALLENGED YOU!"
                            } else {
                                "WAITING ON ${ch.toName}..."
                            }
                            GbaText(title, OptionColors.value, OptionColors.valueShadow, small)
                            GbaText(
                                "${ch.format} · ${ch.levelRule} · Online or Basement Club",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                            )
                        }
                        if (ch.status == "PENDING" && incoming) {
                            OptionButton("ACCEPT", small, emphasis = true, sidePadding = 4, verticalPadding = 2, onClick = { onRespondChallenge(ch, true) })
                            Spacer(Modifier.width(u * 2))
                            OptionButton("NO", small, sidePadding = 4, verticalPadding = 2, onClick = { onRespondChallenge(ch, false) })
                        } else if (ch.status == "ACCEPTED" && !isRoomRunning) {
                            if (canNativeBattle) {
                                OptionButton("START", small, emphasis = true, sidePadding = 4, verticalPadding = 2, onClick = { onStartBattle(ch) })
                                Spacer(Modifier.width(u * 2))
                            }
                            OptionButton("WIN", small, emphasis = !canNativeBattle, sidePadding = 4, verticalPadding = 2, onClick = { onReportWin(ch) })
                        }
                    }
                    Spacer(Modifier.height(u * 2))
                }
            }

            // On short/handheld screens (640x480), toggle cleanly between TRAINERS and CHAT instead of squishing two tiny lists
            if (shortScreen) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                    OptionButton(
                        label = "TRAINERS (${players.size})",
                        m = small,
                        emphasis = lobbyView == LobbyView.TRAINERS,
                        sidePadding = 4,
                        verticalPadding = 2,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectLobbyView(LobbyView.TRAINERS) },
                    )
                    OptionButton(
                        label = "CHAT (${chat.size})",
                        m = small,
                        emphasis = lobbyView == LobbyView.CHAT,
                        sidePadding = 4,
                        verticalPadding = 2,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectLobbyView(LobbyView.CHAT) },
                    )
                }
                Spacer(Modifier.height(u * 2))
            }

            if (!shortScreen || lobbyView == LobbyView.TRAINERS) {
                if (!shortScreen) {
                    GbaText("ONLINE TRAINERS (${players.size})", OptionColors.muted, OptionColors.mutedShadow, small)
                    Spacer(Modifier.height(u * 1.5f))
                }
                LazyColumn(Modifier.fillMaxWidth().weight(if (shortScreen) 1f else 0.48f)) {
                    if (players.isEmpty()) {
                        item {
                            GbaText("No other trainers online right now.", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 3))
                        }
                    } else {
                        itemsIndexed(players, key = { _, it -> it.playerId }) { idx, p ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .rowBand(idx % 2 == 1)
                                    .focusRow()
                                    .soundClickable { onOpenProfile(p.playerId) }
                                    .menuFocusAction(true) { onOpenProfile(p.playerId) }
                                    .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                    .padding(vertical = u * 2, horizontal = u * 2),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(u * 4).clip(CircleShape).background(OptionColors.success))
                                Spacer(Modifier.width(u * 3))
                                Column(Modifier.weight(1f)) {
                                    GbaText("${p.trainerName} [${HubGameId.shortTag(p.gameId)}] · ${p.badgeCount}/16", OptionColors.label, OptionColors.labelShadow, small, maxLines = 1)
                                    val sub = buildString {
                                        if (p.currentLocation.isNotBlank()) append(p.currentLocation)
                                        if (p.battleWins + p.battleLosses > 0) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${p.battleWins}W-${p.battleLosses}L")
                                        }
                                        if (p.status != "ONLINE") {
                                            if (isNotEmpty()) append(" · ")
                                            append(p.status)
                                        }
                                    }
                                    if (sub.isNotEmpty()) GbaText(sub, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                                }
                                if (p.playerId != playerId) {
                                    OptionButton("BATTLE", small, sidePadding = 4, verticalPadding = 2, onClick = { onChallenge(p) })
                                }
                            }
                        }
                    }
                }
            }

            if (!shortScreen || lobbyView == LobbyView.CHAT) {
                if (!shortScreen) {
                    Spacer(Modifier.height(u * 3))
                    GbaText("GLOBAL CHAT", OptionColors.muted, OptionColors.mutedShadow, small)
                    Spacer(Modifier.height(u * 1.5f))
                }
                LazyColumn(Modifier.fillMaxWidth().weight(if (shortScreen) 1f else 0.52f)) {
                    if (chat.isEmpty()) {
                        item {
                            GbaText("Say hi to the server!", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 2))
                        }
                    } else {
                        items(chat, key = { it.id }) { msg ->
                            Row(Modifier.fillMaxWidth().padding(vertical = u)) {
                                GbaText("[${msg.badgeCount}] ${msg.trainerName}: ", OptionColors.value, OptionColors.valueShadow, small)
                                GbaText(msg.message, OptionColors.label, OptionColors.labelShadow, small, Modifier.weight(1f), maxLines = 2)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(u * 2))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                    QUICK_CHATS.forEach { preset ->
                        OptionButton(preset, small, sidePadding = 3, verticalPadding = 2, modifier = Modifier.weight(1f), onClick = { onSendChat(preset) })
                    }
                }
                Spacer(Modifier.height(u * 2))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OptionTextField(
                        value = chatInput,
                        onValueChange = { onChatInputChange(it.take(120)) },
                        m = small,
                        placeholder = "Type message...",
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(u * 2))
                    OptionButton("SEND", small, emphasis = true, sidePadding = 5, verticalPadding = 3, onClick = { onSendChat(chatInput) })
                }
            }
        }
    }
}

@Composable
private fun UnifiedTradePane(
    playerId: String,
    mode: TradeMode,
    onSelectMode: (TradeMode) -> Unit,
    listings: List<HubGtsListing>,
    inbox: List<HubInboxItem>,
    shinyOnly: Boolean,
    loading: Boolean,
    canPc: Boolean,
    onToggleShiny: () -> Unit,
    onRefresh: () -> Unit,
    onDeposit: () -> Unit,
    onWonderTrade: () -> Unit,
    onTradeListing: (HubGtsListing) -> Unit,
    onCancelListing: (HubGtsListing) -> Unit,
    onClaimInbox: (HubInboxItem) -> Unit,
    room: HubTradeRoom?,
    codeInput: String,
    onCodeInputChange: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: () -> Unit,
    onOfferMon: (String) -> Unit,
    onConfirmRoom: (String) -> Unit,
    onLeaveRoom: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(Modifier.fillMaxSize().padding(u * 4)) {
            // Crisp 3-way segmented mode bar (GTS | ROOM | INBOX) + single SYNC button
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                OptionButton(
                    label = "GTS",
                    m = small,
                    emphasis = mode == TradeMode.GTS,
                    sidePadding = 4,
                    verticalPadding = 2,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMode(TradeMode.GTS) },
                )
                OptionButton(
                    label = if (room != null) "ROOM ●" else "ROOM",
                    m = small,
                    emphasis = mode == TradeMode.ROOM,
                    sidePadding = 4,
                    verticalPadding = 2,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMode(TradeMode.ROOM) },
                )
                OptionButton(
                    label = if (inbox.isNotEmpty()) "INBOX (${inbox.size})" else "INBOX",
                    m = small,
                    emphasis = mode == TradeMode.INBOX || (mode != TradeMode.INBOX && inbox.isNotEmpty()),
                    sidePadding = 4,
                    verticalPadding = 2,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectMode(TradeMode.INBOX) },
                )
                OptionButton(
                    label = if (loading) "..." else "SYNC",
                    m = small,
                    sidePadding = 4,
                    verticalPadding = 2,
                    onClick = onRefresh,
                )
            }
            Spacer(Modifier.height(u * 2.5f))

            when (mode) {
                TradeMode.GTS -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2), verticalAlignment = Alignment.CenterVertically) {
                        OptionButton(
                            label = if (shinyOnly) "SHINY ★" else "ALL",
                            m = small,
                            emphasis = shinyOnly,
                            sidePadding = 4,
                            verticalPadding = 2,
                            modifier = Modifier.weight(1f),
                            onClick = onToggleShiny,
                        )
                        if (canPc) {
                            OptionButton("DEPOSIT", small, emphasis = true, sidePadding = 4, verticalPadding = 2, modifier = Modifier.weight(1f), onClick = onDeposit)
                            OptionButton("WONDER", small, sidePadding = 4, verticalPadding = 2, modifier = Modifier.weight(1f), onClick = onWonderTrade)
                        }
                    }
                    Spacer(Modifier.height(u * 2))
                    if (listings.isEmpty() && !loading) {
                        GbaText(
                            "No open GTS listings right now. Tap DEPOSIT to list a PC Box Pokémon or WONDER for Wonder Trade!",
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                            Modifier.padding(u * 4),
                            maxLines = 3,
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            itemsIndexed(listings, key = { _, it -> it.id }) { idx, l ->
                                val sp = l.nickname.ifBlank { speciesName(l.species) }
                                val star = if (l.shiny) " ★" else ""
                                val want = if (l.wantSpecies > 0) "${speciesName(l.wantSpecies)} Lv.${l.wantMinLevel}-${l.wantMaxLevel}" else "Any Pokémon"
                                val isMine = l.sellerId == playerId
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .rowBand(idx % 2 == 1)
                                        .focusRow()
                                        .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                        .padding(vertical = u * 2.5f, horizontal = u * 2),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        GbaText("$sp$star  Lv.${l.level} [${HubGameId.shortTag(l.sourceGame)}] · ${l.sellerName}", OptionColors.label, OptionColors.labelShadow, small, maxLines = 1)
                                        GbaText("Wants: $want", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                                        if (l.note.isNotBlank()) {
                                            GbaText("\"${l.note}\"", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                                        }
                                    }
                                    if (canPc) {
                                        if (isMine) {
                                            OptionButton("CANCEL", small, sidePadding = 4, verticalPadding = 2, onClick = { onCancelListing(l) })
                                        } else {
                                            OptionButton("TRADE", small, emphasis = true, sidePadding = 4, verticalPadding = 2, onClick = { onTradeListing(l) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                TradeMode.ROOM -> {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(u * 2),
                        verticalArrangement = Arrangement.spacedBy(u * 3),
                    ) {
                        if (room == null) {
                            GbaText("DIRECT LINK TRADE ROOM", OptionColors.value, OptionColors.valueShadow, m)
                            GbaText(
                                "Create a 4-letter room code to trade directly with a friend from anywhere in the overworld.",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                                maxLines = 3,
                            )
                            OptionButton("CREATE ROOM", m, emphasis = true, onClick = onCreateRoom)
                            Spacer(Modifier.height(u * 2))
                            GbaText("OR JOIN WITH CODE:", OptionColors.muted, OptionColors.mutedShadow, small)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                OptionTextField(
                                    value = codeInput,
                                    onValueChange = onCodeInputChange,
                                    m = small,
                                    placeholder = "4-LETTER CODE",
                                    code = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(u * 3))
                                OptionButton("JOIN", small, emphasis = codeInput.length == 4, onClick = onJoinRoom)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                GbaText("ROOM ${room.code} · ${room.status}", OptionColors.value, OptionColors.valueShadow, m)
                                OptionButton("LEAVE", small, sidePadding = 4, verticalPadding = 2, onClick = onLeaveRoom)
                            }
                            GbaText("HOST: ${room.hostName}${if (room.hostId == playerId) " (YOU)" else ""}", OptionColors.label, OptionColors.labelShadow, small)
                            GbaText(
                                "OFFER: ${room.hostOffer?.let { "${it.name} Lv.${it.level}" } ?: "None yet"}${if (room.hostConfirmed) " [READY]" else ""}",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                            )
                            Spacer(Modifier.height(u * 2))
                            GbaText("GUEST: ${room.guestName ?: "Waiting for partner..."}${if (room.guestId == playerId) " (YOU)" else ""}", OptionColors.label, OptionColors.labelShadow, small)
                            GbaText(
                                "OFFER: ${room.guestOffer?.let { "${it.name} Lv.${it.level}" } ?: "None yet"}${if (room.guestConfirmed) " [READY]" else ""}",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                            )
                            if (room.status == "WAITING" || room.status == "OPEN") {
                                Spacer(Modifier.height(u * 2))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 3)) {
                                    OptionButton("OFFER MON", small, modifier = Modifier.weight(1f), onClick = { onOfferMon(room.code) })
                                    if (room.hostOffer != null && room.guestOffer != null) {
                                        OptionButton("CONFIRM TRADE", small, emphasis = true, modifier = Modifier.weight(1f), onClick = { onConfirmRoom(room.code) })
                                    }
                                }
                            }
                        }
                    }
                }

                TradeMode.INBOX -> {
                    if (inbox.isEmpty()) {
                        GbaText("No Pokémon waiting in your trade inbox.", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 4))
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            itemsIndexed(inbox, key = { _, it -> it.id }) { idx, item ->
                                val sp = item.nickname.ifBlank { speciesName(item.species) }
                                val star = if (item.shiny) " ★" else ""
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .rowBand(idx % 2 == 1)
                                        .focusRow()
                                        .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                        .padding(vertical = u * 2.5f, horizontal = u * 2),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        GbaText("$sp$star  Lv.${item.level}  [${HubGameId.shortTag(item.sourceGame)}]", OptionColors.label, OptionColors.labelShadow, small, maxLines = 1)
                                        GbaText("${item.source} from ${item.fromName}", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                                    }
                                    if (canPc) {
                                        OptionButton("CLAIM", small, emphasis = true, sidePadding = 5, verticalPadding = 2, onClick = { onClaimInbox(item) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaderboardPane(
    entries: List<HubPlayer>,
    sort: String,
    gameFilter: String,
    onlineOnly: Boolean,
    myPlayerId: String,
    localPlayer: HubPlayer?,
    loading: Boolean,
    onOpenGamePicker: () -> Unit,
    onOpenSortPicker: () -> Unit,
    onToggleOnlineOnly: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onCompareWith: (String) -> Unit,
    onCompareTopTwo: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val filteredEntries = remember(entries, onlineOnly, sort) {
        val base = if (onlineOnly) entries.filter { it.online } else entries
        val sorted = when (sort) {
            "wins" -> base.sortedWith(compareByDescending<HubPlayer> { it.battleWins }.thenByDescending { it.badgeCount }.thenByDescending { it.pokedexCaught })
            "e4" -> base.sortedWith(compareByDescending<HubPlayer> { it.e4Clears }.thenBy { if (it.e4BestMoves > 0) it.e4BestMoves else Int.MAX_VALUE }.thenByDescending { it.badgeCount })
            "dex" -> base.sortedWith(compareByDescending<HubPlayer> { it.pokedexCaught }.thenByDescending { it.pokedexSeen }.thenByDescending { it.badgeCount })
            "playtime" -> base.sortedWith(compareByDescending<HubPlayer> { it.playMinutes }.thenByDescending { it.badgeCount })
            "trades" -> base.sortedWith(compareByDescending<HubPlayer> { it.tradesCompleted }.thenByDescending { it.badgeCount })
            else -> base.sortedWith(compareByDescending<HubPlayer> { it.badgeCount }.thenByDescending { it.e4Clears }.thenByDescending { it.pokedexCaught })
        }
        sorted.mapIndexed { idx, p ->
            if (p.rank > 0 && !onlineOnly) p else p.copy(rank = idx + 1)
        }
    }
    val selfEntry = remember(entries, myPlayerId, localPlayer) {
        entries.firstOrNull { it.playerId == myPlayerId } ?: localPlayer
    }
    val gameLabel = BOARD_GAMES.firstOrNull { it.first == gameFilter }?.second ?: gameFilter.uppercase()
    val sortLabel = LEADERBOARD_SORTS.firstOrNull { it.first == sort }?.second ?: sort.uppercase()

    OptionListWindow(m, modifier) {
        Column(
            Modifier.fillMaxSize().padding(u * 3),
            verticalArrangement = Arrangement.spacedBy(u * 2),
        ) {
            // ONE single compact filter bar: [Game ▾] [Sort ▾] [Online ●] [VS]
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                OptionButton(
                    label = "$gameLabel ▾",
                    m = small,
                    sidePadding = 4,
                    verticalPadding = 2,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenGamePicker,
                )
                OptionButton(
                    label = "$sortLabel ▾",
                    m = small,
                    sidePadding = 4,
                    verticalPadding = 2,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenSortPicker,
                )
                OptionButton(
                    label = if (onlineOnly) "ONLINE ●" else "ONLINE",
                    m = small,
                    emphasis = onlineOnly,
                    sidePadding = 4,
                    verticalPadding = 2,
                    onClick = onToggleOnlineOnly,
                )
                if (entries.size >= 2) {
                    OptionButton(
                        label = "VS",
                        m = small,
                        sidePadding = 4,
                        verticalPadding = 2,
                        onClick = onCompareTopTwo,
                    )
                }
            }

            if (selfEntry != null) {
                val rankText = if (selfEntry.rank > 0) "#${selfEntry.rank}" else "UNRANKED"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(PixelRoundedShape(u * 2))
                        .background(OptionColors.well)
                        .padding(horizontal = u * 3, vertical = u * 1.5f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u * 2),
                ) {
                    GbaText(
                        "YOU: $rankText · ${selfEntry.badgeCount}/16 Bdg · ${selfEntry.battleWins}W · Dex ${selfEntry.pokedexCaught}",
                        OptionColors.value,
                        OptionColors.valueShadow,
                        small,
                        Modifier.weight(1f),
                        maxLines = 1,
                    )
                    OptionButton("MY CARD", small, sidePadding = 4, verticalPadding = 2, onClick = { onOpenProfile(myPlayerId) })
                }
            }

            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (filteredEntries.isEmpty()) {
                    item(key = "empty") {
                        GbaText(
                            when {
                                loading -> "Loading leaderboard..."
                                onlineOnly -> "No trainers currently online in this view."
                                else -> "No trainers ranked yet. Sync your save to claim #1!"
                            },
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                            Modifier.padding(u * 4),
                        )
                    }
                } else {
                    itemsIndexed(filteredEntries, key = { _, it -> it.playerId }) { idx, e ->
                        val isMe = e.playerId == myPlayerId
                        val rankColor = when (e.rank) {
                            1 -> OptionColors.favorite
                            2, 3 -> OptionColors.value
                            else -> OptionColors.muted
                        }
                        val rankShadow = when (e.rank) {
                            1 -> OptionColors.labelShadow
                            2, 3 -> OptionColors.valueShadow
                            else -> OptionColors.mutedShadow
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .rowBand(idx % 2 == 1 && !isMe)
                                .focusRow(selected = isMe)
                                .soundClickable { onOpenProfile(e.playerId) }
                                .menuFocusAction(true) { onOpenProfile(e.playerId) }
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 2.5f, horizontal = u * 2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.width(u * 24),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                GbaText("#${e.rank}", rankColor, rankShadow, small, maxLines = 1)
                            }
                            if (e.online) {
                                Box(Modifier.size(u * 4).clip(CircleShape).background(OptionColors.success))
                                Spacer(Modifier.width(u * 2))
                            }
                            Column(Modifier.weight(1f)) {
                                val gTag = if (gameFilter == "all") " [${HubGameId.shortTag(e.gameId)}]" else ""
                                GbaText(
                                    "${e.trainerName}$gTag${if (isMe) " (YOU)" else ""}",
                                    if (isMe) OptionColors.value else OptionColors.label,
                                    if (isMe) OptionColors.valueShadow else OptionColors.labelShadow,
                                    small,
                                    maxLines = 1,
                                )
                                val e4Tag = if (e.e4Clears > 0) " · E4 ${e.e4Clears}x" else ""
                                val dexTag = if (e.pokedexSeen > e.pokedexCaught) "${e.pokedexCaught}/${e.pokedexSeen}" else "${e.pokedexCaught}"
                                GbaText(
                                    "Bdg ${e.badgeCount}/16 · ${e.battleWins}W-${e.battleLosses}L$e4Tag · Dex $dexTag · ${formatPlaytimeCompact(e.playMinutes)}",
                                    OptionColors.muted,
                                    OptionColors.mutedShadow,
                                    small,
                                    maxLines = 1,
                                )
                            }
                            Spacer(Modifier.width(u * 1.5f))
                            val metric = when (sort) {
                                "wins" -> "${e.battleWins}W"
                                "e4" -> if (e.e4BestMoves > 0) "${e.e4Clears}x/${e.e4BestMoves}m" else "${e.e4Clears}x"
                                "dex" -> "${e.pokedexCaught}"
                                "playtime" -> "${e.playMinutes / 60}h"
                                "trades" -> "${e.tradesCompleted}T"
                                else -> "${e.badgeCount}/16"
                            }
                            GbaText(metric, OptionColors.value, OptionColors.valueShadow, small, maxLines = 1)
                            if (!isMe) {
                                Spacer(Modifier.width(u * 2))
                                OptionButton("VS", small, sidePadding = 4, verticalPadding = 2, onClick = { onCompareWith(e.playerId) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainerProfileView(
    profile: HubPlayerProfile,
    myPlayerId: String,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onBack: () -> Unit,
    onEditCard: (HubPlayer) -> Unit,
    onCompare: (() -> Unit)? = null,
    onChallenge: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val trainers = remember(profile) {
        profile.linkedTrainers.ifEmpty { listOf(profile) }
    }
    var selectedIdx by remember(profile) { mutableStateOf(0) }
    val active = trainers.getOrElse(selectedIdx) { profile }
    val p = active.player
    val isMyAccount = p.playerId == myPlayerId || (p.accountId.isNotBlank() && p.accountId == OnlineHubClient.accountId)
    val badgeDefs = remember(p.gameId) { badgeDefsForGame(p.gameId) }
    val clearByBadge = remember(active.gymClears) { active.gymClears.associateBy { it.badgeIndex } }

    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(
            title = "${p.trainerName.uppercase()} [${HubGameId.shortTag(p.gameId)}]",
            m = m,
            trailing = "${p.badgeCount}/${badgeDefs.size} BADGES",
        )
        Spacer(Modifier.height(u * 3))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
            OptionButton("BACK", small, onClick = onBack)
            if (isMyAccount) {
                OptionButton("EDIT CARD", small, emphasis = true, onClick = { onEditCard(p) })
            } else {
                if (onCompare != null) {
                    OptionButton("COMPARE VS ME", small, emphasis = true, onClick = onCompare)
                }
                if (onChallenge != null) {
                    OptionButton("CHALLENGE", small, onClick = onChallenge)
                }
            }
        }
        if (trainers.size > 1) {
            Spacer(Modifier.height(u * 3))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                trainers.forEachIndexed { idx, t ->
                    val tp = t.player
                    OptionButton(
                        label = "${HubGameId.shortTag(tp.gameId)}: ${tp.trainerName}",
                        m = small,
                        emphasis = idx == selectedIdx,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedIdx = idx },
                    )
                }
            }
        }
        Spacer(Modifier.height(u * 3))

        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            val profileScroll = rememberScrollState()
            val profileScope = rememberCoroutineScope()
            val cardInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val cardFocused by cardInteraction.collectIsFocusedAsState()
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(profileScroll)
                    .padding(u * 4),
                verticalArrangement = Arrangement.spacedBy(u * 4),
            ) {
                // Visual PokeCharms-style Trainer Card (focusable so D-pad UP/DOWN scrolls the profile)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .gbaFocusRing(cardFocused, PixelRoundedShape(u * 3))
                        .onPreviewKeyEvent { e ->
                            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                androidx.compose.ui.input.key.Key.DirectionDown -> {
                                    if (profileScroll.canScrollForward) {
                                        profileScope.launch { profileScroll.animateScrollTo((profileScroll.value + 160).coerceAtMost(profileScroll.maxValue)) }
                                        true
                                    } else false
                                }
                                androidx.compose.ui.input.key.Key.DirectionUp -> {
                                    if (profileScroll.canScrollBackward) {
                                        profileScope.launch { profileScroll.animateScrollTo((profileScroll.value - 160).coerceAtLeast(0)) }
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        }
                        .focusable(interactionSource = cardInteraction),
                ) {
                    PokeCharmsTrainerCard(player = p, m = m, small = small)
                }

                if (p.currentLocation.isNotBlank()) {
                    GbaText("CURRENT LOCATION: ${p.currentLocation}", OptionColors.muted, OptionColors.mutedShadow, small)
                }

                // Teams Used to Win Gyms
                GbaText("TEAMS USED TO WIN GYMS", OptionColors.value, OptionColors.valueShadow, small)
                if (active.gymClears.isEmpty()) {
                    GbaText(
                        "Gym clear teams are automatically recorded as badges are earned while playing in PokeFlower!",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = 3,
                    )
                } else {
                    badgeDefs.forEach { b ->
                        val clear = clearByBadge[b.index] ?: return@forEach
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 2),
                        ) {
                            GbaText(
                                "${b.name} Badge — ${b.leader} (${b.region})",
                                OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                            )
                            TeamSummaryRow(clear.team, small, u)
                        }
                    }
                }

                // Hall of Fame — Elite 4 Rematches & Moves Used
                val e4Summary = if (p.e4Clears > 0) {
                    "HALL OF FAME — ${p.e4Clears} CLEAR${if (p.e4Clears == 1) "" else "S"}" +
                        if (p.e4BestMoves > 0) " · BEST ${p.e4BestMoves} MOVES" else ""
                } else {
                    "HALL OF FAME — ELITE 4 CLEARS"
                }
                GbaText(e4Summary, OptionColors.value, OptionColors.valueShadow, small)
                if (active.elite4Clears.isEmpty()) {
                    GbaText(
                        "Elite 4 winning teams, rematch count, and moves used are recorded automatically in the Hall of Fame!",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = 3,
                    )
                } else {
                    active.elite4Clears.forEach { run ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 2),
                        ) {
                            GbaText(
                                "Hall of Fame #${run.clearNumber} — ${run.movesUsed} Moves Used (Avg Lv.${run.avgLevel})",
                                OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                            )
                            TeamSummaryRow(run.team, small, u)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamSummaryRow(team: List<HubMonSummary>, small: GbaTextMetrics, u: androidx.compose.ui.unit.Dp) {
    val line = team.joinToString(" · ") { mon ->
        val star = if (mon.shiny) "★" else ""
        "${mon.name}$star Lv.${mon.level}"
    }
    GbaText(line, OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(top = u), maxLines = 3)
}

@Composable
private fun PcBoxPickerView(
    title: String,
    slots: List<Gen4PcSlot>,
    loading: Boolean,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onPick: (Gen4PcSlot) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(title = title, m = m, trailing = "${slots.size} IN PC")
        Spacer(Modifier.height(u * 3))
        OptionButton(
            "BACK",
            small,
            modifier = if (slots.isEmpty()) Modifier.focusLanding("pcpicker-empty", take = true) else Modifier,
            onClick = onBack,
        )
        Spacer(Modifier.height(u * 3))
        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            if (loading) {
                GbaText("Reading PC Boxes...", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 6))
            } else if (slots.isEmpty()) {
                GbaText(
                    "No Pokémon found in your PC Boxes. Deposit a Pokémon into your PC first!",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    Modifier.padding(u * 6),
                    maxLines = 3,
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(u * 4)) {
                    items(slots.size, key = { idx -> val it = slots[idx]; "${it.box}_${it.slot}_${it.personality}" }) { idx ->
                        val mon = slots[idx]
                        val name = mon.nickname.ifBlank { speciesName(mon.species) }
                        val star = if (mon.shiny) " ★" else ""
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .then(if (idx == 0) Modifier.focusLanding("pcpicker-list", take = true) else Modifier)
                                .focusRow()
                                .soundClickable { onPick(mon) }
                                .menuFocusAction(true) { onPick(mon) }
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 3, horizontal = u * 2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                GbaText("$name$star  Lv.${mon.level}", OptionColors.label, OptionColors.labelShadow, small)
                                GbaText("Box ${mon.box + 1} · Slot ${mon.slot + 1}", OptionColors.muted, OptionColors.mutedShadow, small)
                            }
                            GbaText("PICK ▶", OptionColors.value, OptionColors.valueShadow, small)
                        }
                    }
                }
            }
        }
    }
}
