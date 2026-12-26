package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.data.MEGA_CATALOG
import com.pokedaisy.app.companion.data.MegaSpec
import com.pokedaisy.app.companion.data.MegaStatus
import com.pokedaisy.app.companion.data.MegaTrackerState
import com.pokedaisy.app.companion.data.pad
import com.pokedaisy.app.companion.data.spriteAsset
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing
import kotlinx.coroutines.launch

enum class MegaTrackerFilter(val label: String, val shortLabel: String) {
    ALL("ALL", "ALL"),
    CAUGHT("CAUGHT", "CAUGHT"),
    SEEN("SEEN", "SEEN"),
    UNDISCOVERED("UNDISCOVERED", "UNDISC."),
}

private val MegaCaughtBg = Color(0xFF174A2E)
private val MegaCaughtFg = Color(0xFF7CFC00)
private val MegaSeenBg = Color(0xFF523C0E)
private val MegaSeenFg = Color(0xFFFFD54F)
private val MegaHiddenBg = Color(0xFF282E3E)
private val MegaHiddenFg = Color(0xFF9EA8C0)
private val MegaRocketBg = Color(0xFF5A1620)
private val MegaRocketFg = Color(0xFFFF7A8A)
private val MegaRocketClearedBg = Color(0xFF1E3F2C)
private val MegaRocketClearedFg = Color(0xFF8BE2A8)
private val MegaSilhouetteDark = Color(0xFF1A2030)
private val MegaSilhouetteLight = Color(0xFF3E4658)

/**
 * 100% controller-playable Mega Pokemon Tracker for HeartGold Reloaded.
 *
 * Reads live `MegaTrackerState` directly from SaveData RAM (`VarsFlags`) via `Gen4Reader.kt`
 * (works 100% offline!). Supports:
 *  - D-pad navigation across filter chips and Mega cards
 *  - X / Y to cycle status filters (`ALL`, `CAUGHT`, `SEEN`, `UNDISCOVERED`)
 *  - L2 / R2 for fast page scrolling (and stepping through Megas in the Detail Inspector)
 *  - A to open the Detail Inspector (`OptionOverlay`), B to close
 */
