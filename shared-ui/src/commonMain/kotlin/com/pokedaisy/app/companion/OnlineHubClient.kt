package com.pokedaisy.app.companion

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pokedaisy.app.Prefs
import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.Gen4PcSlot
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.data.MonView
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.speciesName
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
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

/** Default public HeartGold Reloaded WFC + Online Hub server (Oracle Cloud, port 80 /api/v1). */
const val DEFAULT_ONLINE_HUB_URL = "http://150.136.49.161"

data class HubBadgeDef(val index: Int, val name: String, val leader: String, val region: String)

val HGSS_BADGE_DEFS = listOf(
    HubBadgeDef(0, "Zephyr", "Falkner", "Johto"),
    HubBadgeDef(1, "Hive", "Bugsy", "Johto"),
    HubBadgeDef(2, "Plain", "Whitney", "Johto"),
    HubBadgeDef(3, "Fog", "Morty", "Johto"),
    HubBadgeDef(4, "Storm", "Chuck", "Johto"),
    HubBadgeDef(5, "Mineral", "Jasmine", "Johto"),
    HubBadgeDef(6, "Glacier", "Pryce", "Johto"),
    HubBadgeDef(7, "Rising", "Clair", "Johto"),
    HubBadgeDef(8, "Boulder", "Brock", "Kanto"),
    HubBadgeDef(9, "Cascade", "Misty", "Kanto"),
    HubBadgeDef(10, "Thunder", "Lt. Surge", "Kanto"),
    HubBadgeDef(11, "Rainbow", "Erika", "Kanto"),
    HubBadgeDef(12, "Soul", "Janine", "Kanto"),
    HubBadgeDef(13, "Marsh", "Sabrina", "Kanto"),
    HubBadgeDef(14, "Volcano", "Blaine", "Kanto"),
    HubBadgeDef(15, "Earth", "Blue", "Kanto"),
)

val BB2_BADGE_DEFS = listOf(
    HubBadgeDef(0, "Basic", "Cheren", "Unova"),
    HubBadgeDef(1, "Toxic", "Roxie", "Unova"),
    HubBadgeDef(2, "Insect", "Burgh", "Unova"),
    HubBadgeDef(3, "Bolt", "Elesa", "Unova"),
    HubBadgeDef(4, "Quake", "Clay", "Unova"),
    HubBadgeDef(5, "Jet", "Skyla", "Unova"),
    HubBadgeDef(6, "Legend", "Drayden", "Unova"),
    HubBadgeDef(7, "Wave", "Marlon", "Unova"),
    HubBadgeDef(8, "Zephyr", "Falkner", "Johto"),
    HubBadgeDef(9, "Hive", "Bugsy", "Johto"),
    HubBadgeDef(10, "Plain", "Whitney", "Johto"),
    HubBadgeDef(11, "Fog", "Morty", "Johto"),
    HubBadgeDef(12, "Storm", "Chuck", "Johto"),
    HubBadgeDef(13, "Mineral", "Jasmine", "Johto"),
    HubBadgeDef(14, "Glacier", "Pryce", "Johto"),
    HubBadgeDef(15, "Rising", "Clair", "Johto"),
)

val QUETZAL_BADGE_DEFS = listOf(
    HubBadgeDef(0, "Stone", "Roxanne", "Hoenn"),
    HubBadgeDef(1, "Knuckle", "Brawly", "Hoenn"),
    HubBadgeDef(2, "Dynamo", "Wattson", "Hoenn"),
    HubBadgeDef(3, "Heat", "Flannery", "Hoenn"),
    HubBadgeDef(4, "Balance", "Norman", "Hoenn"),
    HubBadgeDef(5, "Feather", "Winona", "Hoenn"),
    HubBadgeDef(6, "Mind", "Tate & Liza", "Hoenn"),
    HubBadgeDef(7, "Rain", "Juan", "Hoenn"),
    HubBadgeDef(8, "Zephyr", "Falkner", "Johto"),
    HubBadgeDef(9, "Hive", "Bugsy", "Johto"),
    HubBadgeDef(10, "Plain", "Whitney", "Johto"),
    HubBadgeDef(11, "Fog", "Morty", "Johto"),
    HubBadgeDef(12, "Storm", "Chuck", "Johto"),
    HubBadgeDef(13, "Mineral", "Jasmine", "Johto"),
    HubBadgeDef(14, "Glacier", "Pryce", "Johto"),
    HubBadgeDef(15, "Rising", "Clair", "Johto"),
    HubBadgeDef(16, "Boulder", "Brock", "Kanto"),
    HubBadgeDef(17, "Cascade", "Misty", "Kanto"),
    HubBadgeDef(18, "Thunder", "Lt. Surge", "Kanto"),
    HubBadgeDef(19, "Rainbow", "Erika", "Kanto"),
    HubBadgeDef(20, "Soul", "Koga", "Kanto"),
    HubBadgeDef(21, "Marsh", "Sabrina", "Kanto"),
    HubBadgeDef(22, "Volcano", "Blaine", "Kanto"),
    HubBadgeDef(23, "Earth", "Giovanni", "Kanto"),
)

fun badgeDefsForGame(gameId: String): List<HubBadgeDef> = when (gameId) {
    HubGameId.BOUNDLESS_BLACK2 -> BB2_BADGE_DEFS
    HubGameId.QUETZAL -> QUETZAL_BADGE_DEFS
    else -> HGSS_BADGE_DEFS
}

data class HubMonSummary(
    val species: Int,
    val name: String,
    val level: Int,
    val shiny: Boolean = false,
    val moves: List<String> = emptyList(),
)

data class HubTrainerCard(
    val template: String = "CLASSIC_HGSS",
    val theme: String = "HEARTGOLD",
    val avatar: String = "POKEFLOWER",
    /** "AUTO" reflects the in-game player sprite selector when available; "PRESET" forces [avatar]. */
    val avatarSource: String = "AUTO",
    /** Optional in-game player sprite ID (for future HgReloaded / Boundless Black 2 sprite selectors; -1 = unset). */
    val playerSpriteId: Int = -1,
    val trainerClass: String = "Ace Trainer",
    val favoriteType: String = "FIRE",
    val motto: String = "",
)

data class HubPlayer(
    val playerId: String,
    val gameId: String = HubGameId.HGRELOADED,
    val accountId: String = "",
    val trainerName: String,
    val trainerId: Int,
    val badgesMask: Int,
    val badgeCount: Int,
    val pokedexCaught: Int,
    val pokedexSeen: Int = 0,
    val playMinutes: Int = 0,
    val currentLocation: String = "",
    val status: String = "ONLINE",
    val online: Boolean = false,
    val battleWins: Int = 0,
    val battleLosses: Int = 0,
    val winStreak: Int = 0,
    val bestStreak: Int = 0,
    val tradesCompleted: Int = 0,
    val shiniesCaught: Int = 0,
    val gymClearsRecorded: Int = 0,
    val e4Clears: Int = 0,
    val e4BestMoves: Int = 0,
    val friendCode: String = "",
    val rank: Int = 0,
    val gender: Int = 0,
    val party: List<HubMonSummary> = emptyList(),
    val card: HubTrainerCard = HubTrainerCard(),
    val clientKind: String = "pokeflower",
    val dwcPid: Long = 0L,
    val wfcCapable: Boolean = false,
)

data class HubGymClear(
    val badgeIndex: Int,
    val badgeName: String,
    val gymLeader: String,
    val region: String,
    val clearedAt: Long,
    val playMinutes: Int,
    val team: List<HubMonSummary>,
    val avgLevel: Int = 0,
) {
    val computedAvgLevel: Int
        get() = if (avgLevel > 0) avgLevel else {
            val lvs = team.map { it.level }.filter { it > 0 }
            if (lvs.isEmpty()) 0 else ((lvs.sum().toDouble() / lvs.size) + 0.5).toInt()
        }
}

