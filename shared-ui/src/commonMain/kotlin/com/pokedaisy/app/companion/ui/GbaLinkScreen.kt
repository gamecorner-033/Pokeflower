package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.GbaLinkClient
import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.SnapshotView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/**
 * Controller-friendly (D-pad + A/B, zero touchscreen required) 1-Tap GBA Link Cable
 * room screen for Pokémon Quetzal ("M Player" 2-4P co-op) and all standard Gen 3 games.
 */
@Composable
fun GbaLinkPanel(
    snapshot: SnapshotView,
    romSha1Prefix: String,
    romTitle: String,
    m: GbaTextMetrics,
) {
    val scope = rememberCoroutineScope()
    val small = rememberGbaTextMetrics(0.8f)
    val isQuetzal = snapshot.game == GameKind.QUETZAL

    var showCodeEntry by remember { mutableStateOf(false) }
    var codeIndices by remember { mutableStateOf(intArrayOf(0, 0, 0, 0)) }
    var activeDigit by remember { mutableIntStateOf(0) }

    LaunchedEffect(snapshot.game, GbaLinkClient.connected) {
        if (!GbaLinkClient.connected) {
            GbaLinkClient.refreshRooms(snapshot.game)
            while (!GbaLinkClient.connected) {
                delay(10_000)
                GbaLinkClient.refreshRooms(snapshot.game)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (GbaLinkClient.connected || GbaLinkClient.connecting) {
            // Active Room Status Card
            OptionListWindow(m, Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText(
                            "ROOM ${GbaLinkClient.roomCode}",
                            Color(0xFF4ADE80),
                            Color(0xFF14532D),
                            m,
                        )
                        val role = if (GbaLinkClient.isMaster) "P1 MASTER" else "P${GbaLinkClient.assignedSlot + 1} SLAVE"
                        val rtt = if (GbaLinkClient.pingMs > 0) " · ${GbaLinkClient.pingMs}ms" else ""
                        GbaText("$role · ${GbaLinkClient.sioStateLabel}$rtt", OptionColors.value, OptionColors.valueShadow, small)
                    }

                    if (GbaLinkClient.romMismatch) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x44EF4444))
                                .border(1.dp, Color(0xFFEF4444), RoundedCornerShape(6.dp))
                                .padding(6.dp),
                        ) {
                            GbaText(
                                "ROM VERSION MISMATCH — Ensure all players run the same Quetzal build (e.g. Alpha 9 v1) to prevent link desyncs.",
                                Color(0xFFFCA5A5),
                                Color.Black,
                                small,
                                maxLines = 3,
                            )
                        }
                    }

                    GbaText(
                        "PLAYERS (${GbaLinkClient.playerCount}/4):",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                    )
                    GbaLinkClient.peers.forEach { p ->
                        val youTag = if (p.slot == GbaLinkClient.assignedSlot) " (YOU)" else ""
                        val roleTag = if (p.slot == 0) "HOST" else "GUEST"
                        GbaText("  P${p.slot + 1} · ${p.name}$youTag [$roleTag]", OptionColors.label, OptionColors.labelShadow, small)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x3338BDF8))
                            .border(1.dp, Color(0x8838BDF8), RoundedCornerShape(6.dp))
                            .padding(8.dp),
                    ) {
                        val hint = if (isQuetzal) {
                            "HOW TO CONNECT: Press START -> M Player in Pokémon Quetzal, pick 2P/3P/4P on all devices. Host goes first!"
                        } else {
                            "HOW TO CONNECT: Walk to the Cable Club upstairs in any Pokémon Center on all devices."
                        }
                        GbaText(hint, Color(0xFFBAE6FD), Color.Black, small, maxLines = 4)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        OptionButton(
                            "DISCONNECT",
                            m,
                            onClick = { GbaLinkClient.disconnect() },
                        )
                    }
                }
            }
        } else {
            // Disconnected: 1-Tap Host, Code Join, & Live Public Room List
            OptionListWindow(m, Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GbaText(
                        if (isQuetzal) "QUETZAL LINK CABLE (2-4P CO-OP)" else "GEN 3 LINK CABLE (2-4P)",
                        OptionColors.value,
                        OptionColors.valueShadow,
                        m,
                    )
                    GbaText(
                        "1-tap GBA Link Cable over the internet — no RetroArch, no BIOS setup, no port forwarding.",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = 3,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OptionButton(
                            "HOST PUBLIC",
                            m,
                            emphasis = true,
                            onClick = {
                                scope.launch {
                                    GbaLinkClient.hostRoom(snapshot, romSha1Prefix, romTitle, privateRoom = false)
                                }
                            },
                        )
                        OptionButton(
                            "HOST PRIVATE",
                            m,
                            onClick = {
                                scope.launch {
                                    GbaLinkClient.hostRoom(snapshot, romSha1Prefix, romTitle, privateRoom = true)
                                }
                            },
                        )
                        OptionButton(
                            if (showCodeEntry) "HIDE CODE" else "ENTER CODE",
                            m,
                            onClick = { showCodeEntry = !showCodeEntry },
                        )
                    }
                }
            }

            if (showCodeEntry) {
                OptionListWindow(m, Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val enteredCode = codeIndices.map { CODE_CHARS[it] }.joinToString("")
                        GbaText("JOIN ROOM BY CODE: $enteredCode", OptionColors.value, OptionColors.valueShadow, m)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (i in 0 until 4) {
                                val ch = CODE_CHARS[codeIndices[i]]
                                OptionButton(
                                    if (activeDigit == i) "[$ch]" else " $ch ",
                                    m,
                                    emphasis = activeDigit == i,
                                    onClick = { activeDigit = i },
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            OptionButton(
                                "PREV",
                                small,
                                onClick = {
                                    val copy = codeIndices.copyOf()
                                    copy[activeDigit] = (copy[activeDigit] + CODE_CHARS.length - 1) % CODE_CHARS.length
                                    codeIndices = copy
                                },
                            )
                            OptionButton(
                                "NEXT",
                                small,
                                onClick = {
                                    val copy = codeIndices.copyOf()
                                    copy[activeDigit] = (copy[activeDigit] + 1) % CODE_CHARS.length
                                    codeIndices = copy
                                },
                            )
                            OptionButton(
                                "JOIN",
                                m,
                                emphasis = true,
                                onClick = {
                                    GbaLinkClient.joinRoom(enteredCode, snapshot, romSha1Prefix, romTitle)
                                },
                            )
                        }
                    }
                }
            }

            // Live Open Rooms Directory
            OptionListWindow(m, Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText(
                            "OPEN ROOMS (${GbaLinkClient.openRooms.size})",
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                        )
                        OptionButton(
                            if (GbaLinkClient.loadingRooms) "..." else "REFRESH",
                            small,
                            onClick = { scope.launch { GbaLinkClient.refreshRooms(snapshot.game) } },
                        )
                    }

                    if (GbaLinkClient.openRooms.isEmpty()) {
                        GbaText(
                            "No open rooms yet — tap HOST PUBLIC above to start one!",
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                            maxLines = 2,
                        )
                    } else {
                        GbaLinkClient.openRooms.forEach { room ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x22FFFFFF))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    GbaText(
                                        "${room.code} · ${room.host} (${room.players}/${room.maxPlayers})",
                                        OptionColors.label,
                                        OptionColors.labelShadow,
                                        small,
                                    )
                                    val mismatchHint = if (room.romSha1.isNotEmpty() && romSha1Prefix.isNotEmpty() && !romSha1Prefix.startsWith(room.romSha1, ignoreCase = true) && !room.romSha1.startsWith(romSha1Prefix, ignoreCase = true)) {
                                        " · DIFF ROM!"
                                    } else ""
                                    GbaText(
                                        "${room.romTitle}$mismatchHint",
                                        OptionColors.muted,
                                        OptionColors.mutedShadow,
                                        small,
                                    )
                                }
                                OptionButton(
                                    "JOIN",
                                    small,
                                    emphasis = room.players < room.maxPlayers,
                                    enabled = room.players < room.maxPlayers,
                                    onClick = {
                                        GbaLinkClient.joinRoom(room.code, snapshot, romSha1Prefix, romTitle)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (GbaLinkClient.statusMessage.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            GbaText(GbaLinkClient.statusMessage, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 2)
        }
    }
}