@Composable
fun MegaTrackerPane(
    tracker: MegaTrackerState?,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val state = tracker ?: MegaTrackerState.EMPTY
    val liveRam = tracker != null
    val shortScreen = LocalShortCompanion.current

    var filter by remember { mutableStateOf(MegaTrackerFilter.ALL) }
    var inspectedIndex by remember { mutableStateOf<Int?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val filtered = remember(filter, state) {
        MEGA_CATALOG.filter { spec ->
            when (filter) {
                MegaTrackerFilter.ALL -> true
                MegaTrackerFilter.CAUGHT -> state.statusOf(spec.index) == MegaStatus.CAUGHT
                MegaTrackerFilter.SEEN -> state.statusOf(spec.index) == MegaStatus.SEEN
                MegaTrackerFilter.UNDISCOVERED -> state.statusOf(spec.index) == MegaStatus.UNDISCOVERED
            }
        }
    }

    LaunchedEffect(filter) {
        listState.scrollToItem(0)
    }

    // Controller shortcuts:
    //  - List open: X/Y cycle filters, L2/R2 page-scroll by 5 cards.
    //  - Detail open: L2/Y previous Mega, R2/X next Mega (B handled by OptionOverlay).
    CompanionKeyHandler { key, repeat ->
        if (repeat) return@CompanionKeyHandler false
        val openIdx = inspectedIndex
        if (openIdx != null) {
            val pos = filtered.indexOfFirst { it.index == openIdx }
            when (key) {
                MenuKey.L2, MenuKey.Y -> {
                    if (filtered.size > 1 && pos >= 0) {
                        inspectedIndex = filtered[(pos - 1 + filtered.size) % filtered.size].index
                        true
                    } else false
                }
                MenuKey.R2, MenuKey.X -> {
                    if (filtered.size > 1 && pos >= 0) {
                        inspectedIndex = filtered[(pos + 1) % filtered.size].index
                        true
                    } else false
                }
                else -> false
            }
        } else {
            val filters = MegaTrackerFilter.entries
            when (key) {
                MenuKey.X -> {
                    filter = filters[(filters.indexOf(filter) + 1) % filters.size]
                    true
                }
                MenuKey.Y -> {
                    filter = filters[(filters.indexOf(filter) - 1 + filters.size) % filters.size]
                    true
                }
                MenuKey.R2 -> {
                    if (filtered.isNotEmpty()) {
                        val target = (listState.firstVisibleItemIndex + 5).coerceAtMost(filtered.lastIndex)
                        scope.launch { listState.animateScrollToItem(target) }
                        true
                    } else false
                }
                MenuKey.L2 -> {
                    if (filtered.isNotEmpty()) {
                        val target = (listState.firstVisibleItemIndex - 5).coerceAtLeast(0)
                        scope.launch { listState.animateScrollToItem(target) }
                        true
                    } else false
                }
                else -> false
            }
        }
    }

    Box(modifier) {
        OptionListWindow(m, Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(u * 4),
                verticalArrangement = Arrangement.spacedBy(u * 2.5f),
            ) {
                // Summary Header
                MegaSummaryHeader(
                    state = state,
                    liveRam = liveRam,
                    shortScreen = shortScreen,
                    m = m,
                    small = small,
                )

                // Filter Chips Row (ALL / CAUGHT / SEEN / UNDISCOVERED)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(u * 2),
                ) {
                    MegaTrackerFilter.entries.forEachIndexed { idx, f ->
                        val count = when (f) {
                            MegaTrackerFilter.ALL -> state.totalCount
                            MegaTrackerFilter.CAUGHT -> state.caughtCount
                            MegaTrackerFilter.SEEN -> state.seenOnlyCount
                            MegaTrackerFilter.UNDISCOVERED -> state.undiscoveredCount
                        }
                        val label = if (shortScreen) "${f.shortLabel} $count" else "${f.shortLabel} ($count)"
                        OptionButton(
                            label = label,
                            m = small,
                            emphasis = filter == f,
                            sidePadding = 4,
                            verticalPadding = 3,
                            modifier = Modifier.weight(1f).then(
                                if (idx == 0 && filtered.isEmpty()) Modifier.focusLanding("world-megas-empty", take = true)
                                else Modifier
                            ),
                            onClick = { filter = f },
                        )
                    }
                }

                // Controller shortcut hint line
                GbaText(
                    "A: DETAILS · X/Y: FILTER · L2/R2: PAGE · WEEKLY RESPAWN EVERY SUNDAY",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 1,
                )

                // Scrollable Mega List
                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        val emptyMsg = when (filter) {
                            MegaTrackerFilter.CAUGHT -> "No Mega Pokemon caught yet — explore Kanto routes to challenge them!"
                            MegaTrackerFilter.SEEN -> "No Seen-only Megas right now — every discovered Mega has been caught!"
                            MegaTrackerFilter.UNDISCOVERED -> "Incredible! Every Mega Pokemon has been discovered!"
                            MegaTrackerFilter.ALL -> "No Mega entries found."
                        }
                        GbaText(emptyMsg, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 3)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(u * 2),
                    ) {
                        itemsIndexed(filtered, key = { _, spec -> spec.index }) { idx, spec ->
                            MegaCardRow(
                                spec = spec,
                                status = state.statusOf(spec.index),
                                stoneClaimed = state.isStoneClaimed(spec.index),
                                clearedThisWeek = liveRam && state.isClearedThisWeek(spec.index),
                                rocketCleared = liveRam && spec.rocketGuarded && state.isRocketGuardCleared(spec.rocketGuardFlag),
                                liveRam = liveRam,
                                stripe = idx % 2 == 1,
                                landing = idx == 0,
                                filterKey = filter,
                                m = m,
                                small = small,
                                onClick = { inspectedIndex = spec.index },
                            )
                        }
                    }
                }
            }
        }

        // Detail Inspector Overlay (A to open, B to close)
        val openSpec = inspectedIndex?.let { idx -> MEGA_CATALOG.getOrNull(idx) }
        if (openSpec != null) {
            val posInFiltered = filtered.indexOfFirst { it.index == openSpec.index }
            MegaDetailOverlay(
                spec = openSpec,
                state = state,
                liveRam = liveRam,
                canStep = filtered.size > 1 && posInFiltered >= 0,
                stepLabel = if (posInFiltered >= 0) "${posInFiltered + 1} / ${filtered.size}" else "#${openSpec.index + 1} / ${state.totalCount}",
                onPrev = {
                    if (filtered.size > 1 && posInFiltered >= 0) {
                        inspectedIndex = filtered[(posInFiltered - 1 + filtered.size) % filtered.size].index
                    }
                },
                onNext = {
                    if (filtered.size > 1 && posInFiltered >= 0) {
                        inspectedIndex = filtered[(posInFiltered + 1) % filtered.size].index
                    }
                },
                onDismiss = { inspectedIndex = null },
                m = m,
                small = small,
            )
        }
    }
}