data class HubGymClearSubmission(
    val badgeIndex: Int,
    val team: List<HubMonSummary>,
    val playMinutes: Int = 0,
    val clearedAt: Long = 0L,
)

data class HubElite4Clear(
    val clearNumber: Int,
    val movesUsed: Int,
    val avgLevel: Int,
    val clearedAt: Long,
    val playMinutes: Int,
    val team: List<HubMonSummary>,
)

data class HubPlayerProfile(
    val player: HubPlayer,
    val gymClears: List<HubGymClear>,
    val elite4Clears: List<HubElite4Clear> = emptyList(),
    val linkedTrainers: List<HubPlayerProfile> = emptyList(),
)

data class HubChatMessage(
    val id: Int,
    val playerId: String,
    val trainerName: String,
    val badgeCount: Int,
    val message: String,
    val createdAt: Long,
)

data class HubBattleChallenge(
    val id: Int,
    val fromId: String,
    val fromName: String,
    val fromFc: String,
    val toId: String,
    val toName: String,
    val toFc: String,
    val format: String,
    val levelRule: String,
    val status: String,
)

data class HubLobbyState(
    val players: List<HubPlayer>,
    val chat: List<HubChatMessage>,
    val challenges: List<HubBattleChallenge>,
)

data class HubGtsListing(
    val id: Int,
    val sellerId: String,
    val sellerName: String,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int,
    val form: Int,
    val level: Int,
    val shiny: Boolean,
    val nickname: String,
    val abilityName: String,
    val natureName: String,
    val moves: List<String>,
    val wantSpecies: Int,
    val wantMinLevel: Int,
    val wantMaxLevel: Int,
    val note: String,
)

data class HubInboxItem(
    val id: Int,
    val source: String,
    val sourceGame: String = HubGameId.HGRELOADED,
    val fromName: String,
    val species: Int,
    val level: Int,
    val shiny: Boolean,
    val nickname: String,
)

data class HubTradeRoom(
    val code: String,
    val status: String,
    val hostId: String,
    val hostName: String,
    val guestId: String?,
    val guestName: String?,
    val hostOffer: HubMonSummary?,
    val guestOffer: HubMonSummary?,
    val hostConfirmed: Boolean,
    val guestConfirmed: Boolean,
    val receivedPk4B64: String? = null,
    val receivedSourceGame: String? = null,
)

data class HubWonderResult(
    val ok: Boolean,
    val matched: Boolean,
    val receivedPk4: ByteArray? = null,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int = 0,
    val level: Int = 1,
    val fromName: String = "",
)

data class HubGtsTradeResult(
    val ok: Boolean,
    val receivedPk4: ByteArray? = null,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int = 0,
    val fromName: String = "",
    val error: String? = null,
)

data class HubClaimResult(
    val pk4: ByteArray,
    val sourceGame: String = HubGameId.HGRELOADED,
)

data class HubHealth(
    val onlineCount: Int,
    val totalTrainers: Int,
    val gtsOpen: Int,
    val wonderPool: Int,
    val activeTradeRooms: Int,
    val latestHgrRomVersion: Int = OnlineDexNavBridge.LATEST_HGR_ROM_VERSION,
    val discordOAuthEnabled: Boolean = false,
)

data class HubBattleSession(
    val challengeId: Int,
    val status: String,
    val isHost: Boolean,
    val hostId: String,
    val guestId: String,
    val format: String,
    val levelRule: String,
    val baseSeed: Long,
    val hostReady: Boolean,
    val guestReady: Boolean,
    val opponentName: String,
    val oppPartyPk4: List<ByteArray>,
    val winnerId: String?,
    val turnReady: Boolean = false,
    val turnSeed: Long = 0L,
    val remoteActionHex: String = "",
)

data class HubBattleTurnResult(
    val ok: Boolean,
    val status: String,
    val bothReady: Boolean,
    val remoteActionHex: String,
    val turnSeed: Long,
)

data class HubHeartbeatResult(
    val inboxCount: Int,
    val pendingBattles: Int,
    val onlineCount: Int? = null,
)

data class HubOverworldInvite(
    val fromHash: Long,
    val fromDwcPid: Long,
    val fromName: String,
    val invType: Int,
    val invSeq: Int,
)

data class HubOverworldSyncResult(
    val ok: Boolean,
    val players: List<HubOverworldPlayer>,
    val onlineCount: Int? = null,
    val error: String? = null,
    val pendingInvite: HubOverworldInvite? = null,
)

data class HubAccountInfo(
    val accountId: String,
    val username: String,
    val displayName: String,
    val discordUsername: String = "",
    val discordLinked: Boolean = false,
)

data class HubAccountSummary(
    val trainerCount: Int,
    val totalBadges: Int,
    val maxBadges: Int,
    val totalWins: Int,
    val totalLosses: Int,
    val bestStreak: Int,
    val totalTrades: Int,
    val totalE4Clears: Int,
    val totalShinies: Int,
    val totalPokedexCaught: Int,
    val totalPlayMinutes: Int,
    val pokestoreCount: Int,
)

data class HubAccountProfile(
    val account: HubAccountInfo,
    val summary: HubAccountSummary,
    val trainers: List<HubPlayer>,
)

data class HubAuthResult(
    val ok: Boolean,
    val token: String = "",
    val profile: HubAccountProfile? = null,
    val error: String? = null,
    val unauthorized: Boolean = false,
)

data class HubDiscordInitResult(
    val ok: Boolean,
    val configured: Boolean,
    val state: String = "",
    val authUrl: String = "",
    val error: String? = null,
)

data class HubDiscordPollResult(
    val ok: Boolean,
    val status: String,
    val token: String = "",
    val profile: HubAccountProfile? = null,
    val error: String? = null,
)

/**
 * Cross-platform Ktor JSON client for the HeartGold Reloaded Online Hub API.
 * Works identically on Android, iOS, and Desktop without platform-specific HTTP glue.
 */
object OnlineHubClient {
    var baseUrl: String = DEFAULT_ONLINE_HUB_URL
    /** Persistent PokeFlower account ID linking multiple trainers (HgReloaded + Boundless Black 2) under one profile. */
    var accountId: String = ""
    private var deviceAccountId: String = ""
    private var boundPrefs: Prefs? = null

    /** Live global online count updated passively by health / heartbeat / lobby / overworld sync responses. */
    var liveOnlineCount by mutableStateOf<Int?>(null)
    var discordOAuthEnabled by mutableStateOf(false)
    /** Local save's WFC GameSpy/DWC Principal ID & formatted 12-digit Friend Code (when available). */
    var localDwcPid by mutableStateOf(0L)
    var localFriendCode by mutableStateOf("")

    /** Reactive signed-in account state (persisted in [Prefs] when [authRememberMe] is true). */
    var authToken by mutableStateOf("")
    var authUsername by mutableStateOf("")
    var authDiscordName by mutableStateOf("")
    var authRememberMe by mutableStateOf(true)
    var authProfile by mutableStateOf<HubAccountProfile?>(null)
    val isSignedIn: Boolean get() = authToken.isNotBlank() && authUsername.isNotBlank()

    fun bindPrefs(prefs: Prefs) {
        boundPrefs = prefs
        OnlineTelemetryTracker.bindPrefs(prefs)
        deviceAccountId = prefs.pokeflowerAccountId
        val remember = prefs.pokeflowerAuthRemember
        authRememberMe = remember
        val savedTok = prefs.pokeflowerAuthToken
        val savedAcct = prefs.pokeflowerAuthAccountId
        val savedUser = prefs.pokeflowerAuthUsername
        if (remember && !savedTok.isNullOrBlank() && !savedAcct.isNullOrBlank()) {
            authToken = savedTok
            authUsername = savedUser.orEmpty()
            authDiscordName = prefs.pokeflowerAuthDiscordName.orEmpty()
            accountId = savedAcct
        } else {
            authToken = ""
            authUsername = ""
            authDiscordName = ""
            authProfile = null
            accountId = deviceAccountId
            if (!remember) {
                prefs.pokeflowerAuthToken = null
                prefs.pokeflowerAuthUsername = null
                prefs.pokeflowerAuthAccountId = null
                prefs.pokeflowerAuthDiscordName = null
            }
        }
    }

