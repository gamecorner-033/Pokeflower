package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import com.pokedaisy.app.companion.DexNavStatus
import com.pokedaisy.app.companion.ItemUse
import com.pokedaisy.app.companion.OnlineDexNavBridge
import com.pokedaisy.app.companion.OnlineOverworldBridge
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.speciesName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class WorldSubTab(val label: String) {
    DEXNAV("DEXNAV"),
    CHARACTER("SPRITES"),
    MEGAS("MEGAS"),
    MULTIPLAYER("CO-OP MP"),
}

enum class SpriteCategory(val label: String) {
    ALL("ALL"),
    HEROES("HEROES"),
    LEGENDS("RIVALS"),
    JOHTO("JOHTO"),
    KANTO("KANTO"),
    ELITE4("ELITE 4"),
    ROCKET("ROCKET"),
    NPCS("NPCS"),
}

data class VerifiedSpritePreset(
    val label: String,
    val tag: Int,
    val category: SpriteCategory,
)

/**
 * Visually verified against HeartGold Reloaded's extracted overworld BTX sheets
 * (tags 0..386). Every tag and label has been confirmed 1:1 against the actual sprite.
 */
val VERIFIED_PLAYER_SPRITES: List<VerifiedSpritePreset> = listOf(
    // Heroes / Protagonists
    VerifiedSpritePreset("Default", 0, SpriteCategory.HEROES),
    VerifiedSpritePreset("Lyra", 97, SpriteCategory.HEROES),
    VerifiedSpritePreset("Rocket M*", 258, SpriteCategory.HEROES),
    VerifiedSpritePreset("Rocket F*", 259, SpriteCategory.HEROES),
    VerifiedSpritePreset("R-Cap M", 260, SpriteCategory.HEROES),
    VerifiedSpritePreset("R-Cap F", 261, SpriteCategory.HEROES),
    // Rivals, Champions & VIPs
    VerifiedSpritePreset("Red", 211, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Blue", 373, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Silver", 364, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Lance", 361, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Giovanni", 385, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Prof. Oak", 366, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Prof. Elm", 99, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Steven", 224, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Eusine", 233, SpriteCategory.LEGENDS),
    VerifiedSpritePreset("Mom", 235, SpriteCategory.LEGENDS),
    // Johto Gym Leaders
    VerifiedSpritePreset("Falkner", 352, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Bugsy", 353, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Whitney", 354, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Morty", 355, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Chuck", 356, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Jasmine", 357, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Pryce", 358, SpriteCategory.JOHTO),
    VerifiedSpritePreset("Clair", 359, SpriteCategory.JOHTO),
    // Kanto Gym Leaders
    VerifiedSpritePreset("Brock", 367, SpriteCategory.KANTO),
    VerifiedSpritePreset("Misty", 370, SpriteCategory.KANTO),
    VerifiedSpritePreset("Lt. Surge", 368, SpriteCategory.KANTO),
    VerifiedSpritePreset("Erika", 371, SpriteCategory.KANTO),
    VerifiedSpritePreset("Janine", 372, SpriteCategory.KANTO),
    VerifiedSpritePreset("Sabrina", 369, SpriteCategory.KANTO),
    VerifiedSpritePreset("Blaine", 236, SpriteCategory.KANTO),
    // Elite Four
    VerifiedSpritePreset("Will", 360, SpriteCategory.ELITE4),
    VerifiedSpritePreset("Bruno", 362, SpriteCategory.ELITE4),
    VerifiedSpritePreset("Karen", 363, SpriteCategory.ELITE4),
    // Team Rocket
    VerifiedSpritePreset("Grunt M", 221, SpriteCategory.ROCKET),
    VerifiedSpritePreset("Grunt F", 222, SpriteCategory.ROCKET),
    VerifiedSpritePreset("Archer", 223, SpriteCategory.ROCKET),
    VerifiedSpritePreset("Ariana", 129, SpriteCategory.ROCKET),
    VerifiedSpritePreset("Petrel", 130, SpriteCategory.ROCKET),
    // Classic Trainers & NPCs
    VerifiedSpritePreset("Youngster", 4, SpriteCategory.NPCS),
    VerifiedSpritePreset("Lass", 2, SpriteCategory.NPCS),
    VerifiedSpritePreset("Bug Catch", 5, SpriteCategory.NPCS),
    VerifiedSpritePreset("Hiker", 19, SpriteCategory.NPCS),
    VerifiedSpritePreset("Ace M", 23, SpriteCategory.NPCS),
    VerifiedSpritePreset("Ace F", 24, SpriteCategory.NPCS),
    VerifiedSpritePreset("Scientist", 29, SpriteCategory.NPCS),
    VerifiedSpritePreset("Officer", 34, SpriteCategory.NPCS),
    VerifiedSpritePreset("Sailor", 56, SpriteCategory.NPCS),
    VerifiedSpritePreset("Kimono", 232, SpriteCategory.NPCS),
    VerifiedSpritePreset("BlackBelt", 324, SpriteCategory.NPCS),
    VerifiedSpritePreset("Old Man", 330, SpriteCategory.NPCS),
    VerifiedSpritePreset("Nurse Joy", 331, SpriteCategory.NPCS),
    VerifiedSpritePreset("Dahlia", 280, SpriteCategory.NPCS),
    VerifiedSpritePreset("Palmer", 294, SpriteCategory.NPCS),
)