@Composable
private fun MegaSummaryHeader(
    state: MegaTrackerState,
    liveRam: Boolean,
    shortScreen: Boolean,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
) {
    val u = m.u
    val total = state.totalCount.coerceAtLeast(1)
    val caughtFrac = (state.caughtCount.toFloat() / total).coerceIn(0f, 1f)
    val seenOnlyFrac = (state.seenOnlyCount.toFloat() / total).coerceIn(0f, 1f - caughtFrac)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(u * 2.5f))
            .background(OptionColors.well)
            .padding(horizontal = u * 4, vertical = u * 3),
        verticalArrangement = Arrangement.spacedBy(u * 2),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GbaText(
                if (liveRam) "MEGA TRACKER · LIVE RAM" else "MEGA TRACKER · OFFLINE CATALOG",
                OptionColors.value,
                OptionColors.valueShadow,
                small,
            )
            val ringLabel = when {
                !liveRam -> "46 MEGAS"
                state.hasMegaRing -> "RING OK · STONES ${state.stonesCount}/${state.totalCount}"
                else -> "OAK IN GOLDENROD · STONES ${state.stonesCount}/${state.totalCount}"
            }
            GbaText(
                ringLabel,
                if (liveRam && state.hasMegaRing) MegaCaughtFg else OptionColors.label,
                OptionColors.labelShadow,
                small,
            )
        }

        // Caught / Seen / Undiscovered counters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(u * 3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryStatPill("CAUGHT", "${state.caughtCount}/${state.totalCount}", MegaCaughtBg, MegaCaughtFg, small, Modifier.weight(1f))
            SummaryStatPill("SEEN", "${state.seenCount}/${state.totalCount}", MegaSeenBg, MegaSeenFg, small, Modifier.weight(1f))
            SummaryStatPill(
                if (shortScreen) "UNDISC." else "UNDISCOVERED",
                "${state.undiscoveredCount}/${state.totalCount}",
                MegaHiddenBg,
                MegaHiddenFg,
                small,
                Modifier.weight(1f),
            )
        }

        // Stacked progress bar: Caught (emerald) + Seen-only (gold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(u * 3.5f)
                .clip(RoundedCornerShape(u * 1.5f))
                .background(Color(0xFF1A1E2B)),
        ) {
            Row(Modifier.fillMaxSize()) {
                if (caughtFrac > 0f) {
                    Box(Modifier.fillMaxHeight().weight(caughtFrac).background(MegaCaughtFg))
                }
                if (seenOnlyFrac > 0f) {
                    Box(Modifier.fillMaxHeight().weight(seenOnlyFrac).background(MegaSeenFg))
                }
                val rem = (1f - caughtFrac - seenOnlyFrac).coerceAtLeast(0f)
                if (rem > 0f) {
                    Spacer(Modifier.weight(rem))
                }
            }
        }

        if (!liveRam) {
            GbaText(
                "Launch HeartGold Reloaded to sync live Seen, Caught, Mega Stone, and Sunday respawn flags.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun SummaryStatPill(
    label: String,
    value: String,
    bg: Color,
    fg: Color,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = small.u
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(u * 2))
            .background(bg)
            .padding(horizontal = u * 3, vertical = u * 1.5f),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GbaText(label, fg.copy(alpha = 0.85f), Color(0x88000000), small, maxLines = 1)
        Spacer(Modifier.width(u * 2))
        GbaText(value, fg, Color(0xAA000000), small, maxLines = 1)
    }
}

