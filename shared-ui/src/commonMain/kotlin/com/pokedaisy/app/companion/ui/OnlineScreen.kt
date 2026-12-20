package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing
import com.pokedaisy.app.companion.HGSS_BADGE_DEFS
import com.pokedaisy.app.companion.HubBankMon
import com.pokedaisy.app.companion.HubBattleChallenge
import com.pokedaisy.app.companion.HubChatMessage
import com.pokedaisy.app.companion.HubGtsListing
import com.pokedaisy.app.companion.HubHealth
import com.pokedaisy.app.companion.HubInboxItem
import com.pokedaisy.app.companion.HubLobbyState
import com.pokedaisy.app.companion.HubMonSummary
import com.pokedaisy.app.companion.HubPlayer
import com.pokedaisy.app.companion.HubPlayerProfile
import com.pokedaisy.app.companion.HubTradeRoom
import com.pokedaisy.app.companion.ItemUse
import com.pokedaisy.app.companion.DexNavStatus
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private enum class OnlineSubTab(val label: String) {
    LOBBY("LOBBY"),
    GTS("GTS"),
    TRADE("TRADE"),
    BANK("STORE"),
    WORLD("WORLD"),
    BOARD("BOARD"),
}

private data class SpritePreset(val label: String, val tag: Int)

private val PLAYER_SPRITE_PRESETS = listOf(
    SpritePreset("Default", 0),
    SpritePreset("Lyra", 97),
    SpritePreset("Youngster", 1),
    SpritePreset("Lass", 2),
    SpritePreset("Bug Catch", 3),
    SpritePreset("Ace M", 19),
    SpritePreset("Ace F", 20),
    SpritePreset("Scientist", 34),
    SpritePreset("Sailor", 35),
    SpritePreset("Hiker", 36),
    SpritePreset("Swimmer", 37),
    SpritePreset("Rocket M", 198),
    SpritePreset("Rocket F", 199),
    SpritePreset("Old Man", 330),
)

private val STATUS_OPTIONS = listOf("ONLINE", "LFB", "LFT")
private val LEADERBOARD_SORTS = listOf("badges" to "BADGE", "wins" to "WINS", "e4" to "E4", "dex" to "DEX", "playtime" to "TIME", "trades" to "TRD")
private val QUICK_CHATS = listOf("LF Battle!", "LF Trade!", "GG!", "Check GTS!")

/**
 * Background telemetry heartbeat & automatic Gym Clear Team recorder.
 * Lives at the CompanionScreen level so beating a Gym Leader captures the
 * winning party even when the player is on PARTY / BATTLE / MAP.
 */
