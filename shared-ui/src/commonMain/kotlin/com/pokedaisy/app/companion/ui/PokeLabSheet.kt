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
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import com.pokedaisy.app.companion.data.BoundlessBlack2
import com.pokedaisy.app.companion.data.CrossGameMon
import com.pokedaisy.app.companion.data.Gen4PcSlot
import com.pokedaisy.app.companion.data.HgReloaded
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.data.POKELAB_BALLS
import com.pokedaisy.app.companion.data.POKELAB_NATURES
import com.pokedaisy.app.companion.data.PfLegalityEngine
import com.pokedaisy.app.companion.data.PokeGenEvPreset
import com.pokedaisy.app.companion.data.PokeGenResult
import com.pokedaisy.app.companion.data.PokeGenSpec
import com.pokedaisy.app.companion.data.PokeLabAction
import com.pokedaisy.app.companion.data.PokeLabEngine
import com.pokedaisy.app.companion.data.PokeLabStat
import com.pokedaisy.app.companion.data.speciesName

private val QUICK_NATURES = listOf(3, 13, 15, 10, 5, 8, 20, 23) // Adamant, Jolly, Modest, Timid, Bold, Impish, Calm, Careful

@Composable
internal fun PokeLabSheet(
    slot: Gen4PcSlot,
    myGameId: String,
    money: Long,
    badges: Int,
    busy: Boolean,
    notice: String?,
    onApply: (PokeLabAction) -> Unit,
    onPickAnother: () -> Unit,
    onClose: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
) {
    val isGen5 = HubGameId.isGen5(myGameId)
    val decoded = remember(slot.pk4, myGameId) {
        if (isGen5) CrossGameMon.decodePk5(slot.pk4, myGameId)
        else CrossGameMon.decodePk4(slot.pk4, myGameId)
    }
    var selectedNature by remember(slot.personality) {
        mutableIntStateOf(decoded?.nature?.coerceIn(0, 24) ?: 0)
    }
    var selectedBallIdx by remember(slot.personality) {
        val curBall = decoded?.pokeball ?: 4
        val idx = POKELAB_BALLS.indexOfFirst { it.first == curBall }.coerceAtLeast(0)
        mutableIntStateOf(idx)
    }

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pagePx = with(LocalDensity.current) { (m.u * 48).toPx() }
    CompanionKeyHandler { key, _ ->
        when (key) {
            MenuKey.L2 -> { scope.launch { scroll.animateScrollBy(-pagePx) }; true }
            MenuKey.R2 -> { scope.launch { scroll.animateScrollBy(pagePx) }; true }
            MenuKey.X -> { onPickAnother(); true }
            else -> false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(m.u * 4),
        verticalArrangement = Arrangement.spacedBy(m.u * 4),
    ) {
        // Header bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                GbaText("POKELAB STUDIO", OptionColors.value, OptionColors.valueShadow, m)
                GbaText(
                    "₽$money  ·  $badges BADGES  ·  Box ${slot.box + 1}",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(m.u * 3)) {
                OptionButton("SWAP MON", small, padKey = "X", onClick = onPickAnother)
                OptionButton("BACK", small, onClick = onClose)
            }
        }

        if (!notice.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(OptionColors.rowSelected)
                    .padding(horizontal = m.u * 4, vertical = m.u * 2),
            ) {
                GbaText(notice, OptionColors.value, OptionColors.valueShadow, small, maxLines = 2)
            }
        }

        if (decoded == null) {
            GbaText("Could not decode Pokémon data.", OptionColors.muted, OptionColors.mutedShadow, small)
            return@Column
        }

        val name = decoded.nickname.ifBlank { speciesName(decoded.nationalSpecies) }
        val shinyTag = if (decoded.shiny) " ★" else ""
        val natName = POKELAB_NATURES.getOrElse(decoded.nature) { "?" }
        val totalEvs = PokeLabEngine.totalEvs(decoded)
        val legality = remember(decoded, myGameId) { PfLegalityEngine.validate(decoded, myGameId) }
        val legalBadge = if (legality.legal) "LEGAL" else "FLAGGED"

        // Summary card
        Column(
            modifier = Modifier.fillMaxWidth()
                .background(OptionColors.rowSelected.copy(alpha = 0.5f))
                .border(m.u, OptionColors.muted.copy(alpha = 0.4f))
                .padding(m.u * 4),
            verticalArrangement = Arrangement.spacedBy(m.u * 2),
        ) {
            GbaText(
                "$name$shinyTag  ·  $natName  ·  Frd ${decoded.friendship}  ·  [$legalBadge]",
                OptionColors.value,
                OptionColors.valueShadow,
                small,
            )
            if (!legality.legal && legality.issues.isNotEmpty()) {
                GbaText(
                    "Issues: ${legality.issues.joinToString("; ")}",
                    OptionColors.label,
                    OptionColors.labelShadow,
                    small,
                    maxLines = 2,
                )
            }
            GbaText(
                "IVs: HP ${PokeLabEngine.ivOf(decoded, PokeLabStat.HP)} / Atk ${PokeLabEngine.ivOf(decoded, PokeLabStat.ATK)} / Def ${PokeLabEngine.ivOf(decoded, PokeLabStat.DEF)} / SpA ${PokeLabEngine.ivOf(decoded, PokeLabStat.SPA)} / SpD ${PokeLabEngine.ivOf(decoded, PokeLabStat.SPDEF)} / Spd ${PokeLabEngine.ivOf(decoded, PokeLabStat.SPD)}",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )
            GbaText(
                "EVs ($totalEvs/510): HP ${decoded.evHp} / Atk ${decoded.evAtk} / Def ${decoded.evDef} / SpA ${decoded.evSpAtk} / SpD ${decoded.evSpDef} / Spd ${decoded.evSpd}",
                OptionColors.muted,
                OptionColors.mutedShadow,
                small,
                maxLines = 2,
            )
        }

        // Scrollable services (Column + verticalScroll so touch AND D-pad smoothly reach the bottom)
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(m.u * 5),
        ) {
            // 1. Nature Mint
            run {
                val action = PokeLabAction.SetNature(selectedNature)
                val unlocked = badges >= action.minBadges
                val canAfford = money >= action.costMoney
                LabSection("NATURE MINT  (₽15,000 · 3+ Badges)", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OptionButton(
                            "<",
                            small,
                            modifier = Modifier.focusLanding(slot.personality, take = true),
                            onClick = { selectedNature = (selectedNature + 24) % 25 },
                        )
                        GbaText(
                            POKELAB_NATURES[selectedNature],
                            OptionColors.value,
                            OptionColors.valueShadow,
                            small,
                            Modifier.weight(1f),
                        )
                        OptionButton(">", small, onClick = { selectedNature = (selectedNature + 1) % 25 })
                        OptionButton(
                            label = if (!unlocked) "LOCKED" else "BUY ₽15K",
                            m = small,
                            emphasis = unlocked && canAfford && !busy,
                            enabled = unlocked && canAfford && !busy,
                            onClick = { onApply(action) },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        for (nIdx in QUICK_NATURES.take(4)) {
                            OptionButton(
                                label = POKELAB_NATURES[nIdx].take(4).uppercase(),
                                m = small,
                                emphasis = selectedNature == nIdx,
                                onClick = { selectedNature = nIdx },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. Hyper Training (IV -> 31)
            run {
                val unlocked = badges >= 8
                val canAfford = money >= 25_000L
                LabSection("HYPER TRAINING → 31 IV  (₽25,000 · 8+ Badges)", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        for (st in listOf(PokeLabStat.HP, PokeLabStat.ATK, PokeLabStat.DEF)) {
                            val cur = PokeLabEngine.ivOf(decoded, st)
                            OptionButton(
                                label = "${st.label} $cur",
                                m = small,
                                emphasis = unlocked && canAfford && cur < 31 && !busy,
                                enabled = unlocked && canAfford && cur < 31 && !busy,
                                onClick = { onApply(PokeLabAction.HyperTrainIv(st)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        for (st in listOf(PokeLabStat.SPA, PokeLabStat.SPDEF, PokeLabStat.SPD)) {
                            val cur = PokeLabEngine.ivOf(decoded, st)
                            OptionButton(
                                label = "${st.label} $cur",
                                m = small,
                                emphasis = unlocked && canAfford && cur < 31 && !busy,
                                enabled = unlocked && canAfford && cur < 31 && !busy,
                                onClick = { onApply(PokeLabAction.HyperTrainIv(st)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 3. EV Training & Reset
            run {
                val canAfford = money >= 5_000L
                LabSection("EV TRAINING +100 / RESET  (₽5,000 · Anytime)", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        for (st in listOf(PokeLabStat.HP, PokeLabStat.ATK, PokeLabStat.DEF)) {
                            val cur = PokeLabEngine.evOf(decoded, st)
                            val canAdd = canAfford && cur < 252 && totalEvs < 510 && !busy
                            OptionButton(
                                label = "+${st.label}",
                                m = small,
                                emphasis = canAdd,
                                enabled = canAdd,
                                onClick = { onApply(PokeLabAction.BoostEv(st, 100)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        for (st in listOf(PokeLabStat.SPA, PokeLabStat.SPDEF, PokeLabStat.SPD)) {
                            val cur = PokeLabEngine.evOf(decoded, st)
                            val canAdd = canAfford && cur < 252 && totalEvs < 510 && !busy
                            OptionButton(
                                label = "+${st.label}",
                                m = small,
                                emphasis = canAdd,
                                enabled = canAdd,
                                onClick = { onApply(PokeLabAction.BoostEv(st, 100)) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    OptionButton(
                        label = "RESET ALL EVs (₽5,000)",
                        m = small,
                        emphasis = canAfford && totalEvs > 0 && !busy,
                        enabled = canAfford && totalEvs > 0 && !busy,
                        onClick = { onApply(PokeLabAction.ResetEvs) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 4. Poké Ball Swap
            run {
                val (ballId, ballName) = POKELAB_BALLS[selectedBallIdx]
                val canAfford = money >= 2_000L
                LabSection("POKÉ BALL SWAP  (₽2,000 · Anytime)", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OptionButton("<", small, onClick = { selectedBallIdx = (selectedBallIdx + POKELAB_BALLS.size - 1) % POKELAB_BALLS.size })
                        GbaText(ballName, OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f))
                        OptionButton(">", small, onClick = { selectedBallIdx = (selectedBallIdx + 1) % POKELAB_BALLS.size })
                        OptionButton(
                            label = "BUY ₽2K",
                            m = small,
                            emphasis = canAfford && decoded.pokeball != ballId && !busy,
                            enabled = canAfford && decoded.pokeball != ballId && !busy,
                            onClick = { onApply(PokeLabAction.SetPokeBall(ballId, ballName)) },
                        )
                    }
                }
            }

            // 5. Max Friendship & Shiny Polish
            run {
                val canFriend = money >= 5_000L && decoded.friendship < 255 && !busy
                val canShiny = badges >= 8 && money >= 100_000L && !decoded.shiny && !busy
                LabSection("SPECIAL POLISH", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 3),
                    ) {
                        OptionButton(
                            label = "MAX FRD (₽5K)",
                            m = small,
                            emphasis = canFriend,
                            enabled = canFriend,
                            onClick = { onApply(PokeLabAction.MaxFriendship) },
                            modifier = Modifier.weight(1f),
                        )
                        OptionButton(
                            label = if (badges < 8) "SHINY (8 BDG)" else if (decoded.shiny) "ALREADY ★" else "SHINY ★ (₽100K)",
                            m = small,
                            emphasis = canShiny,
                            enabled = canShiny,
                            onClick = { onApply(PokeLabAction.ShinyPolish) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(m.u * 8))
        }
    }
}

@Composable
private fun LabSection(
    title: String,
    small: GbaTextMetrics,
    m: GbaTextMetrics,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(OptionColors.rowSelected.copy(alpha = 0.25f))
            .border(m.u, OptionColors.muted.copy(alpha = 0.3f))
            .padding(m.u * 3),
        verticalArrangement = Arrangement.spacedBy(m.u * 2),
    ) {
        GbaText(title, OptionColors.label, OptionColors.labelShadow, small)
        content()
    }
}

private val QUICK_SPECIES = listOf(
    25 to "Pikachu",
    6 to "Charizard",
    133 to "Eevee",
    149 to "Dragonite",
    150 to "Mewtwo",
    151 to "Mew",
    248 to "Tyranitar",
    384 to "Rayquaza",
    445 to "Garchomp",
    448 to "Lucario",
    658 to "Greninja",
    887 to "Dragapult",
)

private val QUICK_LEVELS = listOf(5, 25, 50, 75, 100)

@Composable
internal fun PokeGeneratorSheet(
    myGameId: String,
    trainerName: String,
    money: Long,
    canSpendMoney: Boolean,
    canPcPlace: Boolean,
    busy: Boolean,
    notice: String?,
    speciesNameLookup: (Int) -> String,
    onGenerateToPc: (PokeGenResult, Long) -> Unit,
    onGenerateToBank: (PokeGenResult, Long) -> Unit,
    onClose: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
) {
    var speciesId by remember { mutableIntStateOf(151) }
    var level by remember { mutableIntStateOf(50) }
    var nature by remember { mutableIntStateOf(3) } // Adamant
    var shiny by remember { mutableStateOf(false) }
    var perfectIvs by remember { mutableStateOf(true) }
    var hiddenAbility by remember { mutableStateOf(false) }
    var evPresetIdx by remember { mutableIntStateOf(0) }
    var ballIdx by remember { mutableIntStateOf(0) }
    var seedCounter by remember { mutableIntStateOf(1) }

    val evPreset = PokeGenEvPreset.entries[evPresetIdx % PokeGenEvPreset.entries.size]
    val ballPair = POKELAB_BALLS[ballIdx % POKELAB_BALLS.size]
    val previewSpec = remember(speciesId, level, nature, shiny, perfectIvs, hiddenAbility, evPresetIdx, ballIdx, trainerName, seedCounter) {
        val iv = if (perfectIvs) 31 else 15
        PokeGenSpec(
            nationalSpecies = speciesId,
            level = level,
            nature = nature,
            shiny = shiny,
            ivHp = iv,
            ivAtk = iv,
            ivDef = iv,
            ivSpd = iv,
            ivSpAtk = iv,
            ivSpDef = iv,
            evHp = evPreset.hp,
            evAtk = evPreset.atk,
            evDef = evPreset.def,
            evSpd = evPreset.spd,
            evSpAtk = evPreset.spa,
            evSpDef = evPreset.spdef,
            pokeball = ballPair.first,
            otName = trainerName.ifBlank { "PokeFlower" },
            hiddenAbility = hiddenAbility,
            seed = 0x5046_4745L + seedCounter * 0x10203L,
        )
    }
    val previewResult = remember(previewSpec, myGameId) {
        PokeLabEngine.generateMon(previewSpec, myGameId)
    }
    val genCost = remember(previewSpec) { PokeLabEngine.calculateGenerateCost(previewSpec) }
    val costBreakdown = remember(previewSpec) { PokeLabEngine.generateCostBreakdown(previewSpec) }
    val canAfford = canSpendMoney && money >= genCost
    val gameSpeciesId = remember(speciesId, myGameId) {
        val mapped = if (HubGameId.isGen5(myGameId)) {
            BoundlessBlack2.speciesOf(speciesId)
        } else {
            HgReloaded.speciesOf(speciesId)
        }
        if (mapped > 0) mapped else speciesId
    }
    val spLabel = speciesNameLookup(gameSpeciesId).ifBlank { speciesName(gameSpeciesId) }
    val natLabel = POKELAB_NATURES.getOrElse(nature) { "Hardy" }
    val legalLabel = if (previewResult.legality.legal) "LEGAL" else "FLAGGED"

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pagePx = with(LocalDensity.current) { (m.u * 48).toPx() }
    val pcBtnFocus = remember { FocusRequester() }
    val storeBtnFocus = remember { FocusRequester() }
    val pcReady = canPcPlace && canAfford && !busy && previewResult.legality.legal
    val storeReady = canAfford && !busy && previewResult.legality.legal
    CompanionKeyHandler { key, _ ->
        when (key) {
            MenuKey.L2 -> { scope.launch { scroll.animateScrollBy(-pagePx) }; true }
            MenuKey.R2 -> { scope.launch { scroll.animateScrollBy(pagePx) }; true }
            MenuKey.START -> {
                if (pcReady) runCatching { pcBtnFocus.requestFocus() }
                else if (storeReady) runCatching { storeBtnFocus.requestFocus() }
                else scope.launch { scroll.animateScrollTo(scroll.maxValue) }
                true
            }
            else -> false
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(m.u * 4),
        verticalArrangement = Arrangement.spacedBy(m.u * 3),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                GbaText("POKESTORE GENERATOR", OptionColors.value, OptionColors.valueShadow, m)
                GbaText(
                    "${HubGameId.label(myGameId)}  ·  #${speciesId.toString().padStart(4, '0')} $spLabel  ·  [$legalLabel]",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
            }
            OptionButton("BACK", small, onClick = onClose)
        }

        if (!notice.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(OptionColors.rowSelected)
                    .padding(horizontal = m.u * 4, vertical = m.u * 2),
            ) {
                GbaText(notice, OptionColors.value, OptionColors.valueShadow, small, maxLines = 2)
            }
        }

        // Scrollable customization options (verticalScroll so touch AND D-pad scroll smoothly to the bottom)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(m.u * 3),
        ) {
            LabSection("SPECIES (#$speciesId $spLabel)", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        OptionButton("-100", small, onClick = { speciesId = (speciesId - 100).coerceIn(1, 1025) }, modifier = Modifier.weight(1f).focusLanding("pokegen", take = true))
                        OptionButton("-10", small, onClick = { speciesId = (speciesId - 10).coerceIn(1, 1025) }, modifier = Modifier.weight(1f))
                        OptionButton("-1", small, onClick = { speciesId = (speciesId - 1).coerceIn(1, 1025) }, modifier = Modifier.weight(1f))
                        OptionButton("+1", small, onClick = { speciesId = (speciesId + 1).coerceIn(1, 1025) }, modifier = Modifier.weight(1f))
                        OptionButton("+10", small, onClick = { speciesId = (speciesId + 10).coerceIn(1, 1025) }, modifier = Modifier.weight(1f))
                        OptionButton("+100", small, onClick = { speciesId = (speciesId + 100).coerceIn(1, 1025) }, modifier = Modifier.weight(1f))
                    }
                    QUICK_SPECIES.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                        ) {
                            row.forEach { (id, lbl) ->
                                OptionButton(
                                    label = lbl.uppercase(),
                                    m = small,
                                    emphasis = speciesId == id,
                                    onClick = { speciesId = id },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                    }
                }
            }

            LabSection("LEVEL ($level) & SHINY / IVS", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        QUICK_LEVELS.forEach { lv ->
                            OptionButton(
                                label = "LV$lv",
                                m = small,
                                emphasis = level == lv,
                                onClick = { level = lv },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        OptionButton(
                            label = if (shiny) "SHINY ★ ON" else "SHINY OFF",
                            m = small,
                            emphasis = shiny,
                            onClick = { shiny = !shiny },
                            modifier = Modifier.weight(1f),
                        )
                        OptionButton(
                            label = if (perfectIvs) "6×31 IVS" else "15 IVS",
                            m = small,
                            emphasis = perfectIvs,
                            onClick = { perfectIvs = !perfectIvs },
                            modifier = Modifier.weight(1f),
                        )
                        OptionButton(
                            label = if (hiddenAbility) "HA ON" else "STD ABIL",
                            m = small,
                            emphasis = hiddenAbility,
                            onClick = { hiddenAbility = !hiddenAbility },
                            modifier = Modifier.weight(1f),
                        )
                    }
            }

            LabSection("NATURE ($natLabel)", small, m) {
                    QUICK_NATURES.chunked(4).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                        ) {
                            row.forEach { nIdx ->
                                OptionButton(
                                    label = POKELAB_NATURES[nIdx].uppercase(),
                                    m = small,
                                    emphasis = nature == nIdx,
                                    onClick = { nature = nIdx },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
            }

            LabSection("EV SPREAD (${evPreset.label}) & BALL (${ballPair.second})", small, m) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(m.u * 2),
                    ) {
                        OptionButton(
                            label = "EV: ${evPreset.label}",
                            m = small,
                            emphasis = evPresetIdx > 0,
                            onClick = { evPresetIdx = (evPresetIdx + 1) % PokeGenEvPreset.entries.size },
                            modifier = Modifier.weight(1f),
                        )
                        OptionButton(
                            label = ballPair.second.uppercase(),
                            m = small,
                            onClick = { ballIdx = (ballIdx + 1) % POKELAB_BALLS.size },
                            modifier = Modifier.weight(1f),
                        )
                    }
            }
            // Cost breakdown & legality details live inside the scroll area (focusable row so D-pad can always scroll to inspect them)
            LabSection("COST BREAKDOWN (₽$genCost)", small, m) {
                Column(Modifier.fillMaxWidth().focusRow().padding(m.u)) {
                    GbaText(
                        costBreakdown,
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = 3,
                    )
                    if (!previewResult.legality.legal) {
                        Spacer(Modifier.height(m.u))
                        GbaText(
                            previewResult.legality.issues.joinToString(" · "),
                            OptionColors.value,
                            OptionColors.mutedShadow,
                            small,
                            maxLines = 3,
                        )
                    }
                }
            }
            Spacer(Modifier.height(m.u * 4))
        }

        // Compact sticky bottom checkout bar: leaves maximum room for the scrollable options above while keeping
        // live balance, cost, and both Generate buttons immediately reachable by touch or controller (START jumps here).
        Column(
            modifier = Modifier.fillMaxWidth()
                .background(OptionColors.rowSelected.copy(alpha = 0.45f))
                .border(m.u, OptionColors.muted.copy(alpha = 0.4f))
                .padding(horizontal = m.u * 3, vertical = m.u * 2),
            verticalArrangement = Arrangement.spacedBy(m.u * 2),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(
                    "YOU HAVE: ₽$money",
                    if (canAfford) OptionColors.value else OptionColors.muted,
                    OptionColors.valueShadow,
                    small,
                )
                GbaText(
                    if (canAfford) "COST: ₽$genCost" else "NEED ₽${genCost - money} MORE",
                    if (canAfford) OptionColors.value else OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(m.u * 3),
            ) {
                OptionButton(
                    label = when {
                        !canPcPlace -> "PC UNAVAIL"
                        !canAfford -> "NEED ₽$genCost"
                        else -> "TO PC (₽$genCost)"
                    },
                    m = small,
                    emphasis = pcReady,
                    enabled = pcReady,
                    onClick = {
                        seedCounter++
                        onGenerateToPc(
                            PokeLabEngine.generateMon(previewSpec.copy(seed = 0x5046_4745L + seedCounter * 0x10203L), myGameId),
                            genCost,
                        )
                    },
                    modifier = Modifier.weight(1f).focusRequester(pcBtnFocus),
                )
                OptionButton(
                    label = if (!canAfford) "NEED ₽$genCost" else "TO STORE (₽$genCost)",
                    m = small,
                    emphasis = storeReady,
                    enabled = storeReady,
                    onClick = {
                        seedCounter++
                        onGenerateToBank(
                            PokeLabEngine.generateMon(previewSpec.copy(seed = 0x5046_4745L + seedCounter * 0x10203L), myGameId),
                            genCost,
                        )
                    },
                    modifier = Modifier.weight(1f).focusRequester(storeBtnFocus),
                )
            }
        }
    }
}