@Composable
private fun MegaCardRow(
    spec: MegaSpec,
    status: MegaStatus,
    stoneClaimed: Boolean,
    clearedThisWeek: Boolean,
    rocketCleared: Boolean,
    liveRam: Boolean,
    stripe: Boolean,
    landing: Boolean,
    filterKey: MegaTrackerFilter,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onClick: () -> Unit,
) {
    val u = m.u
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val discovered = status != MegaStatus.UNDISCOVERED
    val shape = RoundedCornerShape(u * 2.5f)
    val silhouette = remember(OptionColors.dark) {
        ColorFilter.tint(if (OptionColors.dark) MegaSilhouetteDark else MegaSilhouetteLight, BlendMode.SrcIn)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (landing) Modifier.focusLanding("world-megas-$filterKey", take = true) else Modifier)
            .clip(shape)
            .gbaFocusRing(focused, shape)
            .background(
                when {
                    focused -> OptionColors.rowSelected
                    stripe -> OptionColors.rowStripe
                    else -> OptionColors.well.copy(alpha = 0.55f)
                }
            )
            .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 4 * u.toPx()) }
            .soundClickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = u * 3, vertical = u * 2.5f),
    ) {
        // Species Picture (silhouette if Undiscovered, full color + Poké Ball badge if Seen/Caught)
        Box(
            modifier = Modifier
                .size(u * 32)
                .clip(RoundedCornerShape(u * 2))
                .background(OptionColors.well),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.alpha(if (discovered) 1f else 0.72f)) {
                SpeciesPicture(
                    species = spec.speciesId,
                    asset = spriteAsset("pokemon", spec.speciesId),
                    size = u * 28,
                    fit = true,
                    colorFilter = if (discovered) null else silhouette,
                )
            }
            if (discovered) {
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd).padding(u * 1),
                ) {
                    DexMark(
                        caught = status == MegaStatus.CAUGHT,
                        seen = true,
                        modifier = Modifier.size(u * 10),
                    )
                }
            }
        }

        Spacer(Modifier.width(u * 4))

        // Species, Mega Stone, Location & Level
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(u * 1),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u * 2.5f),
            ) {
                GbaText(
                    "#${(spec.index + 1).pad(2)}",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
                GbaText(
                    spec.megaName.uppercase(),
                    if (discovered) OptionColors.label else OptionColors.muted,
                    if (discovered) OptionColors.labelShadow else OptionColors.mutedShadow,
                    m,
                    maxLines = 1,
                )
            }
            val stoneTag = if (stoneClaimed) "${spec.stoneName} [OK]" else spec.stoneName
            val respawnTag = when {
                !liveRam -> ""
                clearedThisWeek -> " · SUN RESPAWN"
                else -> " · ACTIVE"
            }
            GbaText(
                "${spec.location} · Lv.${spec.level} · $stoneTag$respawnTag",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 1,
            )
        }

        Spacer(Modifier.width(u * 3))

        // Right-side Badges: Rocket Guard + Status Pill
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(u * 1.5f),
        ) {
            val (statusLabel, statusBg, statusFg) = when (status) {
                MegaStatus.CAUGHT -> Triple("CAUGHT", MegaCaughtBg, MegaCaughtFg)
                MegaStatus.SEEN -> Triple("SEEN", MegaSeenBg, MegaSeenFg)
                MegaStatus.UNDISCOVERED -> Triple("UNDISC.", MegaHiddenBg, MegaHiddenFg)
            }
            StatusBadgePill(statusLabel, statusBg, statusFg, small)

            if (spec.rocketGuarded) {
                StatusBadgePill(
                    label = if (rocketCleared) "R CLEAR" else "R GUARD",
                    bg = if (rocketCleared) MegaRocketClearedBg else MegaRocketBg,
                    fg = if (rocketCleared) MegaRocketClearedFg else MegaRocketFg,
                    small = small,
                )
            }
        }
    }
}