    fun applyLogin(token: String, profile: HubAccountProfile, rememberMe: Boolean) {
        authToken = token
        authUsername = profile.account.username.ifBlank { profile.account.displayName }
        authDiscordName = profile.account.discordUsername
        authRememberMe = rememberMe
        authProfile = profile
        accountId = profile.account.accountId.ifBlank { accountId }
        val p = boundPrefs ?: return
        p.pokeflowerAuthRemember = rememberMe
        if (rememberMe) {
            p.pokeflowerAuthToken = token
            p.pokeflowerAuthUsername = authUsername
            p.pokeflowerAuthAccountId = accountId
            p.pokeflowerAuthDiscordName = authDiscordName.ifBlank { null }
        } else {
            p.pokeflowerAuthToken = null
            p.pokeflowerAuthUsername = null
            p.pokeflowerAuthAccountId = null
            p.pokeflowerAuthDiscordName = null
        }
    }

    fun setRememberMePref(remember: Boolean) {
        authRememberMe = remember
        val p = boundPrefs ?: return
        p.pokeflowerAuthRemember = remember
        if (remember && isSignedIn) {
            p.pokeflowerAuthToken = authToken
            p.pokeflowerAuthUsername = authUsername
            p.pokeflowerAuthAccountId = accountId
            p.pokeflowerAuthDiscordName = authDiscordName.ifBlank { null }
        } else if (!remember) {
            p.pokeflowerAuthToken = null
            p.pokeflowerAuthUsername = null
            p.pokeflowerAuthAccountId = null
            p.pokeflowerAuthDiscordName = null
        }
    }

    fun signOutLocal() {
        authToken = ""
        authUsername = ""
        authDiscordName = ""
        authProfile = null
        val p = boundPrefs
        if (p != null) {
            p.pokeflowerAuthToken = null
            p.pokeflowerAuthUsername = null
            p.pokeflowerAuthAccountId = null
            p.pokeflowerAuthDiscordName = null
            accountId = p.pokeflowerAccountId
        } else if (deviceAccountId.isNotBlank()) {
            accountId = deviceAccountId
        }
    }

    private val client by lazy {
        HttpClient {
            install(HttpTimeout) {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 10_000
                socketTimeoutMillis = 10_000
            }
        }
    }

    /** Hub game identifier for the running ROM (`hgreloaded`, `boundless_black2`, or `quetzal`). */
    fun gameIdFor(snapshot: SnapshotView): String = when (snapshot.game) {
        GameKind.BLACK2, GameKind.WHITE2, GameKind.BLACK, GameKind.WHITE -> HubGameId.BOUNDLESS_BLACK2
        GameKind.QUETZAL -> HubGameId.QUETZAL
        else -> HubGameId.HGRELOADED
    }

    /** Stable trainer identifier derived from game + live save Trainer ID + Name. */
    fun playerIdFor(snapshot: SnapshotView): String {
        val tid = snapshot.trainerId
        val rawName = (snapshot.trainerName ?: "Trainer")
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .ifEmpty { "trainer" }
        val prefix = when (gameIdFor(snapshot)) {
            HubGameId.BOUNDLESS_BLACK2 -> "bb2"
            HubGameId.QUETZAL -> "qtz"
            else -> "hgrl"
        }
        return "${prefix}_${tid}_$rawName"
    }

    fun trainerNameFor(snapshot: SnapshotView): String =
        snapshot.trainerName?.takeIf { it.isNotBlank() } ?: "Trainer"

    fun badgesMaskFor(snapshot: SnapshotView): Int = snapshot.badgesMask and 0xFFFFFF

    fun partySummaries(party: List<MonView>): List<HubMonSummary> = party.take(6).map { m ->
        HubMonSummary(
            species = m.species,
            name = m.name,
            level = m.level,
            shiny = m.shiny,
            moves = m.moves.map { it.name }.take(4),
        )
    }

    /** Total shinies owned across live party and PC boxes (eggs excluded). */
    fun totalShiniesFor(snapshot: SnapshotView): Int {
        val partyShinies = snapshot.party.count { it.shiny }
        val boxShinies = snapshot.pcBoxes?.boxes?.sumOf { box ->
            box.mons.count { it?.shiny == true }
        } ?: 0
        return partyShinies + boxShinies
    }

    /**
     * Build a [HubPlayer] from the live [SnapshotView], merged with any server-side [serverSelf]
     * stats (battle W/L, streaks, trades, E4 clears, rank, card) so local stat comparisons always
     * reflect up-to-the-second live badges, party, Pokédex, shinies, and playtime.
     */
    fun localPlayerFromSnapshot(snapshot: SnapshotView, serverSelf: HubPlayer? = null): HubPlayer {
        val mask = badgesMaskFor(snapshot)
        val count = mask.countOneBits()
        val caught = snapshot.pokedex?.caught?.size ?: serverSelf?.pokedexCaught ?: 0
        val seen = snapshot.pokedex?.seen?.size ?: serverSelf?.pokedexSeen ?: 0
        val liveShinies = totalShiniesFor(snapshot)
        val liveParty = partySummaries(snapshot.party)
        return HubPlayer(
            playerId = playerIdFor(snapshot),
            gameId = gameIdFor(snapshot),
            accountId = accountId.ifBlank { serverSelf?.accountId.orEmpty() },
            trainerName = trainerNameFor(snapshot),
            trainerId = snapshot.trainerId.takeIf { it != 0 } ?: (serverSelf?.trainerId ?: 0),
            badgesMask = if (mask != 0) mask else (serverSelf?.badgesMask ?: 0),
            badgeCount = maxOf(count, serverSelf?.badgeCount ?: 0),
            pokedexCaught = maxOf(caught, serverSelf?.pokedexCaught ?: 0),
            pokedexSeen = maxOf(seen, serverSelf?.pokedexSeen ?: 0),
            playMinutes = maxOf(snapshot.playMinutes, serverSelf?.playMinutes ?: 0),
            currentLocation = snapshot.location.mapSecName.ifBlank { serverSelf?.currentLocation.orEmpty() },
            status = if (snapshot.inBattle) "IN_BATTLE" else (serverSelf?.status ?: "ONLINE"),
            online = true,
            battleWins = serverSelf?.battleWins ?: 0,
            battleLosses = serverSelf?.battleLosses ?: 0,
            winStreak = serverSelf?.winStreak ?: 0,
            bestStreak = serverSelf?.bestStreak ?: 0,
            tradesCompleted = serverSelf?.tradesCompleted ?: 0,
            shiniesCaught = maxOf(liveShinies, serverSelf?.shiniesCaught ?: 0),
            gymClearsRecorded = serverSelf?.gymClearsRecorded ?: 0,
            e4Clears = serverSelf?.e4Clears ?: 0,
            e4BestMoves = serverSelf?.e4BestMoves ?: 0,
            friendCode = localFriendCode.ifBlank { serverSelf?.friendCode.orEmpty() },
            rank = serverSelf?.rank ?: 0,
            gender = snapshot.playerGender.takeIf { it >= 0 } ?: (serverSelf?.gender ?: 0),
            party = liveParty.ifEmpty { serverSelf?.party.orEmpty() },
            card = serverSelf?.card ?: HubTrainerCard(
                template = when (gameIdFor(snapshot)) {
                    HubGameId.BOUNDLESS_BLACK2 -> "MODERN_BW2"
                    HubGameId.QUETZAL -> "HOENN_EMERALD"
                    else -> "CLASSIC_HGSS"
                },
                theme = when (gameIdFor(snapshot)) {
                    HubGameId.BOUNDLESS_BLACK2 -> "BOUNDLESS"
                    HubGameId.QUETZAL -> "EMERALD"
                    else -> "HEARTGOLD"
                },
            ),
        )
    }

