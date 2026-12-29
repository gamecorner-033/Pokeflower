package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.HubBadgeDef
import com.pokedaisy.app.companion.HubMonSummary
import com.pokedaisy.app.companion.HubPlayer
import com.pokedaisy.app.companion.HubPlayerProfile
import com.pokedaisy.app.companion.badgeDefsForGame
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing
import kotlinx.coroutines.launch

private enum class CompareSection(val label: String) {
    OVERVIEW("STATS"),
    BADGES("BADGES"),
    TEAMS("TEAMS"),
    CLEARS("GYM/E4"),
}

private enum class CompareSide { LEFT, RIGHT }

internal data class StatDeltaRow(
    val label: String,
    val leftText: String,
    val rightText: String,
    val deltaText: String,
    /** +1 = left leads, -1 = right leads, 0 = tie or unranked. */
    val leader: Int,
)

private val COMPARE_LEAD_COLOR = Color(0xFF7BE89A)
private val COMPARE_TRAIL_COLOR = Color(0xFFE08080)
private val COMPARE_TIE_COLOR = Color(0xFFFFDE7D)
private val COMPARE_LEFT_ACCENT = Color(0xFF6BC5FF)
private val COMPARE_RIGHT_ACCENT = Color(0xFFFFA36B)

internal fun formatPlaytimeCompact(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    val h = safe / 60
    val m = safe % 60
    return "${h}h${m.toString().padStart(2, '0')}m"
}

internal fun winRatePct(wins: Int, losses: Int): Int {
    val total = wins + losses
    return if (total <= 0) 0 else (wins * 100) / total
}

internal fun partyAvgLevel(party: List<HubMonSummary>): Int =
    if (party.isEmpty()) 0 else party.sumOf { it.level } / party.size

internal fun partyMaxLevel(party: List<HubMonSummary>): Int =
    party.maxOfOrNull { it.level } ?: 0

internal fun regionBadgeCounts(badgesMask: Int): Pair<Int, Int> {
    val first8 = (badgesMask and 0xFF).countOneBits()
    val second8 = ((badgesMask ushr 8) and 0xFF).countOneBits()
    return first8 to second8
}

/**
 * Weighted progression score combining badges, Pokédex, Elite 4 clears, online wins, trades, and shinies.
 * Gives players a single quick delta for overall journey progress.
 */
internal fun progressionScore(p: HubPlayer): Int =
    p.badgeCount * 100 +
        p.e4Clears * 150 +
        p.pokedexCaught * 2 +
        p.battleWins * 15 +
        p.tradesCompleted * 5 +
        p.shiniesCaught * 25

private fun formatSignedInt(diff: Int, suffix: String = ""): String = when {
    diff > 0 -> "+$diff$suffix"
    diff < 0 -> "$diff$suffix"
    else -> "TIE"
}