/**
 * Offline-first WORLD companion tab for HeartGold Reloaded Experimental:
 *  - DEXNAV: works 100% offline, reads live route/cave/water encounter pool & scan results
 *  - CHARACTER: works 100% offline, 54 visually verified HGSS overworld sprites with category filters
 *  - CO-OP MP: opt-in online Overworld Multiplayer (leaderboards stay on automatically)
 */
@Composable
fun WorldToolsScreen(
    snapshot: SnapshotView,
    itemUse: ItemUse?,
    owJoined: Boolean,
    owNearbyCount: Int,
    selectedSpriteTag: Int,
    onToggleJoin: () -> Unit,
    onSpriteSelected: (Int) -> Unit,
    onOpenGuide: (() -> Unit)? = null,
    globalOnlineCount: Int? = null,
    owLastNotice: String? = null,
    modifier: Modifier = Modifier,
) {
    val m = rememberGbaTextMetrics()
    val small = rememberGbaTextMetrics(1f)
    val scope = rememberCoroutineScope()
    val canBridge = itemUse?.canOnlineBattle() == true

    var subTab by remember { mutableStateOf(WorldSubTab.DEXNAV) }
    var spriteCategory by remember { mutableStateOf(SpriteCategory.ALL) }
    var dexNavStatus by remember { mutableStateOf<DexNavStatus?>(null) }
    var dexNavSpeciesId by remember { mutableIntStateOf(16) }
    var notice by remember { mutableStateOf<String?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var romUpdateDismissed by remember { mutableStateOf(false) }

    // Always poll PFD1 DexNav mailbox locally (works 100% OFFLINE — pure emulator RAM bridge!)
    LaunchedEffect(itemUse, canBridge) {
        val use = itemUse ?: return@LaunchedEffect
        if (!canBridge) return@LaunchedEffect
        OnlineDexNavBridge.ensureHeader(use)
        while (true) {
            val st = OnlineDexNavBridge.readStatus(use)
            if (st != null) {
                dexNavStatus = st
                // Auto-select first species on current map if current selection isn't in pool
                if (st.routeSpecies.isNotEmpty() && dexNavSpeciesId !in st.routeSpecies) {
                    dexNavSpeciesId = if (st.active && st.targetSpecies in st.routeSpecies) {
                        st.targetSpecies
                    } else {
                        st.routeSpecies.first()
                    }
                }
            }
            delay(800)
        }
    }

    // Controller X / Y or L2 / R2 cycles WORLD sub-tabs cleanly
    CompanionKeyHandler { key, repeat ->
        if (repeat) return@CompanionKeyHandler false
        when (key) {
            MenuKey.X, MenuKey.R2 -> {
                val tabs = WorldSubTab.entries
                subTab = tabs[(tabs.indexOf(subTab) + 1) % tabs.size]
                true
            }
            MenuKey.Y, MenuKey.L2 -> {
                val tabs = WorldSubTab.entries
                subTab = tabs[(tabs.indexOf(subTab) - 1 + tabs.size) % tabs.size]
                true
            }
            else -> false
        }
    }

    Column(modifier.fillMaxSize()) {
        val locName = snapshot.location.mapSecName.ifBlank { "WORLD TOOLS" }.uppercase()
        val romVer = dexNavStatus?.romVersion ?: -1
        val verTag = if (romVer >= OnlineDexNavBridge.LATEST_HGR_ROM_VERSION) {
            "HGR v${OnlineDexNavBridge.formatRomVersion(romVer)}"
        } else {
            locName.take(14)
        }
        OptionTitleWindow(
            title = "WORLD TOOLS",
            m = m,
            trailing = if (owJoined) "MP LIVE ($owNearbyCount)" else verTag,
        )
        if (!romUpdateDismissed && canBridge && dexNavStatus != null &&
            OnlineDexNavBridge.isRomUpdateRecommended(romVer)
        ) {
            Spacer(Modifier.height(m.u * 2))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(m.u * 2))
                    .background(OptionColors.rowSelected)
                    .padding(horizontal = m.u * 4, vertical = m.u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(
                    "ROM UPDATE RECOMMENDED: HeartGold Reloaded v${OnlineDexNavBridge.formatRomVersion(OnlineDexNavBridge.LATEST_HGR_ROM_VERSION)} is available (detected v${OnlineDexNavBridge.formatRomVersion(romVer)}).",
                    OptionColors.value,
                    OptionColors.valueShadow,
                    small,
                    Modifier.weight(1f),
                    maxLines = 2,
                )
                Spacer(Modifier.width(m.u * 3))
                OptionButton("OK", small, onClick = { romUpdateDismissed = true })
            }
        }
        Spacer(Modifier.height(m.u * 3))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.u * 2),
        ) {
            WorldSubTab.entries.forEach { tab ->
                OptionButton(
                    label = tab.label,
                    m = small,
                    emphasis = subTab == tab,
                    modifier = Modifier.weight(1f).focusStart(subTab == tab),
                    onClick = { subTab = tab },
                )
            }
            if (onOpenGuide != null) {
                OptionButton(
                    label = "GUIDE",
                    m = small,
                    emphasis = false,
                    onClick = onOpenGuide,
                )
            }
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

        when (subTab) {
            WorldSubTab.DEXNAV -> DexNavOfflinePane(
                canBridge = canBridge,
                dexNavStatus = dexNavStatus,
                dexNavSpeciesId = dexNavSpeciesId,
                scanning = scanning,
                onSelectSpecies = { dexNavSpeciesId = it.coerceIn(1, 1025) },
                onScanNow = {
                    val use = itemUse
                    if (use != null && !scanning) {
                        scope.launch {
                            scanning = true
                            val beforeSeq = dexNavStatus?.scanSeq ?: -1
                            val ok = OnlineDexNavBridge.startHuntAndScan(use, dexNavSpeciesId)
                            if (!ok) {
                                notice = "DexNav unavailable — launch HeartGold Reloaded Experimental."
                                scanning = false
                                return@launch
                            }
                            // Poll up to 1.5s for the ROM to complete the scan and publish scanResult
                            var latest = dexNavStatus
                            for (attempt in 0 until 10) {
                                delay(150)
                                val st = OnlineDexNavBridge.readStatus(use)
                                if (st != null) {
                                    latest = st
                                    dexNavStatus = st
                                    if (st.scanSeq != beforeSeq) break
                                }
                            }
                            val spLabel = speciesName(dexNavSpeciesId)
                            notice = when (latest?.scanResult) {
                                1 -> "DexNav spotted a wild $spLabel nearby!"
                                2 -> "No matching grass/cave/water tile nearby — step closer!"
                                3 -> "$spLabel isn't in this area's current encounter pool."
                                else -> "DexNav scanned for $spLabel."
                            }
                            scanning = false
                        }
                    }
                },
                onStopHunt = {
                    val use = itemUse
                    if (use != null) {
                        scope.launch {
                            OnlineDexNavBridge.stopHunt(use)
                            dexNavStatus = OnlineDexNavBridge.readStatus(use)
                            notice = "DexNav hunt stopped."
                        }
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            WorldSubTab.CHARACTER -> CharacterPickerOfflinePane(
                canBridge = canBridge,
                selectedSpriteTag = selectedSpriteTag,
                category = spriteCategory,
                onSelectCategory = { spriteCategory = it },
                onPickSprite = { preset ->
                    onSpriteSelected(preset.tag)
                    itemUse?.let { use ->
                        scope.launch {
                            val ok = OnlineOverworldBridge.applyLocalSprite(use, preset.tag)
                            notice = if (ok) {
                                "Character set to ${preset.label} (offline-ready; smooth running enabled)!"
                            } else {
                                "Launch HeartGold Reloaded Experimental to swap character sprites."
                            }
                        }
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            WorldSubTab.MEGAS -> MegaTrackerPane(
                tracker = snapshot.megaTracker,
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            WorldSubTab.MULTIPLAYER -> OverworldCoopPane(
                canBridge = canBridge,
                owJoined = owJoined,
                owNearbyCount = owNearbyCount,
                globalOnlineCount = globalOnlineCount,
                owLastNotice = owLastNotice,
                selectedSpriteLabel = VERIFIED_PLAYER_SPRITES.firstOrNull { it.tag == selectedSpriteTag }?.label ?: "Default",
                onToggleJoin = {
                    val joining = !owJoined
                    onToggleJoin()
                    notice = if (joining) {
                        "Joining Overworld Multiplayer — auto-saving in-game..."
                    } else {
                        "Left Overworld Multiplayer — auto-saving in-game..."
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
private fun DexNavOfflinePane(
    canBridge: Boolean,
    dexNavStatus: DexNavStatus?,
    dexNavSpeciesId: Int,
    scanning: Boolean,
    onSelectSpecies: (Int) -> Unit,
    onScanNow: () -> Unit,
    onStopHunt: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val dnReady = dexNavStatus?.hasDexNav == true
    val livePool = dexNavStatus?.routeSpecies.orEmpty()

    OptionListWindow(m, modifier) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(m.u * 4),
            verticalArrangement = Arrangement.spacedBy(m.u * 3),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(
                    if (dexNavStatus != null && livePool.isNotEmpty())
                        "DEXNAV · ${dexNavStatus.timeOfDayLabel} (OFFLINE OK)"
                    else "DEXNAV HUNTER (OFFLINE OK)",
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
                        dexNavStatus != null -> "${dexNavStatus.activeCount}/${dexNavStatus.routeMaxCap} · 1/${dexNavStatus.effectiveShinyOddsDenom}"
                        else -> if (canBridge) "READY" else "NO ROM"
                    },
                    if (dexNavStatus?.shinyOnMap == true) Color(0xFFFFD54F) else OptionColors.label,
                    OptionColors.labelShadow,
                    small,
                )
            }

            if (canBridge && !dnReady) {
                GbaText(
                    "Pick up the DexNav Poke Ball in your New Bark Town Bedroom (2F) next to the stairs.",
                    Color(0xFFFFD54F),
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 2,
                )
            }

            if (dexNavStatus != null && dexNavStatus.active) {
                val lvBonus = if (dexNavStatus.chainCount >= 20) 3 else if (dexNavStatus.chainCount >= 10) 2 else 1
                GbaText(
                    "Hunting: ${speciesName(dexNavStatus.targetSpecies)} · Chain ${dexNavStatus.chainCount} · Lv+$lvBonus · ${dexNavStatus.guaranteedIvs}×31 IV · HA ${dexNavStatus.haChancePct}%",
                    Color(0xFF7CFC00),
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 2,
                )
            }

            GbaText(
                "Native controls (zero savestate clash): L+R cycle & spawn · START+L re-scan · START+R stop.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(
                    "Target: ${speciesName(dexNavSpeciesId)} (#$dexNavSpeciesId)",
                    OptionColors.label,
                    OptionColors.labelShadow,
                    small,
                    Modifier.weight(1f),
                )
                OptionButton(
                    label = if (scanning) "SCANNING..." else "SCAN NOW",
                    m = small,
                    emphasis = canBridge && !scanning,
                    enabled = canBridge && !scanning,
                    modifier = Modifier.focusLanding("world-dexnav", take = true),
                    onClick = onScanNow,
                )
                OptionButton(
                    label = "STOP",
                    m = small,
                    emphasis = false,
                    enabled = canBridge && (dexNavStatus?.active == true),
                    onClick = onStopHunt,
                )
            }

            if (livePool.isEmpty()) {
                GbaText(
                    "Step onto any grass route, cave, or surfable water to load its live encounter pool.",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 2,
                )
            } else {
                GbaText("AREA ENCOUNTERS (${livePool.size} SPECIES)", OptionColors.muted, OptionColors.mutedShadow, small)
                livePool.chunked(3).forEach { rowIds ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(m.u * 2)) {
                        rowIds.forEach { spId ->
                            OptionButton(
                                label = speciesName(spId).take(10),
                                m = small,
                                emphasis = spId == dexNavSpeciesId,
                                onClick = { onSelectSpecies(spId) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowIds.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CharacterPickerOfflinePane(
    canBridge: Boolean,
    selectedSpriteTag: Int,
    category: SpriteCategory,
    onSelectCategory: (SpriteCategory) -> Unit,
    onPickSprite: (VerifiedSpritePreset) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(category) { scroll.scrollTo(0) }
    val filtered = remember(category) {
        if (category == SpriteCategory.ALL) VERIFIED_PLAYER_SPRITES
        else VERIFIED_PLAYER_SPRITES.filter { it.category == category }
    }
    val activeLabel = VERIFIED_PLAYER_SPRITES.firstOrNull { it.tag == selectedSpriteTag }?.label ?: "Default"

    OptionListWindow(m, modifier) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(m.u * 4),
            verticalArrangement = Arrangement.spacedBy(m.u * 3),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText("SPRITE PICKER (OFFLINE)", OptionColors.value, OptionColors.valueShadow, small)
                GbaText("ACTIVE: ${activeLabel.uppercase()}", Color(0xFF7CFC00), OptionColors.mutedShadow, small)
            }
            GbaText(
                "Persists across map loads with no Ethan/Lyra flash and smooth fast-walk running! Biking/surfing/fishing fall back safely.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )

            // Category filter pills (4 per row)
            SpriteCategory.entries.chunked(4).forEachIndexed { rowIdx, row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(m.u * 2)) {
                    row.forEachIndexed { colIdx, cat ->
                        OptionButton(
                            label = cat.label,
                            m = small,
                            emphasis = category == cat,
                            onClick = { onSelectCategory(cat) },
                            modifier = Modifier.weight(1f).then(
                                if (rowIdx == 0 && colIdx == 0) Modifier.focusLanding("world-sprites", take = true) else Modifier
                            ),
                        )
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            Spacer(Modifier.height(m.u))

            filtered.chunked(3).forEach { row ->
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

@Composable
private fun OverworldCoopPane(
    canBridge: Boolean,
    owJoined: Boolean,
    owNearbyCount: Int,
    globalOnlineCount: Int?,
    owLastNotice: String?,
    selectedSpriteLabel: String,
    onToggleJoin: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val globalLabel = globalOnlineCount?.let { "$it" } ?: "—"
    val scroll = rememberScrollState()
    OptionListWindow(m, modifier) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(m.u * 5),
            verticalArrangement = Arrangement.spacedBy(m.u * 4),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText("OVERWORLD CO-OP (ONLINE OPT-IN)", OptionColors.value, OptionColors.valueShadow, m)
                GbaText(
                    if (owJoined) "GLOBAL: $globalLabel · NEARBY: $owNearbyCount" else "GLOBAL: $globalLabel · NOT JOINED",
                    if (owJoined) Color(0xFF7CFC00) else OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
            }
            GbaText(
                "Stats and Leaderboards stay online automatically. Press JOIN below to see other online trainers exploring the same map with you.",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 3,
            )
            if (owJoined) {
                GbaText(
                    "Silent watchdog active — auto-saves on join, leave, or disconnect and resumes single player safely.",
                    Color(0xFF9DE8B0),
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 2,
                )
            } else if (!owLastNotice.isNullOrBlank()) {
                GbaText(
                    owLastNotice,
                    OptionColors.value,
                    OptionColors.valueShadow,
                    small,
                    maxLines = 2,
                )
            }
            GbaText(
                "Your Overworld Sprite: $selectedSpriteLabel (change anytime offline in the SPRITES tab).",
                OptionColors.label,
                OptionColors.labelShadow,
                small,
                maxLines = 2,
            )
            OptionButton(
                label = if (owJoined) "LEAVE OVERWORLD" else "JOIN OVERWORLD",
                m = m,
                emphasis = canBridge,
                enabled = canBridge,
                modifier = Modifier.focusLanding("world-coop", take = true),
                onClick = onToggleJoin,
            )
        }
    }
}