@Composable
fun OnlineHeartbeatEffect(snapshot: SnapshotView) {
    val active = snapshot.hasData &&
        snapshot.game.isDsGame &&
        snapshot.party.isNotEmpty() &&
        !snapshot.trainerName.isNullOrBlank() &&
        snapshot.trainerId != 0
    val playerId = if (active) OnlineHubClient.playerIdFor(snapshot) else ""
    var lastBadges by remember(snapshot.game, playerId) { mutableIntStateOf(-1) }
    var lastSyncTick by remember(snapshot.game, playerId) { mutableIntStateOf(0) }
    var hadRecentBattle by remember(snapshot.game, playerId) { mutableStateOf(false) }

    // Live Elite 4 Gauntlet & Move Counter (tracks PP decreases across E4 + Champion battles)
    var inE4Run by remember(snapshot.game, playerId) { mutableStateOf(false) }
    var e4MovesUsed by remember(snapshot.game, playerId) { mutableIntStateOf(0) }
    var lastPartyPp by remember(snapshot.game, playerId) { mutableStateOf<List<List<Int>>>(emptyList()) }
    var e4ReportedInHof by remember(snapshot.game, playerId) { mutableStateOf(false) }

    val currentBadges = if (active) OnlineHubClient.badgesMaskFor(snapshot) else -1
    val locLower = snapshot.location.mapSecName.lowercase()

    // Keep hadRecentBattle armed during battle and for 45s after battle ends (prevents save-load false gym triggers)
    LaunchedEffect(active, playerId, snapshot.inBattle) {
        if (!active || playerId.isEmpty()) return@LaunchedEffect
        if (snapshot.inBattle) {
            hadRecentBattle = true
        } else if (hadRecentBattle) {
            delay(45_000)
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
            locLower.contains("lance")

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
            val team = OnlineHubClient.partySummaries(snapshot.party)
            inE4Run = false
            e4MovesUsed = 0
            withContext(Dispatchers.IO) {
                runCatching {
                    OnlineHubClient.heartbeat(
                        snapshot = snapshot,
                        newElite4Clear = moves to team,
                    )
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

    // Detect a single newly earned badge bit (0 -> 1) right after a real battle (never on save/state load).
    LaunchedEffect(active, playerId, currentBadges) {
        if (!active || playerId.isEmpty() || currentBadges < 0) return@LaunchedEffect
        val prev = lastBadges
        lastBadges = currentBadges
        if (prev >= 0 && hadRecentBattle) {
            val newlyEarned = (0 until 16).filter { bit ->
                ((prev shr bit) and 1) == 0 && ((currentBadges shr bit) and 1) == 1
            }
            if (newlyEarned.size == 1) {
                val team = OnlineHubClient.partySummaries(snapshot.party)
                withContext(Dispatchers.IO) {
                    runCatching {
                        OnlineHubClient.heartbeat(
                            snapshot = snapshot,
                            newGymClears = newlyEarned.map { it to team },
                        )
                    }
                }
            }
        }
    }

    // Periodic lightweight heartbeat every 25s while playing
    LaunchedEffect(active, playerId) {
        if (!active || playerId.isEmpty()) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching { OnlineHubClient.heartbeat(snapshot) }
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
        true to "Placed in Box ${placed.first + 1}, Slot ${placed.second + 1}! Save in-game."
    } else {
        false to "All PC Boxes are full!"
    }
}

/**
 * The unified ONLINE tab: Lobby + Chat + Option-A Battle Matchmaking,
 * Interactive GTS + Wonder Trade + Inbox, Link Trade Rooms, and Leaderboard with Badge
 * Status & Teams Used to Win Gyms — all styled with PokeFlower's OPTION UI.
 */
@Composable
fun OnlineScreen(
    snapshot: SnapshotView,
    modifier: Modifier = Modifier,
    itemUse: ItemUse? = null,
) {
    val m = rememberGbaTextMetrics()
    val small = rememberGbaTextMetrics(1f)
    val scope = rememberCoroutineScope()
    val playerId = remember(snapshot.game, snapshot.trainerId, snapshot.trainerName) { OnlineHubClient.playerIdFor(snapshot) }
    val myGameId = remember(snapshot.game) { OnlineHubClient.gameIdFor(snapshot) }
    val trainerName = remember(snapshot.trainerName) { OnlineHubClient.trainerNameFor(snapshot) }

    var subTab by remember { mutableStateOf(OnlineSubTab.LOBBY) }
    var myStatus by remember { mutableStateOf("ONLINE") }
    var health by remember { mutableStateOf<HubHealth?>(null) }
    var lobby by remember { mutableStateOf<HubLobbyState?>(null) }
    var boardSort by remember { mutableStateOf("badges") }
    var boardGame by remember(myGameId) { mutableStateOf(myGameId) }
    var leaderboard by remember { mutableStateOf<List<HubPlayer>>(emptyList()) }
    var openProfile by remember { mutableStateOf<HubPlayerProfile?>(null) }
    var editingCardPlayer by remember { mutableStateOf<HubPlayer?>(null) }
    var savingCard by remember { mutableStateOf(false) }
    var gtsListings by remember { mutableStateOf<List<HubGtsListing>>(emptyList()) }
    var gtsShinyOnly by remember { mutableStateOf(false) }
    var inboxItems by remember { mutableStateOf<List<HubInboxItem>>(emptyList()) }
    var showInbox by remember { mutableStateOf(false) }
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

    // Experimental Phase 1/2: Opt-in Overworld Multiplayer (PFO1), Player Sprite Swap & DexNav (PFD1)
    var owJoined by remember { mutableStateOf(false) }
    var owNearbyCount by remember { mutableIntStateOf(0) }
    var selectedSpriteTag by remember { mutableIntStateOf(0) }
    var dexNavStatus by remember { mutableStateOf<DexNavStatus?>(null) }
    var dexNavSpeciesId by remember { mutableIntStateOf(16) } // Default Pidgey (Route 29)

    fun showNotice(msg: String) {
        notice = msg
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
                        OnlineSubTab.LOBBY -> lobby = OnlineHubClient.fetchLobby(playerId)
                        OnlineSubTab.GTS -> {
                            gtsListings = OnlineHubClient.fetchGts(shinyOnly = gtsShinyOnly)
                            inboxItems = OnlineHubClient.fetchInbox(playerId)
                        }
                        OnlineSubTab.TRADE -> {
                            activeRoom?.let { r ->
                                activeRoom = OnlineHubClient.tradeState(r.code, playerId) ?: r
                            }
                        }
                        OnlineSubTab.BANK -> bankMons = OnlineHubClient.bankList(playerId)
                        OnlineSubTab.WORLD -> Unit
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
                        showNotice("Deposited ${chosen.nickname.ifBlank { speciesName(chosen.species) }} to GTS! Save in-game to keep changes.")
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
                        showNotice("Sent to Wonder Trade pool! When matched, claim your new Pokémon in GTS -> INBOX.")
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
                        showNotice("Deposited ${speciesName(chosen.species)} Lv.${chosen.level} into PokeStore! Save in-game.")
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
                        OnlineSubTab.LOBBY -> lobby = OnlineHubClient.fetchLobby(playerId)
                        OnlineSubTab.BOARD -> leaderboard = OnlineHubClient.fetchLeaderboard(boardSort, boardGame)
                        OnlineSubTab.GTS -> {
                            gtsListings = OnlineHubClient.fetchGts(shinyOnly = gtsShinyOnly)
                            inboxItems = OnlineHubClient.fetchInbox(playerId)
                        }
                        OnlineSubTab.TRADE -> activeRoom?.let { r ->
                            activeRoom = OnlineHubClient.tradeState(r.code, playerId) ?: r
                        }
                        OnlineSubTab.BANK -> bankMons = OnlineHubClient.bankList(playerId)
                        OnlineSubTab.WORLD -> Unit
                    }
                }
            }
        }
    }

    // Opt-in Overworld Multiplayer sync loop (stats/leaderboards stay ON by default; MP requires tapping JOIN)
    LaunchedEffect(owJoined, itemUse, playerId, trainerName, myGameId) {
        val use = itemUse ?: return@LaunchedEffect
        if (!owJoined || !use.canOnlineBattle()) {
            owNearbyCount = 0
            return@LaunchedEffect
        }
        OnlineOverworldBridge.runSyncLoop(
            itemUse = use,
            hub = OnlineHubClient,
            playerId = playerId,
            trainerName = trainerName,
            gameId = myGameId,
            localSpriteOverride = { selectedSpriteTag },
            isEnabled = { owJoined },
            onStatus = { owNearbyCount = it },
        )
    }

    // Poll PFD1 DexNav mailbox status while WORLD tab is visible
    LaunchedEffect(subTab, itemUse) {
        if (subTab != OnlineSubTab.WORLD) return@LaunchedEffect
        val use = itemUse ?: return@LaunchedEffect
        if (!use.canOnlineBattle()) return@LaunchedEffect
        OnlineDexNavBridge.ensureHeader(use)
        while (true) {
            dexNavStatus = OnlineDexNavBridge.readStatus(use)
            delay(1_200)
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
        PokeGeneratorSheet(
            myGameId = myGameId,
            trainerName = trainerName,
            canPcPlace = itemUse?.canOnlinePc() == true,
            busy = pokeLabBusy,
            notice = notice,
            speciesNameLookup = { speciesName(it) },
            onGenerateToPc = { gen ->
                val use = itemUse ?: return@PokeGeneratorSheet
                if (pokeLabBusy) return@PokeGeneratorSheet
                scope.launch {
                    pokeLabBusy = true
                    val placed = use.placeOnlinePcSuspend(gen.rawBytes)
                    if (placed != null) {
                        val gSp = if (HubGameId.isGen5(myGameId)) BoundlessBlack2.speciesOf(gen.mon.nationalSpecies) else HgReloaded.speciesOf(gen.mon.nationalSpecies)
                        val spLabel = speciesName(if (gSp > 0) gSp else gen.mon.nationalSpecies)
                        showNotice("Generated $spLabel Lv.${gen.mon.metLevel} into PC Box ${placed.first + 1}, Slot ${placed.second + 1}! Save in-game.")
                    } else {
                        showNotice("Could not place into PC Box (boxes full or save not loaded).")
                    }
                    pokeLabBusy = false
                }
            },
            onGenerateToBank = { gen ->
                if (pokeLabBusy) return@PokeGeneratorSheet
                scope.launch {
                    pokeLabBusy = true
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
                        showNotice("Generated $spLabel Lv.${gen.mon.metLevel} directly into PokeStore!")
                        refreshAll()
                    } else {
                        showNotice("Could not deposit generated Pokémon into PokeStore.")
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

    // Controller B / BACK steps out of PC picker, Trainer profile, and GTS inbox before leaving the tab.
    CompanionBackHandler(enabled = pcPickPurpose != null) { pcPickPurpose = null }
    CompanionBackHandler(enabled = pcPickPurpose == null && openProfile != null) { openProfile = null }
    CompanionBackHandler(enabled = pcPickPurpose == null && openProfile == null && showInbox) { showInbox = false }

    // Controller X / Y cycles Online Hub sub-tabs (LOBBY / GTS / TRADE / BOARD) without needing to scroll back up.
    CompanionKeyHandler(enabled = pcPickPurpose == null && openProfile == null) { key, repeat ->
        if (repeat) return@CompanionKeyHandler false
        when (key) {
            MenuKey.X -> {
                val tabs = OnlineSubTab.entries
                subTab = tabs[(tabs.indexOf(subTab) + 1) % tabs.size]
                showInbox = false
                true
            }
            MenuKey.Y -> {
                val tabs = OnlineSubTab.entries
                subTab = tabs[(tabs.indexOf(subTab) - 1 + tabs.size) % tabs.size]
                showInbox = false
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

    if (openProfile != null) {
        TrainerProfileView(
            profile = openProfile!!,
            myPlayerId = playerId,
            m = m,
            small = small,
            onBack = { openProfile = null },
            onEditCard = { p -> editingCardPlayer = p },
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

    Column(modifier.fillMaxSize()) {
        val onlineStr = health?.let { "${it.onlineCount} ONLINE" } ?: if (offlineError != null) "OFFLINE" else "..."
        OptionTitleWindow(
            title = "ONLINE HUB",
            m = m,
            trailing = onlineStr,
        )
        Spacer(Modifier.height(m.u * 3))

        // Sub-navigation bar matching PokeFlower's OPTION buttons
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.u * 2),
        ) {
            OnlineSubTab.entries.forEach { tab ->
                val label = if (tab == OnlineSubTab.GTS && inboxItems.isNotEmpty()) "${tab.label} (${inboxItems.size})" else tab.label
                OptionButton(
                    label = label,
                    m = small,
                    emphasis = subTab == tab,
                    modifier = Modifier.weight(1f).focusStart(subTab == tab),
                    onClick = { subTab = tab; showInbox = false },
                )
            }
            OptionButton(
                label = "CARD",
                m = small,
                emphasis = false,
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
        }

        if (notice != null) {
            Spacer(Modifier.height(m.u * 2))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(m.u * 2))
                    .background(OptionColors.rowSelected)
                    .padding(horizontal = m.u * 5, vertical = m.u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(notice!!, OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 2)
                Spacer(Modifier.width(m.u * 4))
                OptionButton("OK", small, onClick = { notice = null })
            }
        }

        Spacer(Modifier.height(m.u * 3))

        if (offlineError != null && health == null) {
            OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().padding(m.u * 8),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GbaText("CAN'T REACH ONLINE HUB", OptionColors.value, OptionColors.valueShadow, m)
                    Spacer(Modifier.height(m.u * 3))
                    GbaText(offlineError ?: "", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 3)
                    Spacer(Modifier.height(m.u * 6))
                    OptionButton("RETRY", m, emphasis = true, onClick = { refreshAll() })
                }
            }
            return@Column
        }

        when (subTab) {
            OnlineSubTab.LOBBY -> LobbyPane(
                playerId = playerId,
                trainerName = trainerName,
                myStatus = myStatus,
                lobby = lobby,
                battleState = OnlineBattleBridge.state,
                canNativeBattle = itemUse?.canOnlineBattle() == true,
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
                            showNotice("Match accepted! Tap START BATTLE (or use Basement Wi-Fi Club for real DS).")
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

            OnlineSubTab.GTS -> GtsPane(
                playerId = playerId,
                listings = gtsListings,
                inbox = inboxItems,
                shinyOnly = gtsShinyOnly,
                showInbox = showInbox,
                loading = loading,
                canPc = itemUse?.canOnlinePc() == true,
                onToggleShiny = { gtsShinyOnly = !gtsShinyOnly },
                onToggleInbox = { showInbox = !showInbox },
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
                                showNotice(
                                    if (placed != null) "Cancelled listing — Pokémon returned to Box ${placed.first + 1}! Save in-game."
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
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            OnlineSubTab.TRADE -> TradeRoomPane(
                playerId = playerId,
                room = activeRoom,
                codeInput = roomCodeInput,
                onCodeInputChange = { roomCodeInput = it.uppercase().take(4) },
                onCreate = {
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
                onJoin = {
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
                onConfirm = { code ->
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
                onLeave = {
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
                canPcTrade = itemUse?.canOnlinePc() == true,
                loading = loading,
                speciesName = { speciesName(it) },
                onDeposit = { openPcPicker(PcPickPurpose.BankDeposit) },
                onOpenPokeLab = { openPcPicker(PcPickPurpose.PokeLabPick) },
                onOpenGenerator = { showPokeGenerator = true },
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

            OnlineSubTab.WORLD -> WorldMultiplayerPane(
                canBridge = itemUse?.canOnlineBattle() == true,
                owJoined = owJoined,
                owNearbyCount = owNearbyCount,
                selectedSpriteTag = selectedSpriteTag,
                dexNavStatus = dexNavStatus,
                dexNavSpeciesId = dexNavSpeciesId,
                speciesName = { speciesName(it) },
                onToggleJoin = {
                    val next = !owJoined
                    owJoined = next
                    showNotice(
                        if (next) "Joined experimental Overworld Multiplayer!"
                        else "Left Overworld Multiplayer. Leaderboards stay online."
                    )
                },
                onPickSprite = { preset ->
                    selectedSpriteTag = preset.tag
                    itemUse?.let { use ->
                        scope.launch {
                            val ok = OnlineOverworldBridge.applyLocalSprite(use, preset.tag)
                            showNotice(
                                if (ok) "Player sprite set to ${preset.label} (walking state)."
                                else "Open an HG Reloaded experimental ROM to swap sprites."
                            )
                        }
                    }
                },
                onDexNavSpeciesChange = { dexNavSpeciesId = it.coerceIn(1, 1025) },
                onDexNavScan = {
                    val use = itemUse ?: return@WorldMultiplayerPane
                    scope.launch {
                        val ok = OnlineDexNavBridge.startHuntAndScan(use, dexNavSpeciesId)
                        dexNavStatus = OnlineDexNavBridge.readStatus(use)
                        showNotice(
                            if (ok) "DexNav scanning for ${speciesName(dexNavSpeciesId)}..."
                            else "DexNav unavailable — check experimental ROM."
                        )
                    }
                },
                onDexNavStop = {
                    val use = itemUse ?: return@WorldMultiplayerPane
                    scope.launch {
                        OnlineDexNavBridge.stopHunt(use)
                        dexNavStatus = OnlineDexNavBridge.readStatus(use)
                        showNotice("DexNav hunt stopped.")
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
                myPlayerId = playerId,
                loading = loading,
                onSort = { boardSort = it },
                onGameFilter = { boardGame = it },
                onOpenProfile = { pid ->
                    scope.launch {
                        openProfile = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.fetchPlayerProfile(pid) }.getOrNull()
                        }
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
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
    onOpenPokeLab: () -> Unit,
    onOpenGenerator: () -> Unit,
    onWithdraw: (HubBankMon) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(m.u * 4)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GbaText(
                "POKESTORE (${mons.size})",
                OptionColors.value,
                OptionColors.valueShadow,
                small,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(m.u * 2)) {
                OptionButton(
                    label = "+ GENERATE",
                    m = small,
                    emphasis = true,
                    onClick = onOpenGenerator,
                )
                OptionButton(
                    label = "POKELAB",
                    m = small,
                    emphasis = canPcTrade,
                    enabled = canPcTrade,
                    onClick = onOpenPokeLab,
                )
                OptionButton(
                    label = if (canPcTrade) "DEPOSIT PC" else "PC UNAVAIL",
                    m = small,
                    emphasis = canPcTrade,
                    enabled = canPcTrade,
                    onClick = onDeposit,
                )
            }
        }
        GbaText(
            "Store & move Pokémon freely between HG Reloaded and Boundless Black 2.",
            OptionColors.muted,
            OptionColors.mutedShadow,
            small,
            maxLines = 2,
        )
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f)
                .background(OptionColors.rowSelected.copy(alpha = 0.35f))
                .border(m.u, OptionColors.muted.copy(alpha = 0.4f))
                .padding(m.u * 3),
        ) {
            when {
                loading && mons.isEmpty() -> GbaText("Loading Bank...", OptionColors.muted, OptionColors.mutedShadow, small)
                mons.isEmpty() -> GbaText("Your PokeStore is empty. Tap DEPOSIT PC to store Pokémon from your PC Boxes.", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 3)
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(m.u * 3)) {
                    items(mons, key = { it.id }) { mon ->
                        val name = mon.nickname.ifBlank { speciesName(mon.species) }
                        val shinyTag = if (mon.shiny) " ★" else ""
                        val originTag = HubGameId.shortTag(mon.sourceGame)
                        val crossTag = if (mon.sourceGame != myGameId) " → ${HubGameId.shortTag(myGameId)}" else ""
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .background(OptionColors.rowSelected.copy(alpha = 0.55f))
                                .border(m.u, OptionColors.muted.copy(alpha = 0.35f))
                                .padding(horizontal = m.u * 4, vertical = m.u * 3),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                GbaText("$name$shinyTag  Lv.${mon.level}", OptionColors.value, OptionColors.valueShadow, small)
                                val legalTag = if (mon.legalStatus == "LEGAL" || mon.legalStatus == "FLAGGED") " · ${mon.legalStatus}" else ""
                                GbaText("[$originTag$crossTag]$legalTag", OptionColors.muted, OptionColors.mutedShadow, small)
                            }
                            OptionButton(
                                label = "WITHDRAW",
                                m = small,
                                emphasis = canPcTrade,
                                enabled = canPcTrade,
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
    battleState: com.pokedaisy.app.companion.OnlineBattleUiState,
    canNativeBattle: Boolean,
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
    OptionListWindow(m, modifier) {
        Column(Modifier.fillMaxSize().padding(u * 4)) {
            // Status + Battle Rule strip
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u * 2),
            ) {
                GbaText("$trainerName · $myStatus", OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 1)
                OptionButton(battleFormat, small, onClick = onCycleFormat)
                OptionButton(battleLevelRule, small, onClick = onCycleLevelRule)
                OptionButton("ST: $myStatus", small, onClick = onStatusCycle)
            }
            Spacer(Modifier.height(u * 3))

            // Active PokeFlower Battle Room Card
            if (battleState.phase != OnlineBattlePhase.IDLE) {
                val activeColor = when (battleState.phase) {
                    OnlineBattlePhase.FINISHED -> Color(0xFF1F4B2C)
                    OnlineBattlePhase.ERROR -> Color(0xFF4B2222)
                    else -> OptionColors.rowSelected
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(u * 2))
                        .background(activeColor)
                        .padding(u * 3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        GbaText(
                            "BATTLE ROOM: vs ${battleState.opponentName.ifBlank { "Rival" }}",
                            OptionColors.value,
                            OptionColors.valueShadow,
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
                        OptionButton("DISMISS", small, emphasis = true, onClick = onDismissBattle)
                    } else {
                        OptionButton("FORFEIT", small, onClick = onForfeitBattle)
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
                            .clip(RoundedCornerShape(u * 2))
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
                            OptionButton("ACCEPT", small, emphasis = true, onClick = { onRespondChallenge(ch, true) })
                            Spacer(Modifier.width(u * 2))
                            OptionButton("NO", small, onClick = { onRespondChallenge(ch, false) })
                        } else if (ch.status == "ACCEPTED" && !isRoomRunning) {
                            if (canNativeBattle) {
                                OptionButton("START", small, emphasis = true, onClick = { onStartBattle(ch) })
                                Spacer(Modifier.width(u * 2))
                            }
                            OptionButton("WIN", small, emphasis = !canNativeBattle, onClick = { onReportWin(ch) })
                        }
                    }
                    Spacer(Modifier.height(u * 2))
                }
            }

            // Online Trainers
            val players = lobby?.players.orEmpty()
            GbaText("ONLINE TRAINERS (${players.size})", OptionColors.muted, OptionColors.mutedShadow, small)
            Spacer(Modifier.height(u * 2))
            LazyColumn(Modifier.fillMaxWidth().weight(0.48f)) {
                if (players.isEmpty()) {
                    item {
                        GbaText("No other trainers online right now.", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 3))
                    }
                } else {
                    items(players, key = { it.playerId }) { p ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .focusRow()
                                .soundClickable { onOpenProfile(p.playerId) }
                                .menuFocusAction(true) { onOpenProfile(p.playerId) }
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 2, horizontal = u * 2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(u * 4).clip(CircleShape).background(Color(0xFF38C858)))
                            Spacer(Modifier.width(u * 3))
                            Column(Modifier.weight(1f)) {
                                GbaText("${p.trainerName} [${HubGameId.shortTag(p.gameId)}] · ${p.badgeCount}/16", OptionColors.label, OptionColors.labelShadow, small)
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
                                OptionButton("BATTLE", small, onClick = { onChallenge(p) })
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(u * 3))
            GbaText("GLOBAL CHAT", OptionColors.muted, OptionColors.mutedShadow, small)
            Spacer(Modifier.height(u * 2))

            // Chat feed
            val chat = lobby?.chat.orEmpty()
            LazyColumn(Modifier.fillMaxWidth().weight(0.52f)) {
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
            // Quick preset buttons (handheld-friendly)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                QUICK_CHATS.forEach { preset ->
                    OptionButton(preset, small, modifier = Modifier.weight(1f), onClick = { onSendChat(preset) })
                }
            }
            Spacer(Modifier.height(u * 2))
            // Custom text input
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OptionTextField(
                    value = chatInput,
                    onValueChange = { onChatInputChange(it.take(120)) },
                    m = small,
                    placeholder = "Type message...",
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(u * 2))
                OptionButton("SEND", small, emphasis = true, onClick = { onSendChat(chatInput) })
            }
        }
    }
}

@Composable
private fun GtsPane(
    playerId: String,
    listings: List<HubGtsListing>,
    inbox: List<HubInboxItem>,
    shinyOnly: Boolean,
    showInbox: Boolean,
    loading: Boolean,
    canPc: Boolean,
    onToggleShiny: () -> Unit,
    onToggleInbox: () -> Unit,
    onRefresh: () -> Unit,
    onDeposit: () -> Unit,
    onWonderTrade: () -> Unit,
    onTradeListing: (HubGtsListing) -> Unit,
    onCancelListing: (HubGtsListing) -> Unit,
    onClaimInbox: (HubInboxItem) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(Modifier.fillMaxSize().padding(u * 4)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                OptionButton(
                    if (shinyOnly) "SHINY" else "ALL",
                    small,
                    emphasis = shinyOnly,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleShiny,
                )
                OptionButton(
                    if (showInbox) "GTS" else "INBOX (${inbox.size})",
                    small,
                    emphasis = showInbox || inbox.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = onToggleInbox,
                )
                if (canPc) {
                    OptionButton("DEPOSIT", small, emphasis = true, modifier = Modifier.weight(1f), onClick = onDeposit)
                    OptionButton("WONDER", small, modifier = Modifier.weight(1f), onClick = onWonderTrade)
                } else {
                    OptionButton("REFRESH", small, onClick = onRefresh)
                }
            }
            Spacer(Modifier.height(u * 3))

            if (showInbox) {
                GbaText("TRADE INBOX (GTS & WONDER TRADE)", OptionColors.muted, OptionColors.mutedShadow, small)
                Spacer(Modifier.height(u * 2))
                if (inbox.isEmpty()) {
                    GbaText("No Pokémon waiting in your inbox.", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 4))
                } else {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(inbox, key = { it.id }) { item ->
                            val sp = item.nickname.ifBlank { speciesName(item.species) }
                            val star = if (item.shiny) " ★" else ""
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                    .padding(vertical = u * 3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    GbaText("$sp$star  Lv.${item.level}  [${HubGameId.shortTag(item.sourceGame)}]", OptionColors.label, OptionColors.labelShadow, small)
                                    GbaText("${item.source} from ${item.fromName}", OptionColors.muted, OptionColors.mutedShadow, small)
                                }
                                if (canPc) {
                                    OptionButton("CLAIM", small, emphasis = true, onClick = { onClaimInbox(item) })
                                }
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    GbaText(
                        if (loading) "LOADING GTS..." else "LIVE GTS LISTINGS (${listings.size})",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                    )
                    OptionButton("REFRESH", small, onClick = onRefresh)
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
                        items(listings, key = { it.id }) { l ->
                            val sp = l.nickname.ifBlank { speciesName(l.species) }
                            val star = if (l.shiny) " ★" else ""
                            val want = if (l.wantSpecies > 0) "${speciesName(l.wantSpecies)} Lv.${l.wantMinLevel}-${l.wantMaxLevel}" else "Any Pokémon"
                            val isMine = l.sellerId == playerId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                    .padding(vertical = u * 3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    GbaText("$sp$star  Lv.${l.level} [${HubGameId.shortTag(l.sourceGame)}] · ${l.sellerName}", OptionColors.label, OptionColors.labelShadow, small)
                                    GbaText("Wants: $want", OptionColors.muted, OptionColors.mutedShadow, small)
                                    if (l.note.isNotBlank()) {
                                        GbaText("\"${l.note}\"", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                                    }
                                }
                                if (canPc) {
                                    if (isMine) {
                                        OptionButton("CANCEL", small, onClick = { onCancelListing(l) })
                                    } else {
                                        OptionButton("TRADE", small, emphasis = true, onClick = { onTradeListing(l) })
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
private fun TradeRoomPane(
    playerId: String,
    room: HubTradeRoom?,
    codeInput: String,
    onCodeInputChange: (String) -> Unit,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onOfferMon: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onLeave: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(
            Modifier.fillMaxSize().padding(u * 6),
            verticalArrangement = Arrangement.spacedBy(u * 4),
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
                OptionButton("CREATE ROOM", m, emphasis = true, onClick = onCreate)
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
                    OptionButton("JOIN", small, emphasis = codeInput.length == 4, onClick = onJoin)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    GbaText("ROOM ${room.code} · ${room.status}", OptionColors.value, OptionColors.valueShadow, m)
                    OptionButton("LEAVE", small, onClick = onLeave)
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
                    Spacer(Modifier.height(u * 3))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 3)) {
                        OptionButton("OFFER MON", small, modifier = Modifier.weight(1f), onClick = { onOfferMon(room.code) })
                        if (room.hostOffer != null && room.guestOffer != null) {
                            OptionButton("CONFIRM TRADE", small, emphasis = true, modifier = Modifier.weight(1f), onClick = { onConfirm(room.code) })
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
    myPlayerId: String,
    loading: Boolean,
    onSort: (String) -> Unit,
    onGameFilter: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        LazyColumn(
            Modifier.fillMaxSize().padding(u * 3),
            verticalArrangement = Arrangement.spacedBy(u * 2),
        ) {
            item(key = "game_tabs") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                    listOf(
                        HubGameId.HGRELOADED to "HGRL",
                        HubGameId.BOUNDLESS_BLACK2 to "BB2",
                        "all" to "ALL",
                    ).forEach { (gKey, gLabel) ->
                        OptionButton(
                            label = gLabel,
                            m = small,
                            emphasis = gameFilter == gKey,
                            modifier = Modifier.weight(1f),
                            onClick = { onGameFilter(gKey) },
                        )
                    }
                }
            }
            item(key = "sort_tabs") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 1.5f)) {
                    LEADERBOARD_SORTS.forEach { (key, label) ->
                        OptionButton(
                            label = label,
                            m = small,
                            emphasis = sort == key,
                            modifier = Modifier.weight(1f),
                            onClick = { onSort(key) },
                        )
                    }
                }
            }
            item(key = "hint") {
                GbaText(
                    if (loading) "LOADING LEADERBOARD..." else "TAP A TRAINER FOR CARD & GYM TEAMS",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 1,
                )
            }
            if (entries.isEmpty() && !loading) {
                item(key = "empty") {
                    GbaText("No trainers ranked yet. Sync your save to claim #1!", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 4))
                }
            } else {
                items(entries, key = { it.playerId }) { e ->
                    val isMe = e.playerId == myPlayerId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .focusRow(selected = isMe)
                            .soundClickable { onOpenProfile(e.playerId) }
                            .menuFocusAction(true) { onOpenProfile(e.playerId) }
                            .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                            .padding(vertical = u * 3, horizontal = u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText("#${e.rank}", OptionColors.value, OptionColors.valueShadow, m, Modifier.width(u * 28))
                        if (e.online) {
                            Box(Modifier.size(u * 4).clip(CircleShape).background(Color(0xFF38C858)))
                            Spacer(Modifier.width(u * 2))
                        }
                        Column(Modifier.weight(1f)) {
                            val gTag = if (gameFilter == "all") " [${HubGameId.shortTag(e.gameId)}]" else ""
                            GbaText(
                                "${e.trainerName}$gTag${if (isMe) " (YOU)" else ""}",
                                OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                            )
                            val hours = e.playMinutes / 60
                            val mins = e.playMinutes % 60
                            val e4Tag = if (e.e4Clears > 0) " · E4 ${e.e4Clears}x" else ""
                            GbaText(
                                "Badges ${e.badgeCount}/16 · ${e.battleWins}W-${e.battleLosses}L$e4Tag · Dex ${e.pokedexCaught} · ${hours}h${mins}m",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                                maxLines = 1,
                            )
                        }
                        val metric = when (sort) {
                            "wins" -> "${e.battleWins}W"
                            "e4" -> if (e.e4BestMoves > 0) "${e.e4Clears}x/${e.e4BestMoves}m" else "${e.e4Clears}x"
                            "dex" -> "${e.pokedexCaught}"
                            "playtime" -> "${e.playMinutes / 60}h"
                            "trades" -> "${e.tradesCompleted}"
                            else -> "${e.badgeCount}/16"
                        }
                        GbaText(metric, OptionColors.value, OptionColors.valueShadow, small)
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 3)) {
            OptionButton("BACK", small, onClick = onBack)
            if (isMyAccount) {
                OptionButton("EDIT CARD", small, emphasis = true, onClick = { onEditCard(p) })
            } else if (onChallenge != null) {
                OptionButton("CHALLENGE TO BATTLE", small, emphasis = true, onClick = onChallenge)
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
                        .gbaFocusRing(cardFocused, RoundedCornerShape(u * 6))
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
        OptionButton("BACK", small, onClick = onBack)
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
                    items(slots, key = { "${it.box}_${it.slot}_${it.personality}" }) { mon ->
                        val name = mon.nickname.ifBlank { speciesName(mon.species) }
                        val star = if (mon.shiny) " ★" else ""
                        Row(
                            Modifier
                                .fillMaxWidth()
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
                            OptionButton("PICK", small, emphasis = true, onClick = { onPick(mon) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorldMultiplayerPane(
    canBridge: Boolean,
    owJoined: Boolean,
    owNearbyCount: Int,
    selectedSpriteTag: Int,
    dexNavStatus: DexNavStatus?,
    dexNavSpeciesId: Int,
    speciesName: (Int) -> String,
    onToggleJoin: () -> Unit,
    onPickSprite: (SpritePreset) -> Unit,
    onDexNavSpeciesChange: (Int) -> Unit,
    onDexNavScan: () -> Unit,
    onDexNavStop: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val quickTargets = listOf(16, 19, 161, 13, 21, 191, 276, 434, 69, 179, 52, 79, 504, 506, 531, 559, 742)
    val scroll = rememberScrollState()

    Column(
        modifier = modifier.verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(m.u * 4),
    ) {
        // ---- Section 1: Experimental Overworld Multiplayer (PFO1) ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(OptionColors.rowSelected.copy(alpha = 0.45f))
                .border(m.u, if (owJoined) Color(0xFF4CAF50) else OptionColors.muted.copy(alpha = 0.45f))
                .padding(m.u * 4),
            verticalArrangement = Arrangement.spacedBy(m.u * 3),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText("OVERWORLD MULTIPLAYER (EXP)", OptionColors.value, OptionColors.valueShadow, small)
                GbaText(
                    if (owJoined) "LIVE · $owNearbyCount HERE" else "OFFLINE",
                    if (owJoined) Color(0xFF7CFC00) else OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
            }
            GbaText(
                "Stats & leaderboards stay ON automatically. Join below to see other online trainers on your map.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )
            OptionButton(
                label = if (owJoined) "LEAVE OVERWORLD" else "JOIN OVERWORLD",
                m = small,
                emphasis = canBridge,
                enabled = canBridge,
                onClick = onToggleJoin,
            )
        }

        // ---- Section 2: Enhanced DexNav Hunting (PFD1 v2 — synced w/ native L+R controls) ----
        val dnReady = dexNavStatus?.hasDexNav == true
        val livePool = dexNavStatus?.routeSpecies?.takeIf { it.isNotEmpty() } ?: quickTargets
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(OptionColors.rowSelected.copy(alpha = 0.45f))
                .border(m.u, if (dexNavStatus?.shinyOnMap == true) Color(0xFFFFD54F) else OptionColors.muted.copy(alpha = 0.45f))
                .padding(m.u * 4),
            verticalArrangement = Arrangement.spacedBy(m.u * 3),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(
                    if (dexNavStatus != null && dexNavStatus.routeSpecies.isNotEmpty())
                        "DEXNAV · ${dexNavStatus.timeOfDayLabel}"
                    else "DEXNAV HUNTER",
                    OptionColors.value,
                    OptionColors.valueShadow,
                    small,
                )
                GbaText(
                    when {
                        dexNavStatus?.shinyOnMap == true -> {
                            val spLabel = if (dexNavStatus.lastShinySpecies > 0) " ${speciesName(dexNavStatus.lastShinySpecies)}" else ""
                            "★ SHINY$spLabel!"
                        }
                        dexNavStatus != null -> "SPAWNS ${dexNavStatus.activeCount}/${dexNavStatus.routeMaxCap} · 1/${dexNavStatus.effectiveShinyOddsDenom}"
                        else -> if (canBridge) "WAITING..." else "NO BRIDGE"
                    },
                    if (dexNavStatus?.shinyOnMap == true) Color(0xFFFFD54F) else OptionColors.label,
                    OptionColors.labelShadow,
                    small,
                )
            }
            if (!dnReady) {
                GbaText(
                    "Pick up the DexNav Poke Ball in your New Bark Town Bedroom (2F) next to the stairs.",
                    Color(0xFFFFD54F),
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 2,
                )
            }
            if (dexNavStatus != null && dexNavStatus.active) {
                GbaText(
                    "Hunt: ${speciesName(dexNavStatus.targetSpecies)} · Chain ${dexNavStatus.chainCount} · Lv+${if (dexNavStatus.chainCount >= 20) 3 else if (dexNavStatus.chainCount >= 10) 2 else 1} · ${dexNavStatus.guaranteedIvs}×31 IV · HA ${dexNavStatus.haChancePct}%",
                    Color(0xFF7CFC00),
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 2,
                )
            }
            GbaText(
                "Works natively too: L+R cycle & spawn · L+SEL re-scan · R+SEL stop.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 1,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText("Target: ${speciesName(dexNavSpeciesId)} (#$dexNavSpeciesId)", OptionColors.label, OptionColors.labelShadow, small, Modifier.weight(1f))
                OptionButton(
                    label = "SCAN NOW",
                    m = small,
                    emphasis = canBridge,
                    enabled = canBridge,
                    onClick = onDexNavScan,
                )
                OptionButton(
                    label = "STOP",
                    m = small,
                    emphasis = false,
                    enabled = canBridge && (dexNavStatus?.active == true),
                    onClick = onDexNavStop,
                )
            }
            livePool.chunked(3).forEach { rowIds ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(m.u * 2)) {
                    rowIds.forEach { spId ->
                        OptionButton(
                            label = speciesName(spId).take(10),
                            m = small,
                            emphasis = spId == dexNavSpeciesId,
                            onClick = { onDexNavSpeciesChange(spId) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - rowIds.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // ---- Section 3: Experimental Player Sprite Picker ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(OptionColors.rowSelected.copy(alpha = 0.45f))
                .border(m.u, OptionColors.muted.copy(alpha = 0.45f))
                .padding(m.u * 4),
            verticalArrangement = Arrangement.spacedBy(m.u * 3),
        ) {
            GbaText("PLAYER SPRITE SWAP (EXP)", OptionColors.value, OptionColors.valueShadow, small)
            GbaText(
                "Swaps your walking overworld sprite (and shows to other online players). Biking/surfing/fishing fall back safely.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )
            PLAYER_SPRITE_PRESETS.chunked(3).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(m.u * 2)) {
                    row.forEach { preset ->
                        OptionButton(
                            label = preset.label,
                            m = small,
                            emphasis = preset.tag == selectedSpriteTag,
                            enabled = canBridge,
                            onClick = { onPickSprite(preset) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