internal fun buildStatDeltaRows(a: HubPlayer, b: HubPlayer): List<StatDeltaRow> {
    fun cmpHigher(label: String, av: Int, bv: Int, aStr: String, bStr: String, deltaStr: String = formatSignedInt(av - bv)): StatDeltaRow {
        val leader = when {
            av > bv -> 1
            bv > av -> -1
            else -> 0
        }
        return StatDeltaRow(label, aStr, bStr, deltaStr, leader)
    }

    val (aR1, aR2) = regionBadgeCounts(a.badgesMask)
    val (bR1, bR2) = regionBadgeCounts(b.badgesMask)
    val r1Label = if (a.gameId == HubGameId.BOUNDLESS_BLACK2 && b.gameId == HubGameId.BOUNDLESS_BLACK2) "Unova Badges" else "Region 1 Badges"
    val r2Label = if (a.gameId == HubGameId.BOUNDLESS_BLACK2 && b.gameId == HubGameId.BOUNDLESS_BLACK2) "Johto Badges" else "Region 2 Badges"
    val aWr = winRatePct(a.battleWins, a.battleLosses)
    val bWr = winRatePct(b.battleWins, b.battleLosses)
    val aAvgLv = partyAvgLevel(a.party)
    val bAvgLv = partyAvgLevel(b.party)
    val aMaxLv = partyMaxLevel(a.party)
    val bMaxLv = partyMaxLevel(b.party)
    val timeDiffMin = a.playMinutes - b.playMinutes
    val timeDelta = when {
        timeDiffMin == 0 -> "TIE"
        else -> {
            val sign = if (timeDiffMin > 0) "+" else "-"
            val abs = kotlin.math.abs(timeDiffMin)
            if (abs >= 60) "$sign${abs / 60}h${abs % 60}m" else "$sign${abs}m"
        }
    }
    val e4MovesRow = run {
        val am = a.e4BestMoves
        val bm = b.e4BestMoves
        val aStr = if (am > 0) "$am" else "—"
        val bStr = if (bm > 0) "$bm" else "—"
        val (leader, dStr) = when {
            am > 0 && bm > 0 -> {
                // Lower moves used in Elite 4 gauntlet is better
                val l = when {
                    am < bm -> 1
                    bm < am -> -1
                    else -> 0
                }
                val diff = am - bm
                val txt = if (diff == 0) "TIE" else "${if (diff > 0) "+" else ""}$diff"
                l to txt
            }
            am > 0 -> 1 to "SET"
            bm > 0 -> -1 to "SET"
            else -> 0 to "—"
        }
        StatDeltaRow("E4 Best Moves", aStr, bStr, dStr, leader)
    }

    val aMaxBdg = badgeDefsForGame(a.gameId).size
    val bMaxBdg = badgeDefsForGame(b.gameId).size
    return listOf(
        cmpHigher("Total Badges", a.badgeCount, b.badgeCount, "${a.badgeCount}/$aMaxBdg", "${b.badgeCount}/$bMaxBdg"),
        cmpHigher(r1Label, aR1, bR1, "$aR1/8", "$bR1/8"),
        cmpHigher(r2Label, aR2, bR2, "$aR2/8", "$bR2/8"),
        cmpHigher("Pokédex Caught", a.pokedexCaught, b.pokedexCaught, "${a.pokedexCaught}", "${b.pokedexCaught}"),
        cmpHigher("Pokédex Seen", a.pokedexSeen, b.pokedexSeen, "${a.pokedexSeen}", "${b.pokedexSeen}"),
        cmpHigher("Battle Wins", a.battleWins, b.battleWins, "${a.battleWins}W-${a.battleLosses}L", "${b.battleWins}W-${b.battleLosses}L"),
        cmpHigher("Win Rate", aWr, bWr, "$aWr%", "$bWr%", formatSignedInt(aWr - bWr, "%")),
        cmpHigher("Best Win Streak", a.bestStreak, b.bestStreak, "${a.bestStreak}", "${b.bestStreak}"),
        cmpHigher("Elite 4 Clears", a.e4Clears, b.e4Clears, "${a.e4Clears}x", "${b.e4Clears}x"),
        e4MovesRow,
        cmpHigher("Playtime", a.playMinutes, b.playMinutes, formatPlaytimeCompact(a.playMinutes), formatPlaytimeCompact(b.playMinutes), timeDelta),
        cmpHigher("Trades Done", a.tradesCompleted, b.tradesCompleted, "${a.tradesCompleted}", "${b.tradesCompleted}"),
        cmpHigher("Shinies Owned", a.shiniesCaught, b.shiniesCaught, "${a.shiniesCaught}", "${b.shiniesCaught}"),
        cmpHigher("Team Avg Level", aAvgLv, bAvgLv, if (aAvgLv > 0) "Lv.$aAvgLv" else "—", if (bAvgLv > 0) "Lv.$bAvgLv" else "—"),
        cmpHigher("Highest Lv Mon", aMaxLv, bMaxLv, if (aMaxLv > 0) "Lv.$aMaxLv" else "—", if (bMaxLv > 0) "Lv.$bMaxLv" else "—"),
    )
}

