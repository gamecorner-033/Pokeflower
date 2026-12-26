package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.pokedaisy.app.companion.data.Gen13Engine
import com.pokedaisy.app.companion.data.RecompCatalog
import com.pokedaisy.app.companion.data.RecompGame
import com.pokedaisy.app.companion.data.RecompModDiagnostics
import com.pokedaisy.app.companion.data.RecompModIndexEntry
import com.pokedaisy.app.companion.data.RecompModManifest
import com.pokedaisy.app.companion.data.RecompModState
import com.pokedaisy.app.companion.i18n.tk
import com.pokedaisy.app.companion.i18n.tr
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing

data class RecompRuntimeStatus(
    val installed: Boolean = false,
    val installedVersion: String? = null,
    val latestVersion: String? = null,
    val storagePath: String? = null,
    val modsPath: String? = null,
    val installing: Boolean = false,
    val installStatus: String? = null,
    val canInstallDirectly: Boolean = true,
    val canManageFiles: Boolean = true,
)

data class RecompModsUiState(
    val manifests: List<RecompModManifest> = emptyList(),
    val modState: RecompModState = RecompModState(),
    val selectedGame: RecompGame? = null,
    val engineMode: Gen13Engine = Gen13Engine.AUTO,
    val runtime: RecompRuntimeStatus = RecompRuntimeStatus(),
    val indexEntries: List<RecompModIndexEntry> = emptyList(),
    val indexLoading: Boolean = false,
    val indexError: String? = null,
    val installingModId: String? = null,
    val initialTab: Int = 0, // 0=INSTALLED, 1=BROWSE, 2=RUNTIME
)

class RecompModsActions(
    val onBack: () -> Unit,
    val onSelectGame: (RecompGame?) -> Unit,
    val onToggleMod: (RecompModManifest, Boolean) -> Unit,
    val onMoveMod: (String, Int) -> Unit,
    val onToggleCompatOverride: (String, RecompGame, Boolean) -> Unit,
    val onToggleSafeMode: (Boolean) -> Unit,
    val onImportZip: () -> Unit,
    val onDeleteMod: (RecompModManifest) -> Unit,
    val onRefreshIndex: () -> Unit,
    val onInstallIndexMod: (RecompModIndexEntry) -> Unit,
    val onSetEngineMode: (Gen13Engine) -> Unit,
    val onInstallRuntime: () -> Unit,
    val onOpenReleases: () -> Unit,
    val onRefresh: () -> Unit,
)

private enum class ModRowAction {
    TOGGLE,
    MOVE_UP,
    MOVE_DOWN,
    TRY_ANYWAY,
    DELETE,
}

