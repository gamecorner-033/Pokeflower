package com.pokedaisy.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import com.pokedaisy.app.companion.data.Gen13Engine
import com.pokedaisy.app.companion.data.RecompCatalog
import com.pokedaisy.app.companion.data.RecompGame
import com.pokedaisy.app.companion.data.RecompModIndexEntry
import com.pokedaisy.app.companion.data.RecompModManifest
import com.pokedaisy.app.companion.data.RecompModState
import com.pokedaisy.app.companion.i18n.L10n
import com.pokedaisy.app.companion.i18n.tr
import com.pokedaisy.app.companion.ui.BackgroundTasksOver
import com.pokedaisy.app.companion.ui.CompactTextOnSmallWindows
import com.pokedaisy.app.companion.ui.CompanionBack
import com.pokedaisy.app.companion.ui.FocusStarts
import com.pokedaisy.app.companion.ui.LocalCompanionBack
import com.pokedaisy.app.companion.ui.LocalFocusStarts
import com.pokedaisy.app.companion.ui.LocalOverlayStack
import com.pokedaisy.app.companion.ui.OptionColors
import com.pokedaisy.app.companion.ui.OverlayStack
import com.pokedaisy.app.companion.ui.RecompModsActions
import com.pokedaisy.app.companion.ui.RecompModsScreen
import com.pokedaisy.app.companion.ui.RecompModsUiState
import com.pokedaisy.app.companion.ui.RecompRuntimeStatus
import com.pokedaisy.app.companion.ui.SnowOver
import com.pokedaisy.app.companion.ui.rememberGbaTextMetrics
import com.pokedaisy.app.companion.ui.theme.AppTheme
import java.util.concurrent.Executors

/**
 * Gen 1–3 Gen1Recomp Mod Manager & Runtime Status screen: hosts [RecompModsScreen] with full
 * D-pad / analog stick / B-button navigation, local `.zip` mod import, official mod-index
 * browsing & installation, lossless `options.lua` persistence, and official Gen1Recomp APK setup.
 */
class RecompModsActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pokedaisy-recomp-mods").apply { isDaemon = true }
    }
    private val networkWorker = Executors.newCachedThreadPool { r ->
        Thread(r, "pokedaisy-recomp-net").apply { isDaemon = true }
    }

    private val overlays = OverlayStack()
    private val companionBack = CompanionBack()
    private val starts = FocusStarts()
    private var composeHasFocus = false
    private var backTaken = false
    private val menuStick by lazy { MenuStickNavigator(::dispatchKeyEvent) }

    @Volatile
    private var latestApkUrl: String? = null

    private var uiState by mutableStateOf(RecompModsUiState())

    private val pickModZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importPickedZip)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        L10n.apply(prefs.appLanguage, null)

        val initialGame = RecompCatalog.byId(intent?.getStringExtra(EXTRA_GAME))
        val initialTab = intent?.getIntExtra(EXTRA_TAB, TAB_INSTALLED)?.coerceIn(TAB_INSTALLED, TAB_RUNTIME) ?: TAB_INSTALLED
        uiState = RecompModsUiState(
            selectedGame = initialGame,
            engineMode = prefs.gen13Engine,
            initialTab = initialTab,
        )

        val actions = RecompModsActions(
            onBack = ::finish,
            onSelectGame = { game -> uiState = uiState.copy(selectedGame = game) },
            onToggleMod = ::toggleMod,
            onMoveMod = ::moveMod,
            onToggleCompatOverride = ::toggleCompatOverride,
            onToggleSafeMode = ::toggleSafeMode,
            onImportZip = {
                pickModZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
            },
            onDeleteMod = ::deleteMod,
            onRefreshIndex = ::refreshModIndex,
            onInstallIndexMod = ::installIndexMod,
            onSetEngineMode = ::setEngineMode,
            onInstallRuntime = ::installRuntime,
            onOpenReleases = ::openReleases,
            onRefresh = { refreshLocal(checkRelease = true) },
        )

        edgeToEdge()
        setContent {
            AppTheme {
                EdgePage(inside = true) {
                    SnowOver {
                        CompactTextOnSmallWindows {
                            BackgroundTasksOver {
                                CompositionLocalProvider(
                                    LocalCompanionBack provides companionBack,
                                    LocalOverlayStack provides overlays,
                                    LocalFocusStarts provides starts,
                                ) {
                                    val m = rememberGbaTextMetrics()
                                    val small = rememberGbaTextMetrics(textScale = 1f)
                                    Box(Modifier.fillMaxSize().onFocusChanged { composeHasFocus = it.hasFocus }) {
                                        RecompModsScreen(
                                            state = uiState,
                                            actions = actions,
                                            m = m,
                                            small = small,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        refreshLocal(checkRelease = true)
    }

    override fun onResume() {
        super.onResume()
        OptionColors.inGame = false
        RecompRuntime.resumePendingInstall(this)
        refreshLocal(checkRelease = false)
    }

    override fun onPause() {
        super.onPause()
        menuStick.stop()
    }

    override fun onDestroy() {
        worker.shutdown()
        networkWorker.shutdown()
        super.onDestroy()
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (menuStick.onMotion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) {
                    backTaken = overlays.dismissTop() || companionBack.back()
                }
                if (backTaken) return true
            } else if (event.action == KeyEvent.ACTION_UP && backTaken) {
                backTaken = false
                return true
            }
        }
        return saveEditorKey(
            this, event, overlays, starts, composeHasFocus,
            backTaken = { backTaken },
            setBackTaken = { backTaken = it },
        ) ?: super.dispatchKeyEvent(event)
    }

    // ---- Local state & mod actions ------------------------------------------

    private fun refreshLocal(checkRelease: Boolean) {
        worker.execute {
            val installed = RecompRuntime.isInstalled(this)
            val version = RecompRuntime.installedVersion(this)
            val root = RecompRuntime.storageRoot(this)
            val modsPath = RecompRuntime.modsDir(this).absolutePath
            val manifests = RecompRuntime.scanMods(this)
            val modState = RecompRuntime.loadModState(this)
            runOnUiThread {
                uiState = uiState.copy(
                    manifests = manifests,
                    modState = modState,
                    engineMode = prefs.gen13Engine,
                    runtime = uiState.runtime.copy(
                        installed = installed,
                        installedVersion = version,
                        storagePath = root.absolutePath,
                        modsPath = modsPath,
                        canInstallDirectly = true,
                        canManageFiles = true,
                    ),
                )
            }
        }
        if (checkRelease) {
            networkWorker.execute {
                val rel = RecompRuntime.fetchLatestRelease() ?: return@execute
                latestApkUrl = rel.second
                runOnUiThread {
                    uiState = uiState.copy(
                        runtime = uiState.runtime.copy(latestVersion = rel.first),
                    )
                }
            }
        }
    }

    private fun persistModState(next: RecompModState) {
        uiState = uiState.copy(modState = next)
        worker.execute {
            runCatching { RecompRuntime.saveModState(this, next) }
        }
    }

    private fun toggleMod(manifest: RecompModManifest, enabled: Boolean) {
        val next = uiState.modState.setEnabled(manifest.id, uiState.selectedGame, enabled)
        persistModState(next)
    }

    private fun moveMod(modId: String, delta: Int) {
        val allIds = uiState.modState.effectiveOrder(uiState.manifests).map { it.id }
        val next = uiState.modState.moveOrder(modId, delta, allIds)
        persistModState(next)
    }

    private fun toggleCompatOverride(modId: String, game: RecompGame, allow: Boolean) {
        val next = uiState.modState.setCompatOverride(modId, game, allow)
        persistModState(next)
    }

    private fun toggleSafeMode(safe: Boolean) {
        val next = uiState.modState.copy(safeMode = safe)
        persistModState(next)
    }

    private fun setEngineMode(mode: Gen13Engine) {
        prefs.gen13Engine = mode
        uiState = uiState.copy(engineMode = mode)
    }

    private fun importPickedZip(uri: Uri) {
        AppToast.show(this, tr("INSTALLING MOD…"))
        worker.execute {
            val result = runCatching {
                val stream = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Unable to open selected file")
                stream.use { RecompRuntime.importModZip(this, it).getOrThrow() }
            }
            val manifests = RecompRuntime.scanMods(this)
            val modState = RecompRuntime.loadModState(this)
            runOnUiThread {
                uiState = uiState.copy(manifests = manifests, modState = modState)
                result.onSuccess { manifest ->
                    AppToast.show(this, tr("Mod installed: {0}", manifest.name))
                }.onFailure { err ->
                    val msg = if (err is RecompRuntime.InvalidModException) {
                        tr("That file isn't a valid Gen1Recomp mod (no manifest.json)")
                    } else {
                        tr("Couldn't install mod")
                    }
                    AppToast.show(this, msg, long = true)
                }
            }
        }
    }

    private fun deleteMod(manifest: RecompModManifest) {
        worker.execute {
            val deleted = RecompRuntime.deleteMod(this, manifest)
            val manifests = RecompRuntime.scanMods(this)
            val modState = RecompRuntime.loadModState(this)
            runOnUiThread {
                uiState = uiState.copy(manifests = manifests, modState = modState)
                if (deleted) {
                    AppToast.show(this, tr("Mod removed: {0}", manifest.name))
                }
            }
        }
    }

    // ---- Official mod index -------------------------------------------------

    private fun refreshModIndex() {
        if (uiState.indexLoading) return
        uiState = uiState.copy(indexLoading = true, indexError = null)
        networkWorker.execute {
            val result = RecompRuntime.fetchModIndex()
            runOnUiThread {
                result.onSuccess { entries ->
                    uiState = uiState.copy(
                        indexEntries = entries,
                        indexLoading = false,
                        indexError = null,
                    )
                }.onFailure {
                    uiState = uiState.copy(
                        indexLoading = false,
                        indexError = tr("Couldn't load the mod index"),
                    )
                }
            }
        }
    }

    private fun installIndexMod(entry: RecompModIndexEntry) {
        if (uiState.installingModId != null) return
        uiState = uiState.copy(installingModId = entry.id)
        networkWorker.execute {
            val result = RecompRuntime.installIndexMod(this, entry)
            val manifests = RecompRuntime.scanMods(this)
            val modState = RecompRuntime.loadModState(this)
            runOnUiThread {
                uiState = uiState.copy(
                    manifests = manifests,
                    modState = modState,
                    installingModId = null,
                )
                result.onSuccess { manifest ->
                    AppToast.show(this, tr("Mod installed: {0}", manifest.name))
                }.onFailure { err ->
                    val msg = if (err is RecompRuntime.InvalidModException) {
                        tr("That file isn't a valid Gen1Recomp mod (no manifest.json)")
                    } else {
                        tr("Couldn't install mod")
                    }
                    AppToast.show(this, msg, long = true)
                }
            }
        }
    }

    // ---- Official Gen1Recomp APK installer ----------------------------------

    private fun installRuntime() {
        if (uiState.runtime.installing) return
        uiState = uiState.copy(
            runtime = uiState.runtime.copy(installing = true, installStatus = tr("LOADING")),
        )
        networkWorker.execute {
            var apkUrl = latestApkUrl
            if (apkUrl == null) {
                val rel = RecompRuntime.fetchLatestRelease()
                if (rel != null) {
                    apkUrl = rel.second
                    latestApkUrl = apkUrl
                    runOnUiThread {
                        uiState = uiState.copy(
                            runtime = uiState.runtime.copy(latestVersion = rel.first),
                        )
                    }
                }
            }
            var lastPct = -1
            RecompRuntime.downloadAndInstallApk(this, apkUrl) { progress ->
                val pct = (progress * 100).toInt().coerceIn(0, 100)
                if (pct != lastPct) {
                    lastPct = pct
                    runOnUiThread {
                        uiState = uiState.copy(
                            runtime = uiState.runtime.copy(
                                installing = true,
                                installStatus = tr("DOWNLOADING… {0}%", pct),
                            ),
                        )
                    }
                }
            }
            runOnUiThread {
                uiState = uiState.copy(
                    runtime = uiState.runtime.copy(installing = false, installStatus = null),
                )
            }
        }
    }

    private fun openReleases() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RecompCatalog.UPSTREAM_RELEASES_PAGE)))
        }
    }

    companion object {
        const val EXTRA_GAME = "recomp_game"
        const val EXTRA_TAB = "recomp_tab"
        const val TAB_INSTALLED = 0
        const val TAB_BROWSE = 1
        const val TAB_RUNTIME = 2
    }
}