/**
 * Full controller-friendly side-by-side Player Stat Comparison screen.
 * Supports comparing You vs Any Player OR Any Two Players across stats, badges, teams, and Gym/E4 clears.
 * Plain Kotlin strings only (keeps TranslationsTest clean).
 */
@Composable
fun PlayerCompareScreen(
    leftProfile: HubPlayerProfile,
    rightProfile: HubPlayerProfile,
    myPlayerId: String,
    candidates: List<HubPlayer>,
    loading: Boolean,
    onSwap: () -> Unit,
    onPickLeft: (String) -> Unit,
    onPickRight: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onBack: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    var section by remember { mutableStateOf(CompareSection.OVERVIEW) }
    var pickingSide by remember { mutableStateOf<CompareSide?>(null) }

    val left = leftProfile.player
    val right = rightProfile.player
    val statRows = remember(left, right) { buildStatDeltaRows(left, right) }
    val leftLeads = remember(statRows) { statRows.count { it.leader > 0 } }
    val rightLeads = remember(statRows) { statRows.count { it.leader < 0 } }
    val progDelta = remember(left, right) { progressionScore(left) - progressionScore(right) }

    CompanionBackHandler(enabled = pickingSide != null) { pickingSide = null }
    CompanionBackHandler(enabled = pickingSide == null) { onBack() }

    // Controller L/R or X/Y cycles comparison sub-sections seamlessly
    CompanionKeyHandler(enabled = pickingSide == null) { key, repeat ->
        if (repeat) return@CompanionKeyHandler false
        val sections = CompareSection.entries
        when (key) {
            MenuKey.R, MenuKey.X -> {
                section = sections[(sections.indexOf(section) + 1) % sections.size]
                true
            }
            MenuKey.L, MenuKey.Y -> {
                section = sections[(sections.indexOf(section) - 1 + sections.size) % sections.size]
                true
            }
            else -> false
        }
    }

    if (pickingSide != null) {
        val side = pickingSide!!
        ComparePlayerPicker(
            title = if (side == CompareSide.LEFT) "PICK PLAYER A" else "PICK PLAYER B",
            candidates = candidates,
            myPlayerId = myPlayerId,
            currentSelectedId = if (side == CompareSide.LEFT) left.playerId else right.playerId,
            otherSelectedId = if (side == CompareSide.LEFT) right.playerId else left.playerId,
            onPick = { pid ->
                pickingSide = null
                if (side == CompareSide.LEFT) onPickLeft(pid) else onPickRight(pid)
            },
            onBack = { pickingSide = null },
            m = m,
            small = small,
            modifier = modifier,
        )
        return
    }

    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(
            title = "PLAYER COMPARE",
            m = m,
            trailing = if (loading) "SYNCING..." else "${leftLeads}-${rightLeads} H2H",
        )
        Spacer(Modifier.height(u * 2.5f))

        // Top action bar: BACK, SWAP, PICK A, PICK B
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 1.5f)) {
            OptionButton("BACK", small, onClick = onBack)
            OptionButton("SWAP", small, onClick = onSwap)
            if (candidates.size >= 2) {
                OptionButton("PICK A", small, modifier = Modifier.weight(1f), onClick = { pickingSide = CompareSide.LEFT })
                OptionButton("PICK B", small, modifier = Modifier.weight(1f), onClick = { pickingSide = CompareSide.RIGHT })
            }
        }
        Spacer(Modifier.height(u * 2))

        // Section tabs: STATS / BADGES / TEAMS / GYM/E4
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 1.5f)) {
            CompareSection.entries.forEach { sec ->
                OptionButton(
                    label = sec.label,
                    m = small,
                    emphasis = section == sec,
                    modifier = Modifier.weight(1f),
                    onClick = { section = sec },
                )
            }
        }
        Spacer(Modifier.height(u * 2))

        // Scrollable comparison body with D-pad UP/DOWN support
        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            val scroll = rememberScrollState()
            val scope = rememberCoroutineScope()
            val bodyInteraction = remember { MutableInteractionSource() }
            val bodyFocused by bodyInteraction.collectIsFocusedAsState()

            Column(
                Modifier
                    .fillMaxSize()
                    .gbaFocusRing(bodyFocused, RoundedCornerShape(u * 3))
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> {
                                if (scroll.canScrollForward) {
                                    scope.launch { scroll.animateScrollTo((scroll.value + 160).coerceAtMost(scroll.maxValue)) }
                                    true
                                } else false
                            }
                            Key.DirectionUp -> {
                                if (scroll.canScrollBackward) {
                                    scope.launch { scroll.animateScrollTo((scroll.value - 160).coerceAtLeast(0)) }
                                    true
                                } else false
                            }
                            else -> false
                        }
                    }
                    .focusable(interactionSource = bodyInteraction)
                    .verticalScroll(scroll)
                    .padding(u * 3),
                verticalArrangement = Arrangement.spacedBy(u * 3),
            ) {
                // Matchup Banner Card (always visible at top)
                CompareHeaderBanner(
                    left = left,
                    right = right,
                    myPlayerId = myPlayerId,
                    leftLeads = leftLeads,
                    rightLeads = rightLeads,
                    progDelta = progDelta,
                    onOpenLeft = { onOpenProfile(left.playerId) },
                    onOpenRight = { onOpenProfile(right.playerId) },
                    m = m,
                    small = small,
                    u = u,
                )

                when (section) {
                    CompareSection.OVERVIEW -> CompareOverviewSection(statRows, left, right, small, u)
                    CompareSection.BADGES -> CompareBadgesSection(left, right, small, u)
                    CompareSection.TEAMS -> CompareTeamsSection(left, right, small, u)
                    CompareSection.CLEARS -> CompareClearsSection(leftProfile, rightProfile, small, u)
                }
            }
        }
    }
}