@Composable
fun RecompModsScreen(
    state: RecompModsUiState,
    actions: RecompModsActions,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember(state.initialTab) { mutableIntStateOf(state.initialTab.coerceIn(0, 2)) }
    var showGamePicker by remember { mutableStateOf(false) }
    var showEnginePicker by remember { mutableStateOf(false) }
    var actionMod by remember { mutableStateOf<RecompModManifest?>(null) }
    var deleteTarget by remember { mutableStateOf<RecompModManifest?>(null) }
    var browseQuery by remember { mutableStateOf("") }
    var indexAutoFetched by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab, state.indexEntries.isEmpty(), state.indexLoading, state.indexError) {
        if (activeTab == 1 && !indexAutoFetched && state.indexEntries.isEmpty() && !state.indexLoading && state.indexError == null) {
            indexAutoFetched = true
            actions.onRefreshIndex()
        }
    }

    val overlayOpen = showGamePicker || showEnginePicker || actionMod != null || deleteTarget != null
    CompanionKeyHandler { key, repeat ->
        if (repeat || overlayOpen) return@CompanionKeyHandler false
        when (key) {
            MenuKey.L2 -> { activeTab = (activeTab + 2) % 3; true }
            MenuKey.R2 -> { activeTab = (activeTab + 1) % 3; true }
            else -> false
        }
    }

    val edge = LocalEdgeInsets.current
    val dir = LocalLayoutDirection.current
    val es = edge.calculateStartPadding(dir)
    val ee = edge.calculateEndPadding(dir)
    val et = edge.calculateTopPadding()
    val eb = edge.calculateBottomPadding()
    val margin = libraryMargin

    val ordered = remember(state.manifests, state.modState) {
        state.modState.effectiveOrder(state.manifests)
    }
    val diagnostics = remember(ordered, state.modState, state.selectedGame) {
        state.modState.diagnostics(ordered, state.selectedGame)
    }
    val orderIndex = remember(ordered) {
        ordered.mapIndexed { idx, manifest -> manifest.id to idx }.toMap()
    }
    val installedById = remember(state.manifests) {
        state.manifests.associateBy { it.id }
    }

    Box(modifier.fillMaxSize()) {
        AppBackdrop()
        Column(Modifier.fillMaxSize()) {
            LibraryHeaderBar(
                title = tk("RECOMP MODS"),
                m = m,
                onBack = actions.onBack,
                logo = false,
                edge = PaddingValues(start = es, end = ee, top = et),
            ) {
                LibraryHeaderIcon(
                    icon = Icons.Filled.Refresh,
                    label = tr("REFRESH"),
                    m = m,
                    onClick = if (activeTab == 1) actions.onRefreshIndex else actions.onRefresh,
                )
            }
            Spacer(Modifier.height(m.u * 4))
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = es + margin, end = ee + margin, bottom = eb + margin),
            ) {
                // Top 3 tabs: INSTALLED / BROWSE / RUNTIME
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(m.u * 4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tabs = listOf(tk("INSTALLED"), tk("BROWSE"), tk("RUNTIME"))
                    tabs.forEachIndexed { idx, label ->
                        OptionButton(
                            label = label,
                            m = small,
                            emphasis = activeTab == idx,
                            rainbow = false,
                            modifier = Modifier.weight(1f),
                            onClick = { activeTab = idx },
                        )
                    }
                }
                Spacer(Modifier.height(m.u * 5))

                when (activeTab) {
                    0 -> InstalledModsTab(
                        state = state,
                        ordered = ordered,
                        diagnostics = diagnostics,
                        orderIndex = orderIndex,
                        actions = actions,
                        m = m,
                        small = small,
                        onOpenGamePicker = { showGamePicker = true },
                        onOpenBrowse = { activeTab = 1 },
                        onSelectMod = { actionMod = it },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    1 -> BrowseModsTab(
                        state = state,
                        installedById = installedById,
                        query = browseQuery,
                        onQueryChange = { browseQuery = it },
                        actions = actions,
                        m = m,
                        small = small,
                        onOpenGamePicker = { showGamePicker = true },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    else -> RuntimeTab(
                        state = state,
                        actions = actions,
                        m = m,
                        small = small,
                        onOpenEnginePicker = { showEnginePicker = true },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }

        // Game filter OptionSelector (ALL GAMES + 11 RecompGame entries)
        if (showGamePicker) {
            val options: List<RecompGame?> = listOf(null) + RecompGame.entries
            OptionSelector(
                title = tk("FILTER"),
                options = options,
                selected = state.selectedGame,
                label = { g -> g?.displayName ?: tk("ALL GAMES") },
                m = m,
                subtitle = { g -> g?.generation?.label ?: tk("GLOBAL") },
                onPick = { picked ->
                    showGamePicker = false
                    actions.onSelectGame(picked)
                },
                onDismiss = { showGamePicker = false },
            )
        }

        // Engine picker OptionSelector (AUTO / RECOMP / EMULATOR)
        if (showEnginePicker) {
            OptionSelector(
                title = tk("GEN 1-3 ENGINE"),
                options = Gen13Engine.entries,
                selected = state.engineMode,
                label = { it.label },
                m = m,
                note = tk("AUTO uses Gen1Recomp when installed and falls back to the emulator. ROM hacks and non-US ROMs always use the emulator."),
                onPick = { picked ->
                    showEnginePicker = false
                    actions.onSetEngineMode(picked)
                },
                onDismiss = { showEnginePicker = false },
            )
        }

        // Per-mod action sheet
        actionMod?.let { mod ->
            val currentMod = state.manifests.firstOrNull { it.id == mod.id } ?: mod
            val game = state.selectedGame
            val compatible = game == null || currentMod.supportsGame(game)
            val overridden = game != null && state.modState.isCompatOverridden(currentMod.id, game)
            val canToggle = compatible || overridden
            val enabled = state.modState.isEnabled(currentMod.id, game, currentMod)
            val idx = orderIndex[currentMod.id] ?: -1

            val modActions = buildList {
                if (canToggle) add(ModRowAction.TOGGLE)
                if (idx > 0) add(ModRowAction.MOVE_UP)
                if (idx >= 0 && idx < ordered.lastIndex) add(ModRowAction.MOVE_DOWN)
                if (game != null && !compatible) add(ModRowAction.TRY_ANYWAY)
                if (state.runtime.canManageFiles) add(ModRowAction.DELETE)
            }

            val noteParts = buildList {
                add(if (enabled) tr("ENABLED") else tr("DISABLED"))
                if (idx >= 0) add(tr("ORDER #{0}", idx + 1))
                if (currentMod.version.isNotBlank()) add("v${currentMod.version}")
                if (game != null && !compatible) {
                    add(if (overridden) tr("TRY ANYWAY") else tr("INCOMPATIBLE"))
                }
            }

            OptionSelector<ModRowAction?>(
                title = currentMod.name,
                options = modActions,
                selected = null,
                label = { act ->
                    when (act) {
                        ModRowAction.TOGGLE -> if (enabled) tk("DISABLED") else tk("ENABLED")
                        ModRowAction.MOVE_UP -> tk("MOVE UP")
                        ModRowAction.MOVE_DOWN -> tk("MOVE DOWN")
                        ModRowAction.TRY_ANYWAY -> tk("TRY ANYWAY")
                        ModRowAction.DELETE -> tk("DELETE")
                        null -> ""
                    }
                },
                m = m,
                note = noteParts.joinToString("  ·  "),
                badge = { act ->
                    when (act) {
                        ModRowAction.TRY_ANYWAY -> if (overridden) tk("ON") else tk("OFF")
                        else -> null
                    }
                },
                onPick = { act ->
                    actionMod = null
                    when (act) {
                        ModRowAction.TOGGLE -> actions.onToggleMod(currentMod, !enabled)
                        ModRowAction.MOVE_UP -> actions.onMoveMod(currentMod.id, -1)
                        ModRowAction.MOVE_DOWN -> actions.onMoveMod(currentMod.id, 1)
                        ModRowAction.TRY_ANYWAY -> {
                            if (game != null) actions.onToggleCompatOverride(currentMod.id, game, !overridden)
                        }
                        ModRowAction.DELETE -> deleteTarget = currentMod
                        null -> Unit
                    }
                },
                onDismiss = { actionMod = null },
            )
        }

        // Delete confirmation dialog
        deleteTarget?.let { mod ->
            OptionConfirm(
                title = tk("DELETE MOD?"),
                message = tr("Remove {0} from your mods folder?", mod.name),
                confirmLabel = tk("DELETE"),
                m = m,
                onConfirm = {
                    deleteTarget = null
                    actions.onDeleteMod(mod)
                },
                onDismiss = { deleteTarget = null },
            )
        }
    }
}

@Composable
private fun InstalledModsTab(
    state: RecompModsUiState,
    ordered: List<RecompModManifest>,
    diagnostics: RecompModDiagnostics,
    orderIndex: Map<String, Int>,
    actions: RecompModsActions,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onOpenGamePicker: () -> Unit,
    onOpenBrowse: () -> Unit,
    onSelectMod: (RecompModManifest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val game = state.selectedGame
    val enabledCount = remember(ordered, state.modState, game) {
        ordered.count { state.modState.isEnabled(it.id, game, it) }
    }
    val compatibleMods = remember(ordered, game) {
        if (game == null) ordered else ordered.filter { it.supportsGame(game) }
    }
    val incompatibleMods = remember(ordered, game) {
        if (game == null) emptyList() else ordered.filterNot { it.supportsGame(game) }
    }

    Column(modifier) {
        // Filter + Add Mod toolbar
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.u * 4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OptionButton(
                label = game?.displayName ?: tk("ALL GAMES"),
                m = small,
                icon = LibraryIcons.Sort,
                rainbow = false,
                modifier = Modifier.weight(1f),
                onClick = onOpenGamePicker,
            )
            if (state.runtime.canManageFiles) {
                OptionButton(
                    label = tk("ADD MOD"),
                    m = small,
                    icon = Icons.Filled.Add,
                    emphasis = ordered.isEmpty(),
                    rainbow = false,
                    onClick = actions.onImportZip,
                )
            }
        }
        Spacer(Modifier.height(m.u * 4))

        // Safe Mode toggle + counts summary
        OptionListWindow(m, Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                OptionLine(
                    label = tk("SAFE MODE"),
                    value = if (state.modState.safeMode) tk("ON") else tk("OFF"),
                    selected = false,
                    m = small,
                    subtitle = tk("Temporarily disable all mods without changing your list"),
                    divider = true,
                ) {
                    actions.onToggleSafeMode(!state.modState.safeMode)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = m.u * 8, vertical = m.u * 3),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GbaText(
                        "${tr("{0} MODS", ordered.size)}  ·  ${tr("{0} ENABLED", enabledCount)}",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                    )
                    OptionBadge(
                        text = if (game == null) tk("GLOBAL") else tk("PER-GAME"),
                        m = small,
                        fill = LibraryBadgeColors.recomp,
                    )
                }
            }
        }
        Spacer(Modifier.height(m.u * 4))

        if (ordered.isEmpty()) {
            OptionListWindow(m, Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = m.u * 8, vertical = m.u * 8),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GbaText(tr("NO MODS INSTALLED"), OptionColors.label, OptionColors.labelShadow, m)
                    Spacer(Modifier.height(m.u * 3))
                    GbaText(
                        tr("Tap ADD MOD to import a mod .zip, or open BROWSE to download from the official index."),
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = Int.MAX_VALUE,
                    )
                    Spacer(Modifier.height(m.u * 6))
                    Row(horizontalArrangement = Arrangement.spacedBy(m.u * 4)) {
                        if (state.runtime.canManageFiles) {
                            OptionButton(
                                label = tk("ADD MOD"),
                                m = small,
                                icon = Icons.Filled.Add,
                                emphasis = true,
                                onClick = actions.onImportZip,
                            )
                        }
                        OptionButton(
                            label = tk("BROWSE"),
                            m = small,
                            icon = Icons.Filled.Search,
                            emphasis = !state.runtime.canManageFiles,
                            onClick = onOpenBrowse,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(m.u * 4),
            ) {
                if (compatibleMods.isNotEmpty()) {
                    item(key = "hdr_compat") {
                        GroupTitleLine(
                            label = if (game == null) tk("LOAD ORDER") else tk("COMPATIBLE"),
                            m = small,
                            first = true,
                        )
                    }
                    itemsIndexed(compatibleMods, key = { _, mod -> "c_${mod.id}" }) { _, mod ->
                        val rank = (orderIndex[mod.id] ?: 0) + 1
                        InstalledModCard(
                            mod = mod,
                            rank = rank,
                            enabled = state.modState.isEnabled(mod.id, game, mod),
                            safeMode = state.modState.safeMode,
                            compatible = true,
                            overridden = false,
                            missingDeps = diagnostics.missingFor(mod.id),
                            conflicts = diagnostics.conflictsFor(mod.id),
                            m = m,
                            small = small,
                            onClick = { onSelectMod(mod) },
                        )
                    }
                }
                if (incompatibleMods.isNotEmpty()) {
                    item(key = "hdr_incompat") {
                        GroupTitleLine(
                            label = tk("INCOMPATIBLE"),
                            m = small,
                            first = compatibleMods.isEmpty(),
                        )
                    }
                    itemsIndexed(incompatibleMods, key = { _, mod -> "i_${mod.id}" }) { _, mod ->
                        val rank = (orderIndex[mod.id] ?: 0) + 1
                        val overridden = game != null && state.modState.isCompatOverridden(mod.id, game)
                        InstalledModCard(
                            mod = mod,
                            rank = rank,
                            enabled = state.modState.isEnabled(mod.id, game, mod),
                            safeMode = state.modState.safeMode,
                            compatible = false,
                            overridden = overridden,
                            missingDeps = diagnostics.missingFor(mod.id),
                            conflicts = diagnostics.conflictsFor(mod.id),
                            m = m,
                            small = small,
                            onClick = { onSelectMod(mod) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledModCard(
    mod: RecompModManifest,
    rank: Int,
    enabled: Boolean,
    safeMode: Boolean,
    compatible: Boolean,
    overridden: Boolean,
    missingDeps: List<String>,
    conflicts: List<String>,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val stack = LocalOverlayStack.current
    val self = remember { FocusRequester() }
    val dimmed = (!compatible && !overridden) || safeMode
    val statusText = if (enabled) tr("ENABLED") else tr("DISABLED")
    val statusColor = when {
        dimmed -> OptionColors.muted
        enabled -> OptionColors.success
        else -> OptionColors.muted
    }

    OptionListWindow(
        m = m,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(self)
            .gbaFocusRing(focused, PixelRoundedShape(m.u * 2))
            .soundClickable(interactionSource = interaction, indication = null) {
                stack?.lastClicked = self
                onClick()
            }
            .semantics { contentDescription = "${mod.name}, $statusText" },
        fill = if (focused) OptionColors.rowSelected else OptionColors.listFill,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .alpha(if (dimmed) 0.65f else 1f)
                .padding(horizontal = m.u * 4, vertical = m.u * 2),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GbaText(
                        text = mod.name,
                        color = OptionColors.label,
                        shadow = OptionColors.labelShadow,
                        m = m,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (mod.version.isNotBlank()) {
                        Spacer(Modifier.width(m.u * 4))
                        GbaText(
                            text = "v${mod.version}",
                            color = OptionColors.muted,
                            shadow = OptionColors.mutedShadow,
                            m = small,
                        )
                    }
                }
                Spacer(Modifier.width(m.u * 4))
                GbaText(
                    text = statusText,
                    color = statusColor,
                    shadow = if (enabled && !dimmed) OptionColors.labelShadow else OptionColors.mutedShadow,
                    m = small,
                )
            }

            Spacer(Modifier.height(m.u * 2))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(m.u * 3),
                verticalArrangement = Arrangement.spacedBy(m.u * 2),
            ) {
                OptionBadge(tr("ORDER #{0}", rank), small, fill = OptionColors.muted)
                mod.category?.takeIf { it.isNotBlank() }?.let { cat ->
                    OptionBadge(cat.uppercase(), small, fill = LibraryBadgeColors.recomp)
                }
                mod.profile?.takeIf { it.isNotBlank() }?.let { prof ->
                    OptionBadge(prof.uppercase(), small, fill = OptionColors.fieldMove)
                }
                if (mod.experimental) {
                    OptionBadge(tk("EXPERIMENTAL"), small, fill = OptionColors.value)
                }
                if (!compatible && overridden) {
                    OptionBadge(tk("TRY ANYWAY"), small, fill = OptionColors.value)
                } else if (!compatible) {
                    OptionBadge(tk("INCOMPATIBLE"), small, fill = LibraryBadgeColors.blocked)
                }
            }

            val detailLine = listOfNotNull(
                mod.author?.takeIf { it.isNotBlank() },
                mod.summary?.takeIf { it.isNotBlank() },
            ).joinToString("  ·  ")
            if (detailLine.isNotBlank()) {
                Spacer(Modifier.height(m.u * 2))
                GbaText(
                    text = detailLine,
                    color = OptionColors.muted,
                    shadow = OptionColors.mutedShadow,
                    m = small,
                    maxLines = 2,
                )
            }

            if (missingDeps.isNotEmpty() || conflicts.isNotEmpty()) {
                Spacer(Modifier.height(m.u * 2))
                missingDeps.forEach { dep ->
                    GbaText(
                        text = tr("MISSING DEPENDENCY: {0}", dep),
                        color = OptionColors.value,
                        shadow = OptionColors.valueShadow,
                        m = small,
                        maxLines = 2,
                    )
                }
                conflicts.forEach { other ->
                    GbaText(
                        text = tr("CONFLICTS WITH: {0}", other),
                        color = OptionColors.value,
                        shadow = OptionColors.valueShadow,
                        m = small,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowseModsTab(
    state: RecompModsUiState,
    installedById: Map<String, RecompModManifest>,
    query: String,
    onQueryChange: (String) -> Unit,
    actions: RecompModsActions,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onOpenGamePicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val game = state.selectedGame
    val filtered = remember(state.indexEntries, game, query) {
        val q = query.trim().lowercase()
        state.indexEntries.filter { entry ->
            val gameOk = game == null || entry.supportsGame(game)
            if (!gameOk) return@filter false
            if (q.isEmpty()) return@filter true
            entry.title.lowercase().contains(q) ||
                entry.id.lowercase().contains(q) ||
                entry.author.lowercase().contains(q) ||
                entry.summary.lowercase().contains(q) ||
                entry.categories.any { it.lowercase().contains(q) } ||
                entry.tags.any { it.lowercase().contains(q) }
        }
    }

    Column(modifier) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.u * 4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OptionButton(
                label = game?.displayName ?: tk("ALL GAMES"),
                m = small,
                icon = LibraryIcons.Sort,
                rainbow = false,
                onClick = onOpenGamePicker,
            )
            OptionTextField(
                value = query,
                onValueChange = onQueryChange,
                m = small,
                modifier = Modifier.weight(1f),
                placeholder = tr("SEARCH"),
                leadingIcon = PixelIcons.search,
            )
        }
        Spacer(Modifier.height(m.u * 4))

        when {
            state.indexLoading && state.indexEntries.isEmpty() -> {
                OptionListWindow(m, Modifier.fillMaxWidth()) {
                    GbaText(
                        text = tr("LOADING MOD INDEX…"),
                        color = OptionColors.muted,
                        shadow = OptionColors.mutedShadow,
                        m = m,
                        modifier = Modifier.padding(horizontal = m.u * 8, vertical = m.u * 6),
                    )
                }
            }
            state.indexError != null && state.indexEntries.isEmpty() -> {
                OptionListWindow(m, Modifier.fillMaxWidth()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = m.u * 8, vertical = m.u * 6),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        GbaText(
                            text = tr("Couldn't load the mod index"),
                            color = OptionColors.value,
                            shadow = OptionColors.valueShadow,
                            m = m,
                            maxLines = Int.MAX_VALUE,
                        )
                        if (state.indexError.isNotBlank()) {
                            Spacer(Modifier.height(m.u * 2))
                            GbaText(
                                text = state.indexError,
                                color = OptionColors.muted,
                                shadow = OptionColors.mutedShadow,
                                m = small,
                                maxLines = 3,
                            )
                        }
                        Spacer(Modifier.height(m.u * 5))
                        OptionButton(
                            label = tk("RETRY"),
                            m = small,
                            emphasis = true,
                            onClick = actions.onRefreshIndex,
                        )
                    }
                }
            }
            filtered.isEmpty() -> {
                OptionListWindow(m, Modifier.fillMaxWidth()) {
                    GbaText(
                        text = tr("NO MODS MATCH"),
                        color = OptionColors.muted,
                        shadow = OptionColors.mutedShadow,
                        m = m,
                        modifier = Modifier.padding(horizontal = m.u * 8, vertical = m.u * 6),
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(m.u * 4),
                ) {
                    itemsIndexed(filtered, key = { _, entry -> entry.id }) { _, entry ->
                        val installed = installedById[entry.id]
                        val effectiveVer = entry.effectiveVersion
                        val hasUpdate = installed != null &&
                            effectiveVer.isNotBlank() &&
                            installed.version.isNotBlank() &&
                            installed.version != effectiveVer
                        val isInstalling = state.installingModId == entry.id
                        val canInstall = state.runtime.canManageFiles &&
                            state.installingModId == null &&
                            entry.downloadUrl != null &&
                            (installed == null || hasUpdate)

                        OptionListWindow(m, Modifier.fillMaxWidth()) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = m.u * 4, vertical = m.u * 2),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            GbaText(
                                                text = entry.title,
                                                color = OptionColors.label,
                                                shadow = OptionColors.labelShadow,
                                                m = m,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (effectiveVer.isNotBlank()) {
                                                Spacer(Modifier.width(m.u * 4))
                                                GbaText(
                                                    text = "v$effectiveVer",
                                                    color = OptionColors.muted,
                                                    shadow = OptionColors.mutedShadow,
                                                    m = small,
                                                )
                                            }
                                        }
                                        if (entry.author.isNotBlank()) {
                                            GbaText(
                                                text = "${tr("AUTHOR")}: ${entry.author}",
                                                color = OptionColors.muted,
                                                shadow = OptionColors.mutedShadow,
                                                m = small,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(m.u * 4))
                                    val buttonLabel = when {
                                        isInstalling -> tk("INSTALLING MOD…")
                                        hasUpdate -> tk("UPDATE")
                                        installed != null -> tk("INSTALLED")
                                        else -> tk("INSTALL MOD")
                                    }
                                    OptionButton(
                                        label = buttonLabel,
                                        m = small,
                                        emphasis = !isInstalling && (installed == null || hasUpdate),
                                        enabled = canInstall,
                                        rainbow = false,
                                        onClick = { actions.onInstallIndexMod(entry) },
                                    )
                                }

                                if (entry.categories.isNotEmpty() || entry.profile != null || entry.experimental) {
                                    Spacer(Modifier.height(m.u * 2))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(m.u * 3),
                                        verticalArrangement = Arrangement.spacedBy(m.u * 2),
                                    ) {
                                        entry.categories.take(2).forEach { cat ->
                                            if (cat.isNotBlank()) {
                                                OptionBadge(cat.uppercase(), small, fill = LibraryBadgeColors.recomp)
                                            }
                                        }
                                        entry.profile?.takeIf { it.isNotBlank() }?.let { prof ->
                                            OptionBadge(prof.uppercase(), small, fill = OptionColors.fieldMove)
                                        }
                                        if (entry.experimental) {
                                            OptionBadge(tk("EXPERIMENTAL"), small, fill = OptionColors.value)
                                        }
                                    }
                                }

                                if (entry.summary.isNotBlank()) {
                                    Spacer(Modifier.height(m.u * 2))
                                    GbaText(
                                        text = entry.summary,
                                        color = OptionColors.muted,
                                        shadow = OptionColors.mutedShadow,
                                        m = small,
                                        maxLines = 3,
                                    )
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
private fun RuntimeTab(
    state: RecompModsUiState,
    actions: RecompModsActions,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onOpenEnginePicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val runtime = state.runtime
    val hasUpdate = runtime.installed &&
        !runtime.latestVersion.isNullOrBlank() &&
        !runtime.installedVersion.isNullOrBlank() &&
        runtime.latestVersion != runtime.installedVersion

    val statusSubtitle = when {
        runtime.installed && hasUpdate ->
            "${tr("VERSION")}: ${runtime.installedVersion}  ·  ${tr("UPDATE AVAILABLE")}: ${runtime.latestVersion}"
        runtime.installed && !runtime.installedVersion.isNullOrBlank() ->
            "${tr("VERSION")}: ${runtime.installedVersion}  ·  ${tr("UP TO DATE")}"
        runtime.installed -> tr("INSTALLED")
        else -> tr("Gen1Recomp isn't installed yet. Get the official release to run vanilla Gen 1-3 games with mods, or play in the emulator instead.")
    }

    Column(modifier.verticalScroll(rememberScrollState())) {
        OptionListWindow(m, Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                GroupTitleLine(tk("GEN 1-3 RECOMP"), m, first = true)
                OptionLine(
                    label = tk("STATUS"),
                    value = if (runtime.installed) tk("INSTALLED") else tk("NOT INSTALLED"),
                    selected = false,
                    m = m,
                    subtitle = statusSubtitle,
                    divider = true,
                ) {
                    actions.onRefresh()
                }
                OptionLine(
                    label = tk("GEN 1-3 ENGINE"),
                    value = state.engineMode.label,
                    selected = false,
                    m = m,
                    subtitle = tk("Use Gen1Recomp for vanilla Gen 1-3 games when installed"),
                    divider = runtime.modsPath != null || runtime.storagePath != null,
                ) {
                    onOpenEnginePicker()
                }
                val pathDisplay = runtime.modsPath ?: runtime.storagePath
                if (pathDisplay != null) {
                    OptionLine(
                        label = tk("MODS FOLDER"),
                        value = null,
                        selected = false,
                        m = small,
                        subtitle = pathDisplay,
                        enabled = false,
                    ) {}
                }
            }
        }

        if (runtime.installing || !runtime.installStatus.isNullOrBlank()) {
            Spacer(Modifier.height(m.u * 4))
            OptionListWindow(m, Modifier.fillMaxWidth()) {
                GbaText(
                    text = runtime.installStatus ?: tr("LOADING"),
                    color = OptionColors.value,
                    shadow = OptionColors.valueShadow,
                    m = small,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier.padding(horizontal = m.u * 6, vertical = m.u * 4),
                )
            }
        }

        Spacer(Modifier.height(m.u * 4))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.u * 4),
        ) {
            if (runtime.canInstallDirectly) {
                val installLabel = when {
                    runtime.installing -> tk("LOADING")
                    hasUpdate -> tk("UPDATE")
                    else -> tk("INSTALL RECOMP")
                }
                OptionButton(
                    label = installLabel,
                    m = m,
                    emphasis = !runtime.installed || hasUpdate,
                    enabled = !runtime.installing,
                    rainbow = false,
                    modifier = Modifier.weight(1f),
                    onClick = actions.onInstallRuntime,
                )
            }
            OptionButton(
                label = tk("OPEN RELEASES"),
                m = m,
                emphasis = !runtime.canInstallDirectly && !runtime.installed,
                rainbow = false,
                modifier = Modifier.weight(1f),
                onClick = actions.onOpenReleases,
            )
        }

        Spacer(Modifier.height(m.u * 6))
        OptionListWindow(m, Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                GroupTitleLine(tk("ABOUT GEN1RECOMP"), small, first = true)
                GbaText(
                    text = RecompCatalog.ATTRIBUTION,
                    color = OptionColors.muted,
                    shadow = OptionColors.mutedShadow,
                    m = small,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier.padding(horizontal = m.u * 8, vertical = m.u * 4),
                )
            }
        }
    }
}