    private fun JsonObject.str(k: String, d: String = ""): String =
        (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: d

    private fun JsonObject.int(k: String, d: Int = 0): Int =
        (this[k] as? JsonPrimitive)?.intOrNull ?: d

    private fun JsonObject.lng(k: String, d: Long = 0L): Long =
        (this[k] as? JsonPrimitive)?.longOrNull ?: d

    private fun JsonObject.bool(k: String, d: Boolean = false): Boolean =
        (this[k] as? JsonPrimitive)?.booleanOrNull ?: d

    private fun parseMon(o: JsonObject): HubMonSummary = HubMonSummary(
        species = o.int("species"),
        name = o.str("name", "#${o.int("species")}"),
        level = o.int("level", 1),
        shiny = o.bool("shiny"),
        moves = (o["moves"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
    )

    private fun parseCard(o: JsonObject?, gameId: String): HubTrainerCard {
        val defTheme = when (gameId) {
            HubGameId.BOUNDLESS_BLACK2 -> "BOUNDLESS"
            HubGameId.QUETZAL -> "EMERALD"
            else -> "HEARTGOLD"
        }
        val defTemplate = when (gameId) {
            HubGameId.BOUNDLESS_BLACK2 -> "MODERN_BW2"
            HubGameId.QUETZAL -> "HOENN_EMERALD"
            else -> "CLASSIC_HGSS"
        }
        if (o == null || o.isEmpty()) return HubTrainerCard(template = defTemplate, theme = defTheme)
        return HubTrainerCard(
            template = o.str("template", defTemplate),
            theme = o.str("theme", defTheme),
            avatar = o.str("avatar", "POKEFLOWER"),
            avatarSource = o.str("avatar_source", "AUTO"),
            playerSpriteId = o.int("player_sprite_id", -1),
            trainerClass = o.str("trainer_class", "Ace Trainer"),
            favoriteType = o.str("favorite_type", "FIRE"),
            motto = o.str("motto", ""),
        )
    }

    private fun parsePlayer(o: JsonObject): HubPlayer {
        val gId = o.str("game_id", HubGameId.HGRELOADED)
        val mask = o.int("badges_mask") and 0xFFFFFF
        val parsedBadgeCount = o.int("badge_count")
        val resolvedBadgeCount = if (parsedBadgeCount > 0) parsedBadgeCount else mask.countOneBits()
        return HubPlayer(
            playerId = o.str("player_id"),
            gameId = gId,
            accountId = o.str("account_id"),
            trainerName = o.str("trainer_name", "Trainer"),
            trainerId = o.int("trainer_id"),
            badgesMask = mask,
            badgeCount = resolvedBadgeCount,
            pokedexCaught = o.int("pokedex_caught"),
            pokedexSeen = o.int("pokedex_seen"),
            playMinutes = o.int("play_minutes"),
            currentLocation = o.str("current_location"),
            status = o.str("status", "ONLINE"),
            online = o.bool("online", true),
            battleWins = o.int("battle_wins"),
            battleLosses = o.int("battle_losses"),
            winStreak = o.int("win_streak"),
            bestStreak = o.int("best_streak"),
            tradesCompleted = o.int("trades_completed"),
            shiniesCaught = o.int("shinies_caught"),
            gymClearsRecorded = o.int("gym_clears_recorded"),
            e4Clears = o.int("e4_clears"),
            e4BestMoves = o.int("e4_best_moves"),
            friendCode = o.str("friend_code"),
            rank = o.int("rank"),
            gender = o.int("gender"),
            party = (o["party"] as? JsonArray)?.mapNotNull { runCatching { parseMon(it.jsonObject) }.getOrNull() }.orEmpty(),
            card = parseCard(o["card"] as? JsonObject, gId),
            clientKind = o.str("client_kind", "pokeflower"),
            dwcPid = o.lng("dwc_pid") and 0xFFFFFFFFL,
            wfcCapable = o.bool("wfc_capable", false),
        )
    }

    private suspend fun getJson(path: String): JsonObject {
        val raw: String = client.get(baseUrl.trimEnd('/') + path).body()
        return Json.parseToJsonElement(raw).jsonObject
    }

    private suspend fun getJsonWithStatus(path: String, bearer: String = ""): Pair<Int, JsonObject> {
        val resp = client.get(baseUrl.trimEnd('/') + path) {
            if (bearer.isNotBlank()) header("Authorization", "Bearer $bearer")
        }
        val raw: String = resp.body()
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrDefault(buildJsonObject {})
        return resp.status.value to obj
    }

    private suspend fun postJson(path: String, body: JsonObject): JsonObject {
        val raw: String = client.post(baseUrl.trimEnd('/') + path) {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }.body()
        return Json.parseToJsonElement(raw).jsonObject
    }

    private suspend fun postJsonWithStatus(path: String, body: JsonObject): Pair<Int, JsonObject> {
        val resp = client.post(baseUrl.trimEnd('/') + path) {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        val raw: String = resp.body()
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrDefault(buildJsonObject {})
        return resp.status.value to obj
    }

    suspend fun health(): HubHealth {
        val o = getJson("/api/v1/health")
        val serverRomVer = o.int("latest_hgr_rom_version")
        val online = o.int("online_count")
        val dcEnabled = o.bool("discord_oauth_enabled")
        liveOnlineCount = online
        discordOAuthEnabled = dcEnabled
        return HubHealth(
            onlineCount = online,
            totalTrainers = o.int("total_trainers"),
            gtsOpen = o.int("gts_open"),
            wonderPool = o.int("wonder_pool"),
            activeTradeRooms = o.int("active_trade_rooms"),
            latestHgrRomVersion = if (serverRomVer > 0) serverRomVer else OnlineDexNavBridge.LATEST_HGR_ROM_VERSION,
            discordOAuthEnabled = dcEnabled,
        )
    }

    suspend fun heartbeat(
        snapshot: SnapshotView,
        status: String = "ONLINE",
        newGymClears: List<Pair<Int, List<HubMonSummary>>> = emptyList(),
        newElite4Clear: Pair<Int, List<HubMonSummary>>? = null,
        gymClearSubmissions: List<HubGymClearSubmission> = emptyList(),
        friendCode: String = "",
    ): HubHeartbeatResult {
        val party = partySummaries(snapshot.party)
        val shinies = totalShiniesFor(snapshot)
        val gameId = gameIdFor(snapshot)
        val allGymClears = buildList {
            addAll(gymClearSubmissions)
            newGymClears.forEach { (idx, team) ->
                if (none { it.badgeIndex == idx }) {
                    add(HubGymClearSubmission(idx, team, snapshot.playMinutes, 0L))
                }
            }
        }
        val payload = buildJsonObject {
            put("player_id", playerIdFor(snapshot))
            put("game_id", gameId)
            if (accountId.isNotBlank()) put("account_id", accountId)
            put("trainer_name", trainerNameFor(snapshot))
            put("trainer_id", snapshot.trainerId)
            put("gender", snapshot.playerGender.coerceAtLeast(0))
            put("badges_mask", badgesMaskFor(snapshot))
            put("pokedex_caught", snapshot.pokedex?.caught?.size ?: 0)
            put("pokedex_seen", snapshot.pokedex?.seen?.size ?: 0)
            put("play_minutes", snapshot.playMinutes)
            put("money", snapshot.money ?: 0L)
            put("current_location", snapshot.location.mapSecName)
            put("status", if (snapshot.inBattle) "IN_BATTLE" else status)
            put("shinies_caught", shinies)
            val fc = friendCode.ifBlank { localFriendCode }
            if (fc.isNotBlank()) put("friend_code", fc)
            put("party", buildJsonArray {
                party.forEach { m ->
                    add(buildJsonObject {
                        put("species", m.species)
                        put("name", m.name)
                        put("level", m.level)
                        put("shiny", m.shiny)
                        put("moves", buildJsonArray { m.moves.forEach { add(JsonPrimitive(it)) } })
                    })
                }
            })
            if (allGymClears.isNotEmpty()) {
                put("gym_clears", buildJsonArray {
                    allGymClears.forEach { gc ->
                        add(buildJsonObject {
                            put("badge_index", gc.badgeIndex)
                            if (gc.playMinutes > 0) put("play_minutes", gc.playMinutes)
                            if (gc.clearedAt > 0L) put("cleared_at", gc.clearedAt)
                            put("team", buildJsonArray {
                                gc.team.forEach { m ->
                                    add(buildJsonObject {
                                        put("species", m.species)
                                        put("name", m.name)
                                        put("level", m.level)
                                        put("shiny", m.shiny)
                                        put("moves", buildJsonArray { m.moves.forEach { add(JsonPrimitive(it)) } })
                                    })
                                }
                            })
                        })
                    }
                })
            }
            if (newElite4Clear != null) {
                val (movesUsed, e4Team) = newElite4Clear
                put("elite4_clear", buildJsonObject {
                    put("moves_used", movesUsed)
                    put("team", buildJsonArray {
                        e4Team.forEach { m ->
                            add(buildJsonObject {
                                put("species", m.species)
                                put("name", m.name)
                                put("level", m.level)
                                put("shiny", m.shiny)
                                put("moves", buildJsonArray { m.moves.forEach { add(JsonPrimitive(it)) } })
                            })
                        }
                    })
                })
            }
        }
        val res = postJson("/api/v1/heartbeat", payload)
        val onlineOpt = (res["online_count"] as? JsonPrimitive)?.intOrNull
        if (onlineOpt != null) liveOnlineCount = onlineOpt
        return HubHeartbeatResult(
            inboxCount = res.int("inbox_count"),
            pendingBattles = res.int("pending_battles"),
            onlineCount = onlineOpt,
        )
    }

    suspend fun fetchLobby(playerId: String): HubLobbyState {
        val o = getJson("/api/v1/lobby?player_id=$playerId")
        val players = (o["players"] as? JsonArray)?.mapNotNull { runCatching { parsePlayer(it.jsonObject) }.getOrNull() }.orEmpty()
        val chat = (o["chat"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val m = el.jsonObject
                HubChatMessage(
                    id = m.int("id"),
                    playerId = m.str("player_id"),
                    trainerName = m.str("trainer_name", "Trainer"),
                    badgeCount = m.int("badge_count"),
                    message = m.str("message"),
                    createdAt = m.lng("created_at"),
                )
            }.getOrNull()
        }.orEmpty()
        val challenges = (o["challenges"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val c = el.jsonObject
                HubBattleChallenge(
                    id = c.int("id"),
                    fromId = c.str("from_id"),
                    fromName = c.str("from_name"),
                    fromFc = c.str("from_fc"),
                    toId = c.str("to_id"),
                    toName = c.str("to_name"),
                    toFc = c.str("to_fc"),
                    format = c.str("format", "SINGLES"),
                    levelRule = c.str("level_rule", "LV50"),
                    status = c.str("status", "PENDING"),
                )
            }.getOrNull()
        }.orEmpty()
        if (liveOnlineCount == null) {
            liveOnlineCount = players.count { it.online }
        }
        return HubLobbyState(players = players, chat = chat, challenges = challenges)
    }

    suspend fun postChat(playerId: String, trainerName: String, message: String): Boolean {
        val res = postJson("/api/v1/chat", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("message", message)
        })
        return res.bool("ok")
    }

    suspend fun fetchLeaderboard(sort: String = "badges", game: String = ""): List<HubPlayer> {
        val gq = if (game.isNotBlank() && game != "all") "&game=$game" else ""
        val o = getJson("/api/v1/leaderboard?sort=$sort&limit=50$gq")
        return (o["entries"] as? JsonArray)?.mapNotNull { runCatching { parsePlayer(it.jsonObject) }.getOrNull() }.orEmpty()
    }

    private fun parseSingleProfile(o: JsonObject): HubPlayerProfile {
        val player = parsePlayer(o["player"]!!.jsonObject)
        val clears = (o["gym_clears"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val c = el.jsonObject
                HubGymClear(
                    badgeIndex = c.int("badge_index"),
                    badgeName = c.str("badge_name"),
                    gymLeader = c.str("gym_leader"),
                    region = c.str("region"),
                    clearedAt = c.lng("cleared_at"),
                    playMinutes = c.int("play_minutes"),
                    team = (c["team"] as? JsonArray)?.mapNotNull { runCatching { parseMon(it.jsonObject) }.getOrNull() }.orEmpty(),
                    avgLevel = c.int("avg_level"),
                )
            }.getOrNull()
        }.orEmpty()
        val e4Clears = (o["elite4_clears"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val c = el.jsonObject
                HubElite4Clear(
                    clearNumber = c.int("clear_number", 1),
                    movesUsed = c.int("moves_used"),
                    avgLevel = c.int("avg_level"),
                    clearedAt = c.lng("cleared_at"),
                    playMinutes = c.int("play_minutes"),
                    team = (c["team"] as? JsonArray)?.mapNotNull { runCatching { parseMon(it.jsonObject) }.getOrNull() }.orEmpty(),
                )
            }.getOrNull()
        }.orEmpty()
        return HubPlayerProfile(player = player, gymClears = clears, elite4Clears = e4Clears)
    }

    suspend fun fetchPlayerProfile(playerId: String): HubPlayerProfile? {
        val o = getJson("/api/v1/player/$playerId")
        if (!o.bool("ok")) return null
        val primary = parseSingleProfile(o)
        val linked = (o["linked_trainers"] as? JsonArray)?.mapNotNull { el ->
            runCatching { parseSingleProfile(el.jsonObject) }.getOrNull()
        }.orEmpty().ifEmpty { listOf(primary) }
        return primary.copy(linkedTrainers = linked)
    }

    suspend fun updateTrainerCard(playerId: String, card: HubTrainerCard): HubTrainerCard? {
        val res = postJson("/api/v1/player/card", buildJsonObject {
            put("player_id", playerId)
            put("card", buildJsonObject {
                put("template", card.template)
                put("theme", card.theme)
                put("avatar", card.avatar)
                put("avatar_source", card.avatarSource)
                put("player_sprite_id", card.playerSpriteId)
                put("trainer_class", card.trainerClass)
                put("favorite_type", card.favoriteType)
                put("motto", card.motto)
            })
        })
        if (!res.bool("ok")) return null
        return parseCard(res["card"] as? JsonObject, HubGameId.HGRELOADED)
    }

    suspend fun fetchGts(shinyOnly: Boolean = false): List<HubGtsListing> {
        val q = if (shinyOnly) "?shiny=1" else ""
        val o = getJson("/api/v1/gts$q")
        return (o["listings"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val r = el.jsonObject
                HubGtsListing(
                    id = r.int("id"),
                    sellerId = r.str("seller_id"),
                    sellerName = r.str("seller_name"),
                    sourceGame = r.str("source_game", HubGameId.HGRELOADED),
                    species = r.int("species"),
                    form = r.int("form"),
                    level = r.int("level", 1),
                    shiny = r.bool("shiny"),
                    nickname = r.str("nickname"),
                    abilityName = r.str("ability_name"),
                    natureName = r.str("nature_name"),
                    moves = (r["moves"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
                    wantSpecies = r.int("want_species"),
                    wantMinLevel = r.int("want_min_level", 1),
                    wantMaxLevel = r.int("want_max_level", 100),
                    note = r.str("note"),
                )
            }.getOrNull()
        }.orEmpty()
    }

    suspend fun fetchInbox(playerId: String): List<HubInboxItem> {
        val o = getJson("/api/v1/gts/inbox?player_id=$playerId")
        return (o["items"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val r = el.jsonObject
                HubInboxItem(
                    id = r.int("id"),
                    source = r.str("source", "GTS"),
                    sourceGame = r.str("source_game", HubGameId.HGRELOADED),
                    fromName = r.str("from_name"),
                    species = r.int("species"),
                    level = r.int("level", 1),
                    shiny = r.bool("shiny"),
                    nickname = r.str("nickname"),
                )
            }.getOrNull()
        }.orEmpty()
    }

    suspend fun battleChallenge(fromId: String, toId: String, format: String = "SINGLES", levelRule: String = "LV50"): Boolean {
        val res = postJson("/api/v1/battle/challenge", buildJsonObject {
            put("from_id", fromId)
            put("to_id", toId)
            put("format", format)
            put("level_rule", levelRule)
        })
        return res.bool("ok")
    }

    suspend fun battleRespond(challengeId: Int, playerId: String, accept: Boolean): Boolean {
        val res = postJson("/api/v1/battle/respond", buildJsonObject {
            put("challenge_id", challengeId)
            put("player_id", playerId)
            put("accept", accept)
        })
        return res.bool("ok")
    }

    suspend fun battleReport(challengeId: Int, winnerId: String): Boolean {
        val res = postJson("/api/v1/battle/report", buildJsonObject {
            put("challenge_id", challengeId)
            put("winner_id", winnerId)
        })
        return res.bool("ok")
    }

    private fun parseBattleSession(o: JsonObject): HubBattleSession? {
        if (!o.bool("ok")) return null
        val oppParty = (o["opponent_party_pk4"] as? JsonArray)?.mapNotNull { el ->
            decodePk4((el as? JsonPrimitive)?.content)
        }.orEmpty()
        val turnObj = o["turn"] as? JsonObject
        return HubBattleSession(
            challengeId = o.int("challenge_id"),
            status = o.str("status"),
            isHost = o.bool("is_host"),
            hostId = o.str("host_id"),
            guestId = o.str("guest_id"),
            format = o.str("format", "SINGLES"),
            levelRule = o.str("level_rule", "LV50"),
            baseSeed = o.lng("base_seed") and 0xFFFFFFFFL,
            hostReady = o.bool("host_ready"),
            guestReady = o.bool("guest_ready"),
            opponentName = o.str("opponent_name", "Rival"),
            oppPartyPk4 = oppParty,
            winnerId = o.str("winner_id").ifEmpty { null },
            turnReady = turnObj?.bool("both_ready") ?: false,
            turnSeed = (turnObj?.lng("turn_seed") ?: 0L) and 0xFFFFFFFFL,
            remoteActionHex = turnObj?.str("remote_action").orEmpty(),
        )
    }

    suspend fun battleSessionReady(
        challengeId: Int,
        playerId: String,
        trainerName: String,
        partyPk4: List<ByteArray>,
    ): HubBattleSession? {
        val res = postJson("/api/v1/battle/session/ready", buildJsonObject {
            put("challenge_id", challengeId)
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("party_pk4", buildJsonArray {
                partyPk4.take(6).forEach { add(JsonPrimitive(encodePk4(it))) }
            })
        })
        return parseBattleSession(res)
    }

    suspend fun battleSessionPoll(
        challengeId: Int,
        playerId: String,
        turn: Int? = null,
        subTurn: Int? = null,
    ): HubBattleSession? {
        val q = buildString {
            append("?player_id=").append(playerId)
            if (turn != null && subTurn != null) {
                append("&turn=").append(turn).append("&sub_turn=").append(subTurn)
            }
        }
        val res = getJson("/api/v1/battle/session/$challengeId$q")
        return parseBattleSession(res)
    }

    suspend fun battleSessionAction(
        challengeId: Int,
        playerId: String,
        turn: Int,
        subTurn: Int,
        actionHex: String,
    ): HubBattleTurnResult {
        val res = postJson("/api/v1/battle/session/$challengeId/action", buildJsonObject {
            put("player_id", playerId)
            put("turn", turn)
            put("sub_turn", subTurn)
            put("action_hex", actionHex)
        })
        return HubBattleTurnResult(
            ok = res.bool("ok"),
            status = res.str("status"),
            bothReady = res.bool("both_ready"),
            remoteActionHex = res.str("remote_action"),
            turnSeed = res.lng("turn_seed") and 0xFFFFFFFFL,
        )
    }

    suspend fun battleSessionFinish(challengeId: Int, playerId: String, winnerId: String): Boolean {
        val res = postJson("/api/v1/battle/session/$challengeId/finish", buildJsonObject {
            put("player_id", playerId)
            put("winner_id", winnerId)
        })
        return res.bool("ok")
    }

    suspend fun battleSessionCancel(challengeId: Int, playerId: String): Boolean {
        val res = postJson("/api/v1/battle/session/$challengeId/cancel", buildJsonObject {
            put("player_id", playerId)
        })
        return res.bool("ok")
    }

    suspend fun tradeCreate(playerId: String, trainerName: String): String? {
        val res = postJson("/api/v1/trade/create", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
        })
        return if (res.bool("ok")) res.str("code").ifEmpty { null } else null
    }

    suspend fun tradeJoin(code: String, playerId: String, trainerName: String): HubTradeRoom? {
        val res = postJson("/api/v1/trade/join", buildJsonObject {
            put("code", code.trim().uppercase())
            put("player_id", playerId)
            put("trainer_name", trainerName)
        })
        return parseTradeRoom(res)
    }

    suspend fun tradeState(code: String, playerId: String): HubTradeRoom? {
        val res = getJson("/api/v1/trade/${code.trim().uppercase()}?player_id=$playerId")
        return parseTradeRoom(res)
    }

    suspend fun tradeCancel(code: String, playerId: String): Boolean {
        val res = postJson("/api/v1/trade/${code.trim().uppercase()}/cancel", buildJsonObject {
            put("player_id", playerId)
        })
        return res.bool("ok")
    }

    fun encodePk4(bytes: ByteArray): String = bytes.toByteString().base64()
    fun decodePk4(b64: String?): ByteArray? = b64?.takeIf { it.isNotBlank() }?.decodeBase64()?.toByteArray()

    suspend fun gtsDeposit(
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        wantSpecies: Int = 0,
        note: String = "",
        sourceGame: String = HubGameId.HGRELOADED,
    ): Boolean {
        val res = postJson("/api/v1/gts/deposit", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("held_item", mon.heldItem)
            put("pk4_b64", encodePk4(pk4))
            put("want_species", wantSpecies)
            put("want_min_level", 1)
            put("want_max_level", 100)
            put("note", note)
        })
        return res.bool("ok")
    }

    suspend fun gtsTrade(
        listingId: Int,
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
    ): HubGtsTradeResult {
        val res = postJson("/api/v1/gts/trade", buildJsonObject {
            put("listing_id", listingId)
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("pk4_b64", encodePk4(pk4))
        })
        return HubGtsTradeResult(
            ok = res.bool("ok"),
            receivedPk4 = decodePk4(res.str("received_pk4_b64")),
            sourceGame = res.str("source_game", HubGameId.HGRELOADED),
            species = res.int("species"),
            fromName = res.str("from_name"),
            error = res.str("error").ifEmpty { null },
        )
    }

    suspend fun gtsCancel(listingId: Int, playerId: String): HubClaimResult? {
        val res = postJson("/api/v1/gts/cancel", buildJsonObject {
            put("listing_id", listingId)
            put("player_id", playerId)
        })
        val raw = if (res.bool("ok")) decodePk4(res.str("returned_pk4_b64")) else null
        return raw?.let { HubClaimResult(it, res.str("source_game", HubGameId.HGRELOADED)) }
    }

    suspend fun claimInbox(inboxId: Int, playerId: String): HubClaimResult? {
        val res = postJson("/api/v1/gts/claim", buildJsonObject {
            put("inbox_id", inboxId)
            put("player_id", playerId)
        })
        val raw = if (res.bool("ok")) decodePk4(res.str("pk4_b64")) else null
        return raw?.let { HubClaimResult(it, res.str("source_game", HubGameId.HGRELOADED)) }
    }

    suspend fun wonderSubmit(
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
    ): HubWonderResult {
        val res = postJson("/api/v1/wonder/submit", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("pk4_b64", encodePk4(pk4))
        })
        return HubWonderResult(
            ok = res.bool("ok"),
            matched = res.bool("matched"),
            receivedPk4 = decodePk4(res.str("received_pk4_b64")),
            sourceGame = res.str("source_game", HubGameId.HGRELOADED),
            species = res.int("species"),
            level = res.int("level", 1),
            fromName = res.str("from_name"),
        )
    }

    suspend fun tradeOffer(
        code: String,
        playerId: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
    ): HubTradeRoom? {
        val res = postJson("/api/v1/trade/${code.trim().uppercase()}/offer", buildJsonObject {
            put("player_id", playerId)
            put("source_game", sourceGame)
            put("pk4_b64", encodePk4(pk4))
            put("offer", buildJsonObject {
                put("species", mon.species)
                put("name", mon.nickname.ifBlank { speciesName(mon.species) })
                put("level", mon.level)
                put("shiny", mon.shiny)
            })
        })
        return parseTradeRoom(res)
    }

    suspend fun tradeConfirm(code: String, playerId: String): HubTradeRoom? {
        val res = postJson("/api/v1/trade/${code.trim().uppercase()}/confirm", buildJsonObject {
            put("player_id", playerId)
        })
        return parseTradeRoom(res)
    }

    private fun parseTradeRoom(res: JsonObject): HubTradeRoom? {
        if (!res.bool("ok")) return null
        val r = res["room"] as? JsonObject ?: return null
        return HubTradeRoom(
            code = r.str("code"),
            status = r.str("status"),
            hostId = r.str("host_id"),
            hostName = r.str("host_name"),
            guestId = r.str("guest_id").ifEmpty { null },
            guestName = r.str("guest_name").ifEmpty { null },
            hostOffer = (r["host_offer"] as? JsonObject)?.let(::parseMon),
            guestOffer = (r["guest_offer"] as? JsonObject)?.let(::parseMon),
            hostConfirmed = r.bool("host_confirmed"),
            guestConfirmed = r.bool("guest_confirmed"),
            receivedPk4B64 = r.str("received_pk4_b64").ifEmpty { null },
            receivedSourceGame = r.str("received_source_game").ifEmpty { null },
        )
    }

    // ---- PF-3A: Cross-Game PokeStore (HgReloaded <-> Boundless Black 2) ----

    suspend fun bankList(playerId: String): List<HubBankMon> {
        val res = getJson("/api/v1/bank?player_id=$playerId")
        if (!res.bool("ok")) return emptyList()
        val arr = res["mons"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            HubBankMon(
                id = o.int("id"),
                sourceGame = o.str("source_game", HubGameId.HGRELOADED),
                species = o.int("species"),
                form = o.int("form"),
                level = o.int("level", 1),
                shiny = o.bool("shiny"),
                nickname = o.str("nickname"),
                heldItem = o.int("held_item"),
                legalStatus = o.str("legal_status", "UNCHECKED"),
            )
        }
    }

    suspend fun bankDeposit(
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
        legalStatus: String = "UNCHECKED",
    ): Boolean {
        val res = postJson("/api/v1/bank/deposit", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("held_item", mon.heldItem)
            put("legal_status", legalStatus)
            put("pk4_b64", encodePk4(pk4))
        })
        return res.bool("ok")
    }

    suspend fun bankWithdraw(bankId: Int, playerId: String): HubClaimResult? {
        val res = postJson("/api/v1/bank/withdraw", buildJsonObject {
            put("bank_id", bankId)
            put("player_id", playerId)
        })
        val raw = if (res.bool("ok")) decodePk4(res.str("pk4_b64")) else null
        return raw?.let { HubClaimResult(it, res.str("source_game", HubGameId.HGRELOADED)) }
    }

    // ---- Experimental Phase 2: PFO1 Overworld Multiplayer (in-memory, 12s TTL) ----

    suspend fun overworldSync(
        playerId: String,
        trainerName: String,
        gameId: String = HubGameId.HGRELOADED,
        mapId: Int,
        x: Int,
        z: Int,
        facing: Int,
        state: Int,
        gender: Int,
        spriteTag: Int = 0,
        followerSpecies: Int = 0,
        followerForm: Int = 0,
        followerShiny: Boolean = false,
        followerSpriteTag: Int = 0,
        followerX: Int = 0,
        followerZ: Int = 0,
        followerFacing: Int = 0,
        clientKind: String = "pokeflower",
        dwcPid: Long = 0L,
        friendCode: String = "",
        wfcCapable: Boolean = false,
        inviteTargetHash: Long = 0L,
        inviteAction: Int = 0,
    ): HubOverworldSyncResult {
        val res = postJson("/api/v1/overworld/sync", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("game_id", gameId)
            put("map_id", mapId)
            put("x", x)
            put("z", z)
            put("facing", facing)
            put("state", state)
            put("gender", gender)
            put("sprite_tag", spriteTag)
            put("client_kind", clientKind)
            if (dwcPid > 0L) put("dwc_pid", dwcPid and 0xFFFFFFFFL)
            if (friendCode.isNotBlank()) put("friend_code", friendCode)
            put("wfc_capable", wfcCapable)
            if (inviteAction > 0 && inviteTargetHash != 0L) {
                put("invite_target_hash", inviteTargetHash and 0xFFFFFFFFL)
                put("invite_action", inviteAction)
            }
            if (followerSpecies > 0 || followerSpriteTag > 0) {
                put("follower_species", followerSpecies)
                put("follower_form", followerForm)
                put("follower_shiny", followerShiny)
                put("follower_sprite_tag", followerSpriteTag)
                put("follower_x", followerX)
                put("follower_z", followerZ)
                put("follower_facing", followerFacing)
            }
        })
        val onlineOpt = (res["online_count"] as? JsonPrimitive)?.intOrNull
        if (onlineOpt != null) liveOnlineCount = onlineOpt
        if (!res.bool("ok")) {
            return HubOverworldSyncResult(
                ok = false,
                players = emptyList(),
                onlineCount = onlineOpt,
                error = res.str("error").ifEmpty { "Sync rejected" },
            )
        }
        val pendingInvite = (res["pending_invite"] as? JsonObject)?.let { inv ->
            val invSeq = inv.int("inv_seq")
            val invType = inv.int("inv_type")
            if (invSeq > 0 && invType > 0) {
                HubOverworldInvite(
                    fromHash = inv.lng("from_hash") and 0xFFFFFFFFL,
                    fromDwcPid = inv.lng("from_dwc_pid") and 0xFFFFFFFFL,
                    fromName = inv.str("from_name", "Trainer"),
                    invType = invType,
                    invSeq = invSeq,
                )
            } else null
        }
        val arr = res["players"] as? JsonArray ?: return HubOverworldSyncResult(
            ok = true,
            players = emptyList(),
            onlineCount = onlineOpt,
            pendingInvite = pendingInvite,
        )
        val players = arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            HubOverworldPlayer(
                playerId = o.str("player_id"),
                trainerName = o.str("trainer_name", "Trainer"),
                mapId = o.int("map_id"),
                x = o.int("x"),
                z = o.int("z"),
                facing = o.int("facing"),
                state = o.int("state"),
                gender = o.int("gender"),
                spriteTag = o.int("sprite_tag"),
                followerSpecies = o.int("follower_species"),
                followerForm = o.int("follower_form"),
                followerShiny = o.bool("follower_shiny"),
                followerSpriteTag = o.int("follower_sprite_tag"),
                followerX = o.int("follower_x"),
                followerZ = o.int("follower_z"),
                followerFacing = o.int("follower_facing"),
                clientKind = o.str("client_kind", "pokeflower"),
                dwcPid = o.lng("dwc_pid") and 0xFFFFFFFFL,
                friendCode = o.str("friend_code"),
                wfcCapable = o.bool("wfc_capable", false),
            )
        }
        return HubOverworldSyncResult(
            ok = true,
            players = players,
            onlineCount = onlineOpt,
            pendingInvite = pendingInvite,
        )
    }

    // ---- Accounts, Remember Me Sessions, Profile Tracker & Discord OAuth2 ----

    private fun parseAccountProfile(o: JsonObject?): HubAccountProfile? {
        if (o == null) return null
        val accObj = o["account"] as? JsonObject ?: return null
        val sumObj = o["summary"] as? JsonObject ?: buildJsonObject {}
        val acc = HubAccountInfo(
            accountId = accObj.str("account_id"),
            username = accObj.str("username"),
            displayName = accObj.str("display_name", accObj.str("username")),
            discordUsername = accObj.str("discord_username"),
            discordLinked = accObj.bool("discord_linked"),
        )
        val sum = HubAccountSummary(
            trainerCount = sumObj.int("trainer_count"),
            totalBadges = sumObj.int("total_badges"),
            maxBadges = sumObj.int("max_badges"),
            totalWins = sumObj.int("total_wins"),
            totalLosses = sumObj.int("total_losses"),
            bestStreak = sumObj.int("best_streak"),
            totalTrades = sumObj.int("total_trades"),
            totalE4Clears = sumObj.int("total_e4_clears"),
            totalShinies = sumObj.int("total_shinies"),
            totalPokedexCaught = sumObj.int("total_pokedex_caught"),
            totalPlayMinutes = sumObj.int("total_play_minutes"),
            pokestoreCount = sumObj.int("pokestore_count"),
        )
        val trainers = (o["trainers"] as? JsonArray)
            ?.mapNotNull { runCatching { parsePlayer(it.jsonObject) }.getOrNull() }
            .orEmpty()
        return HubAccountProfile(account = acc, summary = sum, trainers = trainers)
    }

    suspend fun authRegister(
        username: String,
        password: String,
        rememberMe: Boolean,
        playerId: String = "",
    ): HubAuthResult {
        val (status, res) = postJsonWithStatus("/api/v1/auth/register", buildJsonObject {
            put("username", username.trim())
            put("password", password)
            put("remember_me", rememberMe)
            if (playerId.isNotBlank()) put("player_id", playerId)
            val dev = deviceAccountId.ifBlank { accountId }
            if (dev.isNotBlank()) put("device_account_id", dev)
        })
        if (!res.bool("ok")) {
            return HubAuthResult(
                ok = false,
                error = res.str("error").ifEmpty { "Registration failed ($status)" },
            )
        }
        val prof = parseAccountProfile(res["profile"] as? JsonObject)
        return HubAuthResult(ok = true, token = res.str("token"), profile = prof)
    }

    suspend fun authLogin(
        username: String,
        password: String,
        rememberMe: Boolean,
        playerId: String = "",
    ): HubAuthResult {
        val (status, res) = postJsonWithStatus("/api/v1/auth/login", buildJsonObject {
            put("username", username.trim())
            put("password", password)
            put("remember_me", rememberMe)
            if (playerId.isNotBlank()) put("player_id", playerId)
            val dev = deviceAccountId.ifBlank { accountId }
            if (dev.isNotBlank()) put("device_account_id", dev)
        })
        if (!res.bool("ok")) {
            return HubAuthResult(
                ok = false,
                error = res.str("error").ifEmpty { "Sign-in failed ($status)" },
            )
        }
        val prof = parseAccountProfile(res["profile"] as? JsonObject)
        return HubAuthResult(ok = true, token = res.str("token"), profile = prof)
    }

    suspend fun authMe(token: String = authToken, playerId: String = ""): HubAuthResult {
        if (token.isBlank()) return HubAuthResult(ok = false, unauthorized = true, error = "Not signed in")
        val (status, res) = postJsonWithStatus("/api/v1/auth/me", buildJsonObject {
            put("token", token)
            if (playerId.isNotBlank()) put("player_id", playerId)
        })
        if (status == 401) {
            return HubAuthResult(ok = false, unauthorized = true, error = res.str("error").ifEmpty { "Session expired" })
        }
        if (!res.bool("ok")) {
            return HubAuthResult(ok = false, error = res.str("error").ifEmpty { "Could not load profile" })
        }
        val prof = parseAccountProfile(res["profile"] as? JsonObject)
        if (prof != null) {
            authProfile = prof
            authUsername = prof.account.username.ifBlank { prof.account.displayName }
            authDiscordName = prof.account.discordUsername
        }
        return HubAuthResult(ok = true, token = token, profile = prof)
    }

    suspend fun authLogout(token: String = authToken): Boolean {
        if (token.isBlank()) return true
        return runCatching {
            val res = postJson("/api/v1/auth/logout", buildJsonObject { put("token", token) })
            res.bool("ok")
        }.getOrDefault(false)
    }

    suspend fun discordAuthInit(
        rememberMe: Boolean,
        playerId: String = "",
        linkToken: String = "",
    ): HubDiscordInitResult {
        val res = postJson("/api/v1/auth/discord/init", buildJsonObject {
            put("remember_me", rememberMe)
            if (playerId.isNotBlank()) put("player_id", playerId)
            val dev = deviceAccountId.ifBlank { accountId }
            if (dev.isNotBlank()) put("device_account_id", dev)
            if (linkToken.isNotBlank()) put("link_token", linkToken)
        })
        val configured = res.bool("configured", false)
        discordOAuthEnabled = configured
        return HubDiscordInitResult(
            ok = res.bool("ok"),
            configured = configured,
            state = res.str("state"),
            authUrl = res.str("auth_url"),
            error = res.str("error").ifEmpty { null },
        )
    }

    suspend fun discordAuthPoll(state: String): HubDiscordPollResult {
        val (_, res) = getJsonWithStatus("/api/v1/auth/discord/poll?state=$state")
        val status = res.str("status", "ERROR")
        val prof = parseAccountProfile(res["profile"] as? JsonObject)
        return HubDiscordPollResult(
            ok = res.bool("ok"),
            status = status,
            token = res.str("token"),
            profile = prof,
            error = res.str("error").ifEmpty { null },
        )
    }
}

data class HubOverworldPlayer(
    val playerId: String,
    val trainerName: String,
    val mapId: Int,
    val x: Int,
    val z: Int,
    val facing: Int,
    val state: Int,
    val gender: Int,
    val spriteTag: Int = 0,
    val followerSpecies: Int = 0,
    val followerForm: Int = 0,
    val followerShiny: Boolean = false,
    val followerSpriteTag: Int = 0,
    val followerX: Int = 0,
    val followerZ: Int = 0,
    val followerFacing: Int = 0,
    val clientKind: String = "pokeflower",
    val dwcPid: Long = 0L,
    val friendCode: String = "",
    val wfcCapable: Boolean = false,
)

data class HubBankMon(
    val id: Int,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int,
    val form: Int = 0,
    val level: Int = 1,
    val shiny: Boolean = false,
    val nickname: String = "",
    val heldItem: Int = 0,
    val legalStatus: String = "UNCHECKED",
)