@Composable
private fun CompareHeaderBanner(
    left: HubPlayer,
    right: HubPlayer,
    myPlayerId: String,
    leftLeads: Int,
    rightLeads: Int,
    progDelta: Int,
    onOpenLeft: () -> Unit,
    onOpenRight: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    u: Dp,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(u * 3))
            .background(OptionColors.rowSelected)
            .border(1.dp, OptionColors.divider, RoundedCornerShape(u * 3))
            .padding(u * 3),
        verticalArrangement = Arrangement.spacedBy(u * 2),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(u * 2),
        ) {
            ComparePlayerChip(
                player = left,
                isMe = left.playerId == myPlayerId,
                accent = COMPARE_LEFT_ACCENT,
                alignEnd = false,
                onClick = onOpenLeft,
                small = small,
                u = u,
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GbaText("VS", OptionColors.value, OptionColors.valueShadow, m, maxLines = 1)
                GbaText("$leftLeads - $rightLeads", COMPARE_TIE_COLOR, OptionColors.mutedShadow, small, maxLines = 1)
            }
            ComparePlayerChip(
                player = right,
                isMe = right.playerId == myPlayerId,
                accent = COMPARE_RIGHT_ACCENT,
                alignEnd = true,
                onClick = onOpenRight,
                small = small,
                u = u,
                modifier = Modifier.weight(1f),
            )
        }
        val deltaLabel = when {
            progDelta > 0 -> "${left.trainerName} leads progression by +$progDelta pts"
            progDelta < 0 -> "${right.trainerName} leads progression by +${-progDelta} pts"
            else -> "Even progression score!"
        }
        val deltaCol = when {
            progDelta > 0 -> COMPARE_LEFT_ACCENT
            progDelta < 0 -> COMPARE_RIGHT_ACCENT
            else -> COMPARE_TIE_COLOR
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            GbaText(deltaLabel, deltaCol, OptionColors.mutedShadow, small, maxLines = 1)
        }
    }
}

