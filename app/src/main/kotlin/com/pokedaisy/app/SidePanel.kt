package com.pokedaisy.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.viewinterop.AndroidView
import com.pokedaisy.app.companion.ui.CompanionBack
import com.pokedaisy.app.companion.ui.CompanionKeys
import com.pokedaisy.app.companion.ui.MenuKey
import com.pokedaisy.app.companion.ui.SidePanelHost
import com.pokedaisy.app.companion.ui.COMPACT_TEXT_INCHES

/** Android focus, storage and hardware-key adapter for the shared landscape companion. No native panel layout. */
class SidePanel(
    private val root: GameScreenView,
    private val prefs: Prefs,
    private val back: CompanionBack,
    private val keys: CompanionKeys,
    private val clickSound: () -> Unit,
    private val onWindow: (Boolean) -> Unit,
    companion: @Composable () -> Unit,
) {
    private val state get() = root.panels
    private var panelFocused by mutableStateOf(false)
    private val panel = CompanionColors.track(ComposeView(root.context)).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val side = state.side
            val dm = resources.displayMetrics
            val inches = minOf(root.width / dm.xdpi, root.height / dm.ydpi)
            androidx.compose.runtime.CompositionLocalProvider(
                com.pokedaisy.app.companion.ui.LocalClickSound provides clickSound,
                com.pokedaisy.app.companion.ui.LocalCompanionVisible provides side.shown,
            ) {
                SidePanelHost(side.isWindow, onClose = { clearFocus(); state.hide() }, keys = keys,
                    focusKeys = { key, repeat, start -> sendFocusKey(this, key, repeat, start) },
                    compactText = side.isWindow && inches >= COMPACT_TEXT_INCHES,
                    fullScreen = side.fullScreen, focused = side.isWindow || (side.shown && panelFocused),
                    content = companion)
            }
        }
    }
    init {
        root.onWindow = { on ->
            if (!on) {
                panelFocused = false
                panel.findFocus()?.clearFocus()
            } else {
                panel.requestFocusFromTouch()
            }
            onWindow(on)
        }
    }
    val enabled get() = state.side.enabled
    val closed = derivedStateOf { state.side.closed }
    val windowMode get() = state.side.isWindow
    val windowOpen get() = state.side.windowOpen
    val takesKeys get() = windowOpen || (state.side.shown && panelFocused)
    val overGame get() = state.side.overGame
    var book: IntRange?
        get() = state.side.book
        set(v) { state.setSide(state.side.withBook(v)) }
    var openTabShown: Boolean
        get() = state.openTabShown
        set(v) { state.openTabShown = v }
    var tabInHud: Boolean
        get() = state.tabInHud
        set(v) { state.tabInHud = v }
    var tabRaised: Boolean
        get() = state.tabRaised
        set(v) { state.tabRaised = v }
    fun setFullScreen(on: Boolean) = state.setSide(state.side.withFullScreen(on))
    fun setWindow(on: Boolean) = state.setSide(state.side.copy(window = on))
    fun setEnabled(on: Boolean) {
        if (enabled == on) return
        if (!on) panel.disposeComposition()
        state.setSide(state.side.withEnabled(on, prefs.companionWindow, prefs.sidePanelDocked))
        root.sideCompanion(if (on) ({ AndroidView(factory = { panel }, modifier = Modifier.fillMaxSize()) }) else null)
    }
    fun clearFocus() {
        if (!panelFocused) return
        panelFocused = false
        panel.findFocus()?.clearFocus()
        if (!windowOpen) onWindow(false)
    }
    fun onBack(): Boolean {
        if (!enabled) return false
        when {
            state.side.book != null -> back.back()
            !state.side.open -> state.show()
            back.back() -> Unit
            state.side.isWindow || !state.side.isDocked -> { clearFocus(); state.hide() }
            panelFocused -> clearFocus()
        }
        return true
    }
    fun menuKey(key: MenuKey, repeat: Boolean = false) {
        if (!takesKeys) return
        when (key) {
            MenuKey.B -> if (!repeat) onBack()
            MenuKey.START -> if (!repeat) {
                clearFocus()
                if (state.side.isWindow || !state.side.isDocked) state.hide()
            }
            else -> keys.key(key, repeat)
        }
    }
    fun menuStick(x: Float, y: Float) = takesKeys && keys.stick(x, y)
    fun closeWindow() { if (windowOpen) state.hide() }
    fun closePanel() { clearFocus(); if (state.side.open) state.hide() }
    fun openPanel() = state.show()
    /** The COMPANION hotkey: opens the panel or the window, and closes it again (a pad's way out of the side panel, whose
     * buttons stay the game's: a Galaxy S22 report, the hotkey opened it and nothing on the pad closed it). */
    fun togglePanel(focus: Boolean = false) {
        if (state.side.open) {
            if (focus && !windowOpen && !panelFocused) {
                panelFocused = true
                panel.requestFocusFromTouch()
                onWindow(true)
            } else {
                clearFocus()
                state.hide()
            }
        } else {
            state.show()
            if (focus && !windowOpen) {
                panelFocused = true
                panel.requestFocusFromTouch()
                onWindow(true)
            }
        }
    }
}
