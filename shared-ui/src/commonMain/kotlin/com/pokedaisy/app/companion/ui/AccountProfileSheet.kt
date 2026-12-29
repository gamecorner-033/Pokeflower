package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.pokedaisy.app.companion.OnlineHubClient
import com.pokedaisy.app.companion.badgeDefsForGame
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.hasData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Simple PokeFlower Online Hub login, registration, Remember Me, Discord OAuth2 sign-in,
 * and cross-game Profile Tracker sheet. Plain Kotlin strings only (protects TranslationsTest).
 */
@Composable
fun AccountProfileSheet(
    snapshot: SnapshotView,
    playerId: String,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onOpenUrl: ((String) -> Unit)?,
    onOpenTrainer: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    var createMode by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberMe by remember { mutableStateOf(OnlineHubClient.authRememberMe) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var discordStatus by remember { mutableStateOf<String?>(null) }
    var discordPollJob by remember { mutableStateOf<Job?>(null) }

    val signedIn = OnlineHubClient.isSignedIn
    val profile = OnlineHubClient.authProfile

    DisposableEffect(Unit) {
        onDispose { discordPollJob?.cancel() }
    }

    LaunchedEffect(signedIn, playerId) {
        if (signedIn && profile == null) {
            val res = withContext(Dispatchers.IO) {
                runCatching { OnlineHubClient.authMe(playerId = playerId) }.getOrNull()
            }
            if (res?.unauthorized == true) {
                OnlineHubClient.signOutLocal()
                message = "Saved session expired — please sign in again."
            }
        }
    }

    fun startDiscordFlow(linkExisting: Boolean) {
        if (busy) return
        val opener = onOpenUrl
        if (opener == null) {
            discordStatus = "Browser launch unavailable on this screen — open Settings or use username/passcode."
            return
        }
        discordPollJob?.cancel()
        discordPollJob = scope.launch {
            busy = true
            message = null
            discordStatus = "Connecting to Discord..."
            val init = withContext(Dispatchers.IO) {
                runCatching {
                    OnlineHubClient.discordAuthInit(
                        rememberMe = rememberMe,
                        playerId = playerId,
                        linkToken = if (linkExisting) OnlineHubClient.authToken else "",
                    )
                }.getOrNull()
            }
            busy = false
            if (init == null) {
                discordStatus = "Could not reach Online Hub server."
                return@launch
            }
            if (!init.configured || !init.ok || init.authUrl.isBlank() || init.state.isBlank()) {
                discordStatus = init.error ?: "Discord OAuth2 is not configured on the Hub server yet."
                return@launch
            }
            opener(init.authUrl)
            discordStatus = "Complete Discord sign-in in your browser..."
            repeat(60) {
                delay(2_000)
                val poll = withContext(Dispatchers.IO) {
                    runCatching { OnlineHubClient.discordAuthPoll(init.state) }.getOrNull()
                } ?: return@repeat
                when (poll.status) {
                    "PENDING" -> Unit
                    "DONE" -> {
                        val prof = poll.profile
                        if (poll.ok && poll.token.isNotBlank() && prof != null) {
                            OnlineHubClient.applyLogin(poll.token, prof, rememberMe)
                            if (snapshot.hasData) {
                                withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.heartbeat(snapshot) }
                                    runCatching { OnlineHubClient.authMe(playerId = playerId) }
                                }
                            }
                            discordStatus = null
                            message = if (linkExisting) {
                                "Linked Discord @${prof.account.discordUsername}!"
                            } else {
                                "Signed in as @${prof.account.username}!"
                            }
                        } else {
                            discordStatus = poll.error ?: "Discord sign-in failed."
                        }
                        return@launch
                    }
                    else -> {
                        discordStatus = poll.error ?: "Discord sign-in cancelled or failed."
                        return@launch
                    }
                }
            }
            discordStatus = "Discord sign-in timed out. Please try again."
        }
    }

    CompanionBackHandler(enabled = true) {
        discordPollJob?.cancel()
        onBack()
    }

    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(
            title = if (signedIn) "PROFILE · @${OnlineHubClient.authUsername.uppercase()}" else "POKEFLOWER ACCOUNT",
            m = m,
            trailing = if (signedIn) (if (OnlineHubClient.authDiscordName.isNotBlank()) "DISCORD" else "SIGNED IN") else "GUEST",
        )
        Spacer(Modifier.height(u * 3))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
            OptionButton("BACK", small, onClick = {
                discordPollJob?.cancel()
                onBack()
            })
            if (signedIn) {
                OptionButton(
                    label = if (rememberMe) "REMEMBER: ON" else "REMEMBER: OFF",
                    m = small,
                    emphasis = rememberMe,
                    onClick = {
                        rememberMe = !rememberMe
                        OnlineHubClient.setRememberMePref(rememberMe)
                        message = if (rememberMe) "Session will stay signed in on this device." else "Session will clear when app closes."
                    },
                )
                OptionButton("REFRESH", small, onClick = {
                    if (busy) return@OptionButton
                    scope.launch {
                        busy = true
                        val res = withContext(Dispatchers.IO) {
                            if (snapshot.hasData) runCatching { OnlineHubClient.heartbeat(snapshot) }
                            runCatching { OnlineHubClient.authMe(playerId = playerId) }.getOrNull()
                        }
                        busy = false
                        if (res?.unauthorized == true) {
                            OnlineHubClient.signOutLocal()
                            message = "Session expired — please sign in again."
                        } else if (res?.ok == true) {
                            message = "Profile stats refreshed."
                        } else {
                            message = res?.error ?: "Could not refresh profile."
                        }
                    }
                })
                OptionButton("SIGN OUT", small, onClick = {
                    discordPollJob?.cancel()
                    val oldTok = OnlineHubClient.authToken
                    OnlineHubClient.signOutLocal()
                    scope.launch(Dispatchers.IO) { OnlineHubClient.authLogout(oldTok) }
                    username = ""
                    password = ""
                    discordStatus = null
                    message = "Signed out. Switched back to guest profile."
                })
            }
        }
        Spacer(Modifier.height(u * 3))

        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(u * 4),
                verticalArrangement = Arrangement.spacedBy(u * 3),
            ) {
                if (message != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(u * 2))
                            .background(OptionColors.rowSelected)
                            .padding(horizontal = u * 4, vertical = u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText(message!!, OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 3)
                        Spacer(Modifier.width(u * 2))
                        OptionButton("OK", small, onClick = { message = null })
                    }
                }
                if (discordStatus != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(u * 2))
                            .background(OptionColors.rowSelected)
                            .padding(horizontal = u * 4, vertical = u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText(discordStatus!!, Color(0xFF9DE8B0), OptionColors.mutedShadow, small, Modifier.weight(1f), maxLines = 3)
                        Spacer(Modifier.width(u * 2))
                        OptionButton("CANCEL", small, onClick = {
                            discordPollJob?.cancel()
                            discordStatus = null
                        })
                    }
                }

                if (!signedIn) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        OptionButton(
                            "SIGN IN",
                            small,
                            emphasis = !createMode,
                            modifier = Modifier.weight(1f),
                            onClick = { createMode = false; message = null },
                        )
                        OptionButton(
                            "CREATE ACCOUNT",
                            small,
                            emphasis = createMode,
                            modifier = Modifier.weight(1f),
                            onClick = { createMode = true; message = null },
                        )
                    }
                    GbaText(
                        if (createMode) {
                            "Create a profile to link all your saves (HeartGold Reloaded + Boundless Black 2) and track combined stats across devices."
                        } else {
                            "Sign in to sync your profile, badges, Elite 4 clears, and PokeStore across devices."
                        },
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = 3,
                    )
                    OptionTextField(
                        value = username,
                        onValueChange = { username = it.take(20) },
                        m = small,
                        placeholder = "Username (3-20 chars)",
                    )
                    OptionTextField(
                        value = password,
                        onValueChange = { password = it.take(64) },
                        m = small,
                        placeholder = "Passcode (4+ chars)",
                        password = true,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OptionButton(
                            label = if (rememberMe) "REMEMBER ME: ON" else "REMEMBER ME: OFF",
                            m = small,
                            emphasis = rememberMe,
                            onClick = { rememberMe = !rememberMe },
                        )
                        OptionButton(
                            label = if (busy) "WORKING..." else if (createMode) "CREATE & LINK" else "SIGN IN",
                            m = small,
                            emphasis = true,
                            enabled = !busy,
                            onClick = {
                                if (username.trim().length < 3 || password.length < 4) {
                                    message = "Enter username (3+ chars) and passcode (4+ chars)."
                                    return@OptionButton
                                }
                                scope.launch {
                                    busy = true
                                    message = null
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching {
                                            if (createMode) {
                                                OnlineHubClient.authRegister(username.trim(), password, rememberMe, playerId)
                                            } else {
                                                OnlineHubClient.authLogin(username.trim(), password, rememberMe, playerId)
                                            }
                                        }.getOrNull()
                                    }
                                    if (res != null && res.ok && res.token.isNotBlank() && res.profile != null) {
                                        OnlineHubClient.applyLogin(res.token, res.profile, rememberMe)
                                        password = ""
                                        if (snapshot.hasData) {
                                            withContext(Dispatchers.IO) {
                                                runCatching { OnlineHubClient.heartbeat(snapshot) }
                                                runCatching { OnlineHubClient.authMe(playerId = playerId) }
                                            }
                                        }
                                        message = "Welcome, @${res.profile.account.username}!"
                                    } else {
                                        message = res?.error ?: "Could not reach Online Hub server."
                                    }
                                    busy = false
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(u * 2))
                    OptionButton(
                        label = "SIGN IN WITH DISCORD",
                        m = small,
                        emphasis = OnlineHubClient.discordOAuthEnabled,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { startDiscordFlow(linkExisting = false) },
                    )
                    if (!OnlineHubClient.discordOAuthEnabled) {
                        GbaText(
                            "Note: Discord OAuth2 activates automatically once DISCORD_CLIENT_ID & DISCORD_CLIENT_SECRET are added on the Hub server.",
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                            maxLines = 2,
                        )
                    }
                } else {
                    val acc = profile?.account
                    val sum = profile?.summary
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            GbaText(
                                "@${OnlineHubClient.authUsername}",
                                OptionColors.value,
                                OptionColors.valueShadow,
                                m,
                            )
                            val dcLabel = if (OnlineHubClient.authDiscordName.isNotBlank()) {
                                "Discord: @${OnlineHubClient.authDiscordName}"
                            } else {
                                "Discord: not linked"
                            }
                            GbaText(dcLabel, OptionColors.muted, OptionColors.mutedShadow, small)
                        }
                        if (acc?.discordLinked != true) {
                            OptionButton(
                                label = "LINK DISCORD",
                                m = small,
                                emphasis = OnlineHubClient.discordOAuthEnabled,
                                enabled = !busy,
                                onClick = { startDiscordFlow(linkExisting = true) },
                            )
                        }
                    }

                    if (sum != null) {
                        val hours = sum.totalPlayMinutes / 60
                        val mins = sum.totalPlayMinutes % 60
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(u * 2))
                                .background(OptionColors.rowSelected)
                                .padding(u * 3),
                            verticalArrangement = Arrangement.spacedBy(u * 2),
                        ) {
                            GbaText("PROFILE TRACKER", OptionColors.value, OptionColors.valueShadow, small)
                            StatPairRow("Linked Saves", "${sum.trainerCount}", "Total Badges", "${sum.totalBadges}", small)
                            StatPairRow("Battle Record", "${sum.totalWins}W-${sum.totalLosses}L", "Best Streak", "${sum.bestStreak}", small)
                            StatPairRow("Elite 4 Clears", "${sum.totalE4Clears}", "Trades Done", "${sum.totalTrades}", small)
                            StatPairRow("Pokédex Caught", "${sum.totalPokedexCaught}", "Shinies", "${sum.totalShinies}", small)
                            StatPairRow("Total Playtime", "${hours}h${mins}m", "PokeStore", "${sum.pokestoreCount}", small)
                        }
                    } else {
                        GbaText("Loading profile tracker...", OptionColors.muted, OptionColors.mutedShadow, small)
                    }

                    GbaText("LINKED TRAINERS & GAMES", OptionColors.label, OptionColors.labelShadow, small)
                    val trainers = profile?.trainers.orEmpty()
                    if (trainers.isEmpty()) {
                        GbaText(
                            "No saves linked yet — keep playing with a save loaded to link it automatically.",
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                            maxLines = 2,
                        )
                    } else {
                        trainers.forEach { t ->
                            val th = t.playMinutes / 60
                            val tm = t.playMinutes % 60
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(u * 2))
                                    .background(OptionColors.rowSelected)
                                    .clickable { onOpenTrainer(t.playerId) }
                                    .padding(horizontal = u * 3, vertical = u * 2),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (t.online) {
                                    Box(Modifier.size(u * 4).clip(CircleShape).background(Color(0xFF38C858)))
                                    Spacer(Modifier.width(u * 2))
                                }
                                Column(Modifier.weight(1f)) {
                                    GbaText(
                                        "${t.trainerName} [${HubGameId.shortTag(t.gameId)}]${if (t.playerId == playerId) " (CURRENT)" else ""}",
                                        OptionColors.label,
                                        OptionColors.labelShadow,
                                        small,
                                    )
                                    val tMaxBdg = badgeDefsForGame(t.gameId).size
                                    GbaText(
                                        "Badges ${t.badgeCount}/$tMaxBdg · E4 ${t.e4Clears}x · Dex ${t.pokedexCaught} · ${th}h${tm}m",
                                        OptionColors.muted,
                                        OptionColors.mutedShadow,
                                        small,
                                        maxLines = 1,
                                    )
                                }
                                GbaText("CARD >", OptionColors.value, OptionColors.valueShadow, small)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPairRow(
    leftLabel: String,
    leftVal: String,
    rightLabel: String,
    rightVal: String,
    small: GbaTextMetrics,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(small.u * 4)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
            GbaText(leftLabel, OptionColors.muted, OptionColors.mutedShadow, small)
            GbaText(leftVal, OptionColors.label, OptionColors.labelShadow, small)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
            GbaText(rightLabel, OptionColors.muted, OptionColors.mutedShadow, small)
            GbaText(rightVal, OptionColors.label, OptionColors.labelShadow, small)
        }
    }
}