@Composable
private fun StatusBadgePill(
    label: String,
    bg: Color,
    fg: Color,
    small: GbaTextMetrics,
) {
    val u = small.u
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(u * 1.5f))
            .background(bg)
            .padding(horizontal = u * 2.5f, vertical = u * 1f),
    ) {
        GbaText(label, fg, Color(0x99000000), small, maxLines = 1)
    }
}

@Composable
private fun MegaDetailOverlay(
    spec: MegaSpec,
    state: MegaTrackerState,
    liveRam: Boolean,
    canStep: Boolean,
    stepLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
) {
    val u = m.u
    val status = state.statusOf(spec.index)
    val discovered = status != MegaStatus.UNDISCOVERED
    val stoneClaimed = liveRam && state.isStoneClaimed(spec.index)
    val clearedThisWeek = liveRam && state.isClearedThisWeek(spec.index)
    val rocketCleared = liveRam && spec.rocketGuarded && state.isRocketGuardCleared(spec.rocketGuardFlag)
    val silhouette = remember(OptionColors.dark) {
        ColorFilter.tint(if (OptionColors.dark) MegaSilhouetteDark else MegaSilhouetteLight, BlendMode.SrcIn)
    }
    val scroll = rememberScrollState()

    OptionOverlay(onDismiss = onDismiss) {
        OptionListWindow(m, Modifier.fillMaxWidth(0.94f)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(u * 5),
                verticalArrangement = Arrangement.spacedBy(u * 3),
            ) {
                // Header: Large Sprite + Name + Status + Step Counter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u * 4),
                ) {
                    Box(
                        modifier = Modifier
                            .size(u * 46)
                            .clip(RoundedCornerShape(u * 3))
                            .background(OptionColors.well)
                            .border(1.dp, OptionColors.divider, RoundedCornerShape(u * 3)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.alpha(if (discovered) 1f else 0.72f)) {
                            SpeciesPicture(
                                species = spec.speciesId,
                                asset = spriteAsset("pokemon", spec.speciesId),
                                size = u * 40,
                                fit = true,
                                colorFilter = if (discovered) null else silhouette,
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(u * 1.5f),
                    ) {
                        GbaText(
                            spec.megaName.uppercase(),
                            OptionColors.value,
                            OptionColors.valueShadow,
                            m,
                            maxLines = 2,
                        )
                        GbaText(
                            "Mega #${(spec.index + 1).pad(2)} / ${state.totalCount} · Nat. #${spec.nationalDex.pad(3)} · ${spec.name}",
                            OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(u * 2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val (statusLabel, statusBg, statusFg) = when (status) {
                                MegaStatus.CAUGHT -> Triple("CAUGHT", MegaCaughtBg, MegaCaughtFg)
                                MegaStatus.SEEN -> Triple("SEEN", MegaSeenBg, MegaSeenFg)
                                MegaStatus.UNDISCOVERED -> Triple("UNDISCOVERED", MegaHiddenBg, MegaHiddenFg)
                            }
                            StatusBadgePill(statusLabel, statusBg, statusFg, small)
                            GbaText(stepLabel, OptionColors.muted, OptionColors.mutedShadow, small)
                        }
                    }
                }

                // Location & Level Info Block
                DetailInfoBlock(
                    heading = "LOCATION & ENCOUNTER",
                    primary = "${spec.location} (${spec.region}) · Lv. ${spec.level}",
                    secondary = spec.areaHint.ifBlank {
                        "Radiates intense Mega Energy in the overworld — approach to hear its distinct cry."
                    },
                    small = small,
                )

                // Mega Stone Reward Block (with live item icon!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(u * 2))
                        .background(OptionColors.well)
                        .padding(horizontal = u * 4, vertical = u * 3),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(u * 3),
                ) {
                    ItemIcon(
                        asset = spriteAsset("items", spec.stoneItemId),
                        size = u * 24,
                        centerArt = true,
                        pixelated = true,
                    )
                    if (spec.secondaryStoneItemId > 0) {
                        ItemIcon(
                            asset = spriteAsset("items", spec.secondaryStoneItemId),
                            size = u * 24,
                            centerArt = true,
                            pixelated = true,
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u * 1)) {
                        GbaText(
                            "MEGA STONE REWARD: ${spec.stoneName.uppercase()}",
                            OptionColors.label,
                            OptionColors.labelShadow,
                            small,
                            maxLines = 2,
                        )
                        GbaText(
                            when {
                                !liveRam -> "Awarded automatically on your first catch or defeat of this Mega."
                                stoneClaimed -> "CLAIMED — Already unlocked in your save!"
                                else -> "UNCLAIMED — Catch or defeat this wild Mega to claim its stone."
                            },
                            if (stoneClaimed) MegaCaughtFg else OptionColors.muted,
                            OptionColors.mutedShadow,
                            small,
                            maxLines = 2,
                        )
                    }
                }

                // Weekly Respawn Status
                val respawnHeading = when {
                    !liveRam -> "WEEKLY RESPAWN"
                    clearedThisWeek -> "RESPAWN STATUS: AWAITING SUNDAY"
                    else -> "RESPAWN STATUS: ACTIVE ON MAP"
                }
                val respawnBody = when {
                    !liveRam -> "Wild Mega encounters respawn every Sunday (RTC weekly rollover). Seen, Caught, and Mega Stones are permanent."
                    clearedThisWeek -> "You already cleared this Mega this week. It will respawn on Sunday (RTC weekly check). Your Seen/Caught/Stone progress stays saved."
                    else -> "Currently spawned on ${spec.location}! Fleeing or losing keeps it on the map; catching or defeating clears it until Sunday."
                }
                DetailInfoBlock(
                    heading = respawnHeading,
                    primary = respawnBody,
                    secondary = "",
                    accentColor = if (liveRam && !clearedThisWeek) MegaCaughtFg else if (clearedThisWeek) MegaSeenFg else OptionColors.label,
                    small = small,
                )

                // Team Rocket Guard Warning (if guarded)
                if (spec.rocketGuarded) {
                    val guardBg = if (rocketCleared) MegaRocketClearedBg else MegaRocketBg
                    val guardFg = if (rocketCleared) MegaRocketClearedFg else MegaRocketFg
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(u * 2))
                            .background(guardBg)
                            .padding(horizontal = u * 4, vertical = u * 3),
                        verticalArrangement = Arrangement.spacedBy(u * 1),
                    ) {
                        GbaText(
                            if (rocketCleared) "TEAM ROCKET GUARD — DEFEATED" else "TEAM ROCKET GUARD WARNING",
                            guardFg,
                            Color(0xAA000000),
                            small,
                        )
                        GbaText(
                            if (rocketCleared) {
                                "The Operation: Primal Reversion guard blocking ${spec.name} has been defeated. Path is permanently open!"
                            } else {
                                spec.rocketGuardHint.ifBlank {
                                    "A Team Rocket blocking trainer guards the path to this Mega! Defeat them once to clear the way permanently."
                                }
                            },
                            Color.White.copy(alpha = 0.92f),
                            Color(0x99000000),
                            small,
                            maxLines = 3,
                        )
                    }
                }

                // Bottom Action Row (PREV / NEXT / CLOSE)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(u * 2),
                ) {
                    OptionButton(
                        label = "PREV (L2)",
                        m = small,
                        enabled = canStep,
                        modifier = Modifier.weight(1f),
                        onClick = onPrev,
                    )
                    OptionButton(
                        label = "NEXT (R2)",
                        m = small,
                        enabled = canStep,
                        modifier = Modifier.weight(1f),
                        onClick = onNext,
                    )
                    OptionButton(
                        label = "CLOSE (B)",
                        m = small,
                        emphasis = true,
                        focusStart = true,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailInfoBlock(
    heading: String,
    primary: String,
    secondary: String,
    small: GbaTextMetrics,
    accentColor: Color = OptionColors.label,
) {
    val u = small.u
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(u * 2))
            .background(OptionColors.well)
            .padding(horizontal = u * 4, vertical = u * 3),
        verticalArrangement = Arrangement.spacedBy(u * 1),
    ) {
        GbaText(heading, accentColor, OptionColors.labelShadow, small)
        GbaText(primary, OptionColors.value, OptionColors.valueShadow, small, maxLines = 3)
        if (secondary.isNotBlank()) {
            GbaText(secondary, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 3)
        }
    }
}