@Composable
private fun ComparePlayerChip(
    player: HubPlayer,
    isMe: Boolean,
    accent: Color,
    alignEnd: Boolean,
    onClick: () -> Unit,
    small: GbaTextMetrics,
    u: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(u * 2))
            .focusRow(selected = false)
            .soundClickable { onClick() }
            .menuFocusAction(true) { onClick() }
            .padding(u * 1.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
    ) {
        if (!alignEnd) {
            TrainerAvatarBadge(
                avatarId = player.card.avatar,
                accent = accent,
                size = u * 16,
                gameId = player.gameId,
                playerSpriteId = player.card.playerSpriteId,
                avatarSource = player.card.avatarSource,
            )
            Spacer(Modifier.width(u * 2))
        }
        Column(
            horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            val tag = if (isMe) "${player.trainerName} (YOU)" else player.trainerName
            GbaText(tag, accent, OptionColors.labelShadow, small, maxLines = 1)
            val rankText = if (player.rank > 0) "#${player.rank} · " else ""
            val onlineDot = if (player.online) "● " else ""
            GbaText(
                "$onlineDot$rankText${HubGameId.shortTag(player.gameId)}",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 1,
            )
        }
        if (alignEnd) {
            Spacer(Modifier.width(u * 2))
            TrainerAvatarBadge(
                avatarId = player.card.avatar,
                accent = accent,
                size = u * 16,
                gameId = player.gameId,
                playerSpriteId = player.card.playerSpriteId,
                avatarSource = player.card.avatarSource,
            )
        }
    }
}

@Composable
private fun CompareOverviewSection(
    rows: List<StatDeltaRow>,
    left: HubPlayer,
    right: HubPlayer,
    small: GbaTextMetrics,
    u: Dp,
) {
    // Column headers
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = u * 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GbaText("STAT", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.weight(1.2f), maxLines = 1)
        GbaText(left.trainerName.take(8).uppercase(), COMPARE_LEFT_ACCENT, OptionColors.labelShadow, small, Modifier.weight(0.85f), maxLines = 1)
        GbaText(right.trainerName.take(8).uppercase(), COMPARE_RIGHT_ACCENT, OptionColors.labelShadow, small, Modifier.weight(0.85f), maxLines = 1)
        GbaText("DELTA", OptionColors.value, OptionColors.valueShadow, small, Modifier.width(u * 34), maxLines = 1)
    }

    rows.forEach { row ->
        val leftCol = when {
            row.leader > 0 -> COMPARE_LEAD_COLOR
            row.leader < 0 -> OptionColors.muted
            else -> OptionColors.label
        }
        val rightCol = when {
            row.leader < 0 -> COMPARE_LEAD_COLOR
            row.leader > 0 -> OptionColors.muted
            else -> OptionColors.label
        }
        val deltaCol = when {
            row.leader > 0 -> COMPARE_LEAD_COLOR
            row.leader < 0 -> COMPARE_TRAIL_COLOR
            else -> COMPARE_TIE_COLOR
        }
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                .padding(horizontal = u * 2, vertical = u * 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GbaText(row.label, OptionColors.label, OptionColors.labelShadow, small, Modifier.weight(1.2f), maxLines = 1)
            GbaText(row.leftText, leftCol, OptionColors.mutedShadow, small, Modifier.weight(0.85f), maxLines = 1)
            GbaText(row.rightText, rightCol, OptionColors.mutedShadow, small, Modifier.weight(0.85f), maxLines = 1)
            GbaText(row.deltaText, deltaCol, OptionColors.mutedShadow, small, Modifier.width(u * 34), maxLines = 1)
        }
    }

    if (left.currentLocation.isNotBlank() || right.currentLocation.isNotBlank()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(u * 2))
                .background(OptionColors.rowSelected)
                .padding(u * 2.5f),
            verticalArrangement = Arrangement.spacedBy(u),
        ) {
            GbaText("CURRENT LOCATIONS", OptionColors.value, OptionColors.valueShadow, small)
            GbaText("${left.trainerName}: ${left.currentLocation.ifBlank { "Unknown" }}", COMPARE_LEFT_ACCENT, OptionColors.mutedShadow, small, maxLines = 1)
            GbaText("${right.trainerName}: ${right.currentLocation.ifBlank { "Unknown" }}", COMPARE_RIGHT_ACCENT, OptionColors.mutedShadow, small, maxLines = 1)
        }
    }
}

@Composable
private fun CompareBadgesSection(
    left: HubPlayer,
    right: HubPlayer,
    small: GbaTextMetrics,
    u: Dp,
) {
    val defs = remember(left.gameId) { badgeDefsForGame(left.gameId) }
    val regions = remember(defs) { defs.groupBy { it.region } }

    GbaText(
        "BADGE CHECKLIST · ${left.trainerName} (${left.badgeCount}) vs ${right.trainerName} (${right.badgeCount})",
        OptionColors.value,
        OptionColors.valueShadow,
        small,
        maxLines = 2,
    )

    regions.forEach { (regionName, regionBadges) ->
        val leftRegion = regionBadges.count { ((left.badgesMask shr it.index) and 1) == 1 }
        val rightRegion = regionBadges.count { ((right.badgesMask shr it.index) and 1) == 1 }
        GbaText(
            "${regionName.uppercase()} ($leftRegion/8 vs $rightRegion/8)",
            OptionColors.label,
            OptionColors.labelShadow,
            small,
        )
        Column(verticalArrangement = Arrangement.spacedBy(u * 1.5f)) {
            regionBadges.forEach { b: HubBadgeDef ->
                val hasL = ((left.badgesMask shr b.index) and 1) == 1
                val hasR = ((right.badgesMask shr b.index) and 1) == 1
                Row(
                    Modifier
                        .fillMaxWidth()
                        .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                        .padding(vertical = u * 1.5f, horizontal = u * 2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        GbaText("${b.name} Badge", OptionColors.label, OptionColors.labelShadow, small, maxLines = 1)
                        GbaText(b.leader, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                    }
                    BadgeStatusPill(hasL, COMPARE_LEFT_ACCENT, "A", small, u)
                    Spacer(Modifier.width(u * 3))
                    BadgeStatusPill(hasR, COMPARE_RIGHT_ACCENT, "B", small, u)
                }
            }
        }
    }
}

@Composable
private fun BadgeStatusPill(
    earned: Boolean,
    accent: Color,
    tag: String,
    small: GbaTextMetrics,
    u: Dp,
) {
    Box(
        Modifier
            .width(u * 26)
            .clip(RoundedCornerShape(u * 2))
            .background(if (earned) accent.copy(alpha = 0.25f) else Color(0x18FFFFFF))
            .border(1.dp, if (earned) accent else Color(0x33FFFFFF), RoundedCornerShape(u * 2))
            .padding(vertical = u, horizontal = u * 2),
        contentAlignment = Alignment.Center,
    ) {
        GbaText(
            if (earned) "$tag ★" else "$tag —",
            if (earned) Color.White else OptionColors.muted,
            OptionColors.mutedShadow,
            small,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompareTeamsSection(
    left: HubPlayer,
    right: HubPlayer,
    small: GbaTextMetrics,
    u: Dp,
) {
    val leftAvg = partyAvgLevel(left.party)
    val rightAvg = partyAvgLevel(right.party)
    GbaText(
        "ACTIVE PARTY · Avg Lv.$leftAvg vs Lv.$rightAvg",
        OptionColors.value,
        OptionColors.valueShadow,
        small,
        maxLines = 1,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
        ComparePartyColumn(
            title = "${left.trainerName} (${left.party.size}/6)",
            party = left.party,
            accent = COMPARE_LEFT_ACCENT,
            small = small,
            u = u,
            modifier = Modifier.weight(1f),
        )
        ComparePartyColumn(
            title = "${right.trainerName} (${right.party.size}/6)",
            party = right.party,
            accent = COMPARE_RIGHT_ACCENT,
            small = small,
            u = u,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ComparePartyColumn(
    title: String,
    party: List<HubMonSummary>,
    accent: Color,
    small: GbaTextMetrics,
    u: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(u * 1.5f)) {
        GbaText(title, accent, OptionColors.labelShadow, small, maxLines = 1)
        if (party.isEmpty()) {
            GbaText("No party synced", OptionColors.muted, OptionColors.mutedShadow, small)
        } else {
            List(6) { idx -> party.getOrNull(idx) }.forEach { mon ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(u * 2))
                        .background(OptionColors.rowSelected)
                        .border(
                            1.dp,
                            if (mon?.shiny == true) Color(0xFFFFD84D) else OptionColors.divider,
                            RoundedCornerShape(u * 2),
                        )
                        .padding(horizontal = u * 2, vertical = u * 1.5f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (mon == null) {
                        GbaText("— Empty —", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                    } else {
                        val iconAsset = if (mon.shiny) "icons/shiny/${mon.species}.png" else "icons/${mon.species}.png"
                        SpeciesPicture(
                            species = mon.species,
                            asset = iconAsset,
                            size = u * 14,
                            fit = true,
                            shiny = mon.shiny,
                        )
                        Spacer(Modifier.width(u * 1.5f))
                        Column(Modifier.weight(1f)) {
                            GbaText(
                                "${if (mon.shiny) "★" else ""}${mon.name}",
                                if (mon.shiny) Color(0xFFFFE57F) else OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                                maxLines = 1,
                            )
                            GbaText("Lv.${mon.level}", accent, OptionColors.mutedShadow, small, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareClearsSection(
    leftProfile: HubPlayerProfile,
    rightProfile: HubPlayerProfile,
    small: GbaTextMetrics,
    u: Dp,
) {
    val left = leftProfile.player
    val right = rightProfile.player
    val leftGyms = remember(leftProfile.gymClears) { leftProfile.gymClears.associateBy { it.badgeIndex } }
    val rightGyms = remember(rightProfile.gymClears) { rightProfile.gymClears.associateBy { it.badgeIndex } }
    val defs = remember(left.gameId) { badgeDefsForGame(left.gameId) }

    // Hall of Fame / Elite 4 comparison
    GbaText(
        "HALL OF FAME · ${left.e4Clears}x vs ${right.e4Clears}x",
        OptionColors.value,
        OptionColors.valueShadow,
        small,
    )
    val leftBestE4 = leftProfile.elite4Clears.minByOrNull { it.movesUsed.takeIf { m -> m > 0 } ?: Int.MAX_VALUE }
    val rightBestE4 = rightProfile.elite4Clears.minByOrNull { it.movesUsed.takeIf { m -> m > 0 } ?: Int.MAX_VALUE }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(u * 2))
            .background(OptionColors.rowSelected)
            .padding(u * 2.5f),
        verticalArrangement = Arrangement.spacedBy(u * 2),
    ) {
        if (leftBestE4 == null && rightBestE4 == null) {
            GbaText(
                "No Hall of Fame runs recorded yet for either trainer.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )
        } else {
            CompareRunLine(
                owner = left.trainerName,
                accent = COMPARE_LEFT_ACCENT,
                header = if (leftBestE4 != null) "Best Run: ${leftBestE4.movesUsed} moves · Avg Lv.${leftBestE4.avgLevel}" else "No E4 clear yet",
                team = leftBestE4?.team.orEmpty(),
                small = small,
            )
            CompareRunLine(
                owner = right.trainerName,
                accent = COMPARE_RIGHT_ACCENT,
                header = if (rightBestE4 != null) "Best Run: ${rightBestE4.movesUsed} moves · Avg Lv.${rightBestE4.avgLevel}" else "No E4 clear yet",
                team = rightBestE4?.team.orEmpty(),
                small = small,
            )
        }
    }

    // Gym Clear Teams comparison
    GbaText(
        "GYM CLEAR TEAMS · ${leftProfile.gymClears.size} vs ${rightProfile.gymClears.size} recorded",
        OptionColors.value,
        OptionColors.valueShadow,
        small,
    )
    val sharedOrAny = defs.filter { leftGyms.containsKey(it.index) || rightGyms.containsKey(it.index) }
    if (sharedOrAny.isEmpty()) {
        GbaText(
            "Gym clear teams appear here automatically as badges are earned live in PokeFlower.",
            OptionColors.muted,
            OptionColors.mutedShadow,
            small,
            maxLines = 2,
        )
    } else {
        sharedOrAny.forEach { b ->
            val lc = leftGyms[b.index]
            val rc = rightGyms[b.index]
            Column(
                Modifier
                    .fillMaxWidth()
                    .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                    .padding(vertical = u * 2),
                verticalArrangement = Arrangement.spacedBy(u),
            ) {
                GbaText("${b.name} Badge — ${b.leader} (${b.region})", OptionColors.label, OptionColors.labelShadow, small)
                CompareRunLine(
                    owner = left.trainerName,
                    accent = COMPARE_LEFT_ACCENT,
                    header = if (lc != null) {
                        val t = if (lc.playMinutes > 0) " · ${formatPlaytimeCompact(lc.playMinutes)}" else ""
                        "Avg Lv.${lc.computedAvgLevel}$t"
                    } else "Not recorded",
                    team = lc?.team.orEmpty(),
                    small = small,
                )
                CompareRunLine(
                    owner = right.trainerName,
                    accent = COMPARE_RIGHT_ACCENT,
                    header = if (rc != null) {
                        val t = if (rc.playMinutes > 0) " · ${formatPlaytimeCompact(rc.playMinutes)}" else ""
                        "Avg Lv.${rc.computedAvgLevel}$t"
                    } else "Not recorded",
                    team = rc?.team.orEmpty(),
                    small = small,
                )
            }
        }
    }
}

@Composable
private fun CompareRunLine(
    owner: String,
    accent: Color,
    header: String,
    team: List<HubMonSummary>,
    small: GbaTextMetrics,
) {
    Column {
        GbaText("$owner: $header", accent, OptionColors.mutedShadow, small, maxLines = 1)
        if (team.isNotEmpty()) {
            val summary = team.joinToString(" · ") { mon ->
                "${if (mon.shiny) "★" else ""}${mon.name} Lv.${mon.level}"
            }
            GbaText(summary, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 2)
        }
    }
}

@Composable
private fun ComparePlayerPicker(
    title: String,
    candidates: List<HubPlayer>,
    myPlayerId: String,
    currentSelectedId: String,
    otherSelectedId: String,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(title = title, m = m, trailing = "${candidates.size} TRAINERS")
        Spacer(Modifier.height(u * 2.5f))
        OptionButton("BACK", small, onClick = onBack)
        Spacer(Modifier.height(u * 2.5f))
        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize().padding(u * 3),
                verticalArrangement = Arrangement.spacedBy(u * 1.5f),
            ) {
                items(candidates, key = { it.playerId }) { c ->
                    val isMe = c.playerId == myPlayerId
                    val isCurrent = c.playerId == currentSelectedId
                    val isOther = c.playerId == otherSelectedId
                    val tag = when {
                        isCurrent -> " [SELECTED]"
                        isOther -> " [OPPONENT]"
                        else -> ""
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .focusRow(selected = isCurrent)
                            .soundClickable { onPick(c.playerId) }
                            .menuFocusAction(true) { onPick(c.playerId) }
                            .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                            .padding(vertical = u * 2.5f, horizontal = u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (c.rank > 0) {
                            GbaText("#${c.rank}", OptionColors.value, OptionColors.valueShadow, small, Modifier.width(u * 24))
                        }
                        if (c.online) {
                            Box(Modifier.size(u * 4).clip(CircleShape).background(Color(0xFF38C858)))
                            Spacer(Modifier.width(u * 2))
                        }
                        Column(Modifier.weight(1f)) {
                            GbaText(
                                "${c.trainerName}${if (isMe) " (YOU)" else ""}$tag",
                                OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                                maxLines = 1,
                            )
                            val cMaxBdg = badgeDefsForGame(c.gameId).size
                            GbaText(
                                "Badges ${c.badgeCount}/$cMaxBdg · Dex ${c.pokedexCaught} · ${c.battleWins}W-${c.battleLosses}L · E4 ${c.e4Clears}x",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                                maxLines = 1,
                            )
                        }
                        GbaText("PICK >", OptionColors.value, OptionColors.valueShadow, small)
                    }
                }
            }
        }
    }
}
