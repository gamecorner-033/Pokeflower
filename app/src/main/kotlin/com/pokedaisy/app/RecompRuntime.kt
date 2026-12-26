package com.pokedaisy.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import com.pokedaisy.app.companion.data.RecompCatalog
import com.pokedaisy.app.companion.data.RecompGame
import com.pokedaisy.app.companion.data.RecompModIndexEntry
import com.pokedaisy.app.companion.data.RecompModManifest
import com.pokedaisy.app.companion.data.RecompModState
import com.pokedaisy.app.companion.data.RecompMods
import com.pokedaisy.app.companion.data.RecompOptionsLua
import com.pokedaisy.app.companion.i18n.tr
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Android runtime bridge for the official unmodified Gen1Recomp app (`com.theboisclub.pokemonred`
 * / `.dev`): package detection, storage root resolution, mod scanning / installation / deletion,
 * lossless atomic `options.lua` persistence, official release APK downloads, and direct game
 * launching via `gen1recomp++://launch?game=...`.
 *
 * All filesystem and network operations are blocking and must be called off the UI thread.
 */
object RecompRuntime {

    private const val TAG = "pokedaisy/recomp"
    private const val STORAGE_ROOT_MARKER = "g1r_storage_folder.txt"
    private const val PORTABLE_MARKER = "portable.txt"
    private const val OPTIONS_FILE = "options.lua"
    private const val OPTIONS_BAK = "options.lua.bak"
    private const val MODS_SUBDIR = "mods"
    private const val IMPORTS_SUBDIR = "imports"
    private const val BASEROMS_SUBDIR = "baseroms"
    private const val PUBLIC_G1R_DIR = "/storage/emulated/0/G1R"
    private const val MAX_ZIP_ENTRIES = 10_000
    private const val MAX_ZIP_BYTES = 256L shl 20 // 256 MiB safety cap
    private const val MAX_REDIRECTS = 5

    private val PACKAGES = listOf(
        RecompCatalog.ANDROID_PACKAGE,
        "${RecompCatalog.ANDROID_PACKAGE}.dev",
    )

    private val ioLock = Any()

    /** APK awaiting Android's "install unknown apps" permission; resumed in [resumePendingInstall]. */
    @Volatile
    private var pendingApk: File? = null

    /** Thrown when an imported archive has no valid `manifest.json`. */
    class InvalidModException(message: String) : IllegalArgumentException(message)

    // ---- Package detection --------------------------------------------------

    fun installedPackage(ctx: Context): String? {
        val pm = ctx.packageManager
        for (pkg in PACKAGES) {
            if (packageInfoOrNull(pm, pkg) != null) return pkg
        }
        return null
    }

    fun isInstalled(ctx: Context): Boolean = installedPackage(ctx) != null

    fun installedVersion(ctx: Context): String? {
        val pkg = installedPackage(ctx) ?: return null
        return packageInfoOrNull(ctx.packageManager, pkg)?.versionName?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun packageInfoOrNull(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
    }.getOrNull()

    // ---- Storage root resolution --------------------------------------------

    private fun loveSaveDir(pkg: String): File =
        File("/storage/emulated/0/Android/data/$pkg/files/save/pokemon-love2d")

    /**
     * Resolves the writable Gen1Recomp storage root in priority order:
     * 1. Path written in `<loveSaveDir>/g1r_storage_folder.txt` (if readable and writable).
     * 2. `/storage/emulated/0/G1R` if already writable or All Files Access is granted (ensuring
     *    `portable.txt`, `mods/`, and best-effort `g1r_storage_folder.txt`).
     * 3. `/storage/emulated/0/Android/data/<pkg>/files/save/pokemon-love2d` if writable.
     * 4. Fallback `File(AppStorage.root(ctx), "recomp")` (always writable).
     */
    fun storageRoot(ctx: Context): File {
        val pkg = installedPackage(ctx) ?: RecompCatalog.ANDROID_PACKAGE
        val loveDir = loveSaveDir(pkg)

        // 1. Existing g1r_storage_folder.txt redirect
        val marker = File(loveDir, STORAGE_ROOT_MARKER)
        val configuredPath = runCatching {
            if (marker.isFile && marker.canRead()) marker.readText(Charsets.UTF_8).trim() else null
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        if (configuredPath != null) {
            val configured = File(configuredPath)
            if (isWritableDir(configured)) {
                File(configured, MODS_SUBDIR).mkdirs()
                return configured
            }
        }

        // 2. Shared /storage/emulated/0/G1R (portable storage root accessible to both apps)
        val publicG1r = File(PUBLIC_G1R_DIR)
        if ((publicG1r.isDirectory && isWritableDir(publicG1r)) ||
            (StorageAccess.hasAllFilesAccess(ctx) && isWritableDir(publicG1r))
        ) {
            ensurePortableLayout(publicG1r, loveDir)
            return publicG1r
        }

        // 3. Gen1Recomp's own LÖVE save directory (accessible on Android <=10 or rooted/special setups)
        if (isWritableDir(loveDir)) {
            File(loveDir, MODS_SUBDIR).mkdirs()
            return loveDir
        }

        // 4. App-private fallback (always writable)
        return File(AppStorage.root(ctx), "recomp").apply {
            mkdirs()
            File(this, MODS_SUBDIR).mkdirs()
        }
    }

    fun modsDir(ctx: Context): File = File(storageRoot(ctx), MODS_SUBDIR).apply { mkdirs() }

    private fun ensurePortableLayout(g1rDir: File, loveDir: File) {
        runCatching {
            File(g1rDir, MODS_SUBDIR).mkdirs()
            val portable = File(g1rDir, PORTABLE_MARKER)
            if (!portable.exists()) portable.writeText("portable\n", Charsets.UTF_8)
        }
        // Best-effort pointer file so Gen1Recomp uses /storage/emulated/0/G1R automatically if reachable.
        runCatching {
            if (loveDir.isDirectory && loveDir.canWrite()) {
                val marker = File(loveDir, STORAGE_ROOT_MARKER)
                val existing = if (marker.isFile && marker.canRead()) marker.readText(Charsets.UTF_8).trim() else null
                if (existing != g1rDir.absolutePath) {
                    marker.writeText(g1rDir.absolutePath + "\n", Charsets.UTF_8)
                }
            }
        }
    }

    private fun isWritableDir(dir: File): Boolean = runCatching {
        if (!dir.isDirectory && !dir.mkdirs()) return false
        if (!dir.canWrite()) return false
        val probe = File(dir, ".pf_write_probe_${Thread.currentThread().id}")
        FileOutputStream(probe).use { it.write(0) }
        probe.delete()
        true
    }.getOrDefault(false)

    // ---- Mod scanning & options.lua persistence -----------------------------

    /** Scans `<storageRoot>/mods/<mod>/manifest.json` one level deep. */
    fun scanMods(ctx: Context): List<RecompModManifest> = synchronized(ioLock) {
        val dir = File(storageRoot(ctx), MODS_SUBDIR)
        val children = dir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return emptyList()
        children.mapNotNull { modDir ->
            val manifestFile = File(modDir, "manifest.json")
            if (!manifestFile.isFile) return@mapNotNull null
            runCatching {
                val json = manifestFile.readText(Charsets.UTF_8)
                RecompMods.parseManifest(json, modDir.name)
            }.onFailure { Log.w(TAG, "Failed to parse manifest in ${modDir.name}: $it") }.getOrNull()
        }.sortedWith(compareBy<RecompModManifest>({ it.priority }, { it.id }))
    }

    /** Reads `<storageRoot>/options.lua` (fallback `.bak`) via [RecompOptionsLua.parse]. */
    fun loadModState(ctx: Context): RecompModState = synchronized(ioLock) {
        val root = storageRoot(ctx)
        val raw = readOptionsText(root) ?: return RecompModState()
        RecompOptionsLua.parse(raw)
    }

    /**
     * Losslessly updates `<storageRoot>/options.lua` via [RecompOptionsLua.update], using
     * atomic `.tmp` + `fd.sync()` + `.bak` backup copy + rename.
     */
    fun saveModState(ctx: Context, state: RecompModState) = synchronized(ioLock) {
        val root = storageRoot(ctx).apply { mkdirs() }
        val optionsFile = File(root, OPTIONS_FILE)
        val bakFile = File(root, OPTIONS_BAK)
        val tmpFile = File(root, "$OPTIONS_FILE.tmp")

        val existing = readOptionsText(root)
        val updated = RecompOptionsLua.update(existing, state)
        val bytes = updated.toByteArray(Charsets.UTF_8)

        FileOutputStream(tmpFile).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }

        if (optionsFile.isFile && optionsFile.length() > 0L) {
            runCatching {
                val bakTmp = File(root, "$OPTIONS_BAK.tmp")
                optionsFile.inputStream().use { input ->
                    FileOutputStream(bakTmp).use { out ->
                        input.copyTo(out)
                        out.flush()
                        out.fd.sync()
                    }
                }
                if (bakFile.exists()) bakFile.delete()
                if (!bakTmp.renameTo(bakFile)) {
                    bakTmp.copyTo(bakFile, overwrite = true)
                    bakTmp.delete()
                }
            }.onFailure { Log.w(TAG, "Could not refresh options.lua.bak: $it") }
        }

        if (!tmpFile.renameTo(optionsFile)) {
            FileOutputStream(optionsFile).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            tmpFile.delete()
        }
    }

    private fun readOptionsText(root: File): String? {
        for (name in listOf(OPTIONS_FILE, OPTIONS_BAK)) {
            val f = File(root, name)
            val text = runCatching {
                if (f.isFile && f.length() > 0L) f.readText(Charsets.UTF_8) else null
            }.getOrNull()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    // ---- Mod ZIP import & deletion ------------------------------------------

    /**
     * Safely extracts a mod `.zip` stream (rejecting zip-slip `..` paths), locates `manifest.json`
     * at the root or inside a single top-level folder, validates it via [RecompMods.parseManifest],
     * and installs it into `<storageRoot>/mods/<manifest.id>/` while preserving any existing
     * `baseroms/` subfolder.
     */
    fun importModZip(ctx: Context, stream: InputStream): Result<RecompModManifest> = runCatching {
        synchronized(ioLock) {
            val stageDir = File(ctx.cacheDir, "recomp-mod-stage-${System.nanoTime()}").apply { mkdirs() }
            try {
                extractZipSafely(stream, stageDir)
                val modSourceDir = locateManifestDir(stageDir)
                    ?: throw InvalidModException("No manifest.json found in zip")
                val manifestJson = File(modSourceDir, "manifest.json").readText(Charsets.UTF_8)
                val parsed = RecompMods.parseManifest(manifestJson, modSourceDir.name)
                    ?: throw InvalidModException("Invalid manifest.json")

                val safeId = parsed.id
                require(safeId.isNotEmpty() && !safeId.contains('/') && !safeId.contains('\\') && !safeId.contains("..")) {
                    "Unsafe mod id: $safeId"
                }

                val modsRoot = modsDir(ctx)
                val destDir = File(modsRoot, safeId)
                val modsCanonical = modsRoot.canonicalFile
                require(destDir.canonicalFile.parentFile == modsCanonical) {
                    "Target directory escapes mods root"
                }

                installStagedModPreservingBaseroms(modSourceDir, destDir)
                parsed.copy(folderName = safeId)
            } finally {
                stageDir.deleteRecursively()
            }
        }
    }

    private fun extractZipSafely(stream: InputStream, stageDir: File) {
        val stageCanonical = stageDir.canonicalPath
        val prefix = if (stageCanonical.endsWith(File.separator)) stageCanonical else stageCanonical + File.separator
        var entries = 0
        var totalBytes = 0L
        val buf = ByteArray(1 shl 15)

        ZipInputStream(BufferedInputStream(stream)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries++
                if (entries > MAX_ZIP_ENTRIES) throw IOException("Mod zip has too many entries")

                val rawName = entry.name.replace('\\', '/')
                if (rawName.isEmpty() || rawName.startsWith("/") || rawName.contains(':')) {
                    throw SecurityException("Unsafe zip entry path: ${entry.name}")
                }
                val segments = rawName.split('/').filter { it.isNotEmpty() }
                if (segments.any { it == ".." || it == "." }) {
                    throw SecurityException("Zip-slip entry rejected: ${entry.name}")
                }
                if (segments.isEmpty()) continue
                if (segments.first() == "__MACOSX" || segments.last().startsWith("._")) {
                    zis.closeEntry()
                    continue
                }

                val outFile = File(stageDir, segments.joinToString(File.separator))
                val outCanonical = outFile.canonicalPath
                if (outCanonical != stageCanonical && !outCanonical.startsWith(prefix)) {
                    throw SecurityException("Zip entry escapes target dir: ${entry.name}")
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n < 0) break
                            totalBytes += n
                            if (totalBytes > MAX_ZIP_BYTES) throw IOException("Mod zip exceeds size limit")
                            out.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun locateManifestDir(stageDir: File): File? {
        if (File(stageDir, "manifest.json").isFile) return stageDir
        val children = stageDir.listFiles { f -> !f.name.startsWith(".") && f.name != "__MACOSX" }.orEmpty()
        if (children.size == 1 && children[0].isDirectory && File(children[0], "manifest.json").isFile) {
            return children[0]
        }
        return null
    }

    private fun installStagedModPreservingBaseroms(sourceDir: File, destDir: File) {
        if (!destDir.exists()) {
            destDir.mkdirs()
        } else {
            // Remove previous mod files while preserving any existing baseroms/ directory verbatim.
            destDir.listFiles().orEmpty().forEach { child ->
                if (!child.name.equals(BASEROMS_SUBDIR, ignoreCase = true)) {
                    child.deleteRecursively()
                }
            }
        }
        copyTreePreservingExistingBaseroms(sourceDir, destDir, inBaseroms = false)
    }

    private fun copyTreePreservingExistingBaseroms(src: File, dst: File, inBaseroms: Boolean) {
        dst.mkdirs()
        for (child in src.listFiles().orEmpty()) {
            val target = File(dst, child.name)
            val childInBaseroms = inBaseroms || child.name.equals(BASEROMS_SUBDIR, ignoreCase = true)
            if (child.isDirectory) {
                copyTreePreservingExistingBaseroms(child, target, childInBaseroms)
            } else if (child.isFile) {
                if (inBaseroms && target.exists()) continue
                child.copyTo(target, overwrite = true)
            }
        }
    }

    /** Deletes `<storageRoot>/mods/<manifest.folderName>`. */
    fun deleteMod(ctx: Context, manifest: RecompModManifest): Boolean = synchronized(ioLock) {
        val folder = manifest.folderName
        if (folder.isBlank() || folder.contains('/') || folder.contains('\\') || folder.contains("..")) return false
        val root = modsDir(ctx)
        val target = File(root, folder)
        val ok = runCatching {
            target.canonicalFile.parentFile == root.canonicalFile && target.isDirectory && target.deleteRecursively()
        }.getOrDefault(false)
        ok
    }

    // ---- Official mod index -------------------------------------------------

    fun fetchModIndex(): Result<List<RecompModIndexEntry>> {
        val primary = fetchUrlText(RecompCatalog.MOD_INDEX_URL)
        if (primary.isSuccess) {
            val parsed = RecompMods.parseModIndex(primary.getOrThrow())
            if (parsed.isNotEmpty()) return Result.success(parsed)
        }
        val fallback = fetchUrlText(RecompCatalog.MOD_INDEX_FALLBACK_URL)
        return fallback.map { RecompMods.parseModIndex(it) }
    }

    fun installIndexMod(ctx: Context, entry: RecompModIndexEntry): Result<RecompModManifest> {
        val url = entry.downloadUrl?.trim()?.takeIf { it.startsWith("https://") }
            ?: return Result.failure(IllegalArgumentException("No HTTPS download URL for ${entry.id}"))
        return runCatching {
            val conn = openHttpsFollowingRedirects(url)
            try {
                if (conn.responseCode !in 200..299) {
                    throw IOException("HTTP ${conn.responseCode} downloading ${entry.id}")
                }
                conn.inputStream.use { input ->
                    importModZip(ctx, input).getOrThrow()
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    // ---- Official Gen1Recomp APK release check & installer ------------------

    /**
     * Fetches the latest official Gen1Recomp GitHub release and returns `(version, apkDownloadUrl)`.
     */
    fun fetchLatestRelease(): Pair<String, String?>? = runCatching {
        val body = fetchUrlText(RecompCatalog.UPSTREAM_RELEASES_API).getOrThrow()
        val obj = JSONObject(body)
        val tag = obj.optString("tag_name").trim().removePrefix("v")
        if (tag.isEmpty()) return null
        val assets = obj.optJSONArray("assets")
        var apkUrl: String? = null
        if (assets != null) {
            val list = (0 until assets.length()).map { assets.getJSONObject(it) }
            val chosen = list.firstOrNull { it.optString("name").endsWith("-android.apk", ignoreCase = true) }
                ?: list.firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            apkUrl = chosen?.optString("browser_download_url")?.trim()?.takeIf { it.startsWith("https://") }
        }
        tag to apkUrl
    }.onFailure { Log.w(TAG, "Failed to fetch Gen1Recomp release: $it") }.getOrNull()

    /**
     * Downloads the official unmodified Gen1Recomp APK into `cacheDir/recomp/` and launches Android's
     * package installer via `FileProvider` (`${applicationId}.updates`), falling back to opening
     * [RecompCatalog.UPSTREAM_RELEASES_PAGE] in the browser. Blocking; call off the UI thread.
     */
    fun downloadAndInstallApk(
        activity: ComponentActivity,
        downloadUrl: String?,
        onProgress: (Float) -> Unit,
    ): Boolean {
        val url = downloadUrl?.trim()?.takeIf { it.startsWith("https://") }
        if (url == null) {
            openReleasesPage(activity)
            return true
        }

        val recompCache = File(activity.cacheDir, "recomp").apply { mkdirs() }
        val apkName = url.substringAfterLast('/').substringBefore('?').takeIf { it.endsWith(".apk", ignoreCase = true) }
            ?: "gen1recomp-android.apk"
        val dest = File(recompCache, apkName)
        val tmp = File(recompCache, "$apkName.part")

        val downloaded = runCatching {
            // Remove older cached APKs before downloading.
            recompCache.listFiles().orEmpty().forEach { old ->
                if (old != dest && old != tmp) old.delete()
            }
            val conn = openHttpsFollowingRedirects(url)
            try {
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                val total = conn.contentLengthLong
                var read = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0L) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
                if (read <= 0L) throw IOException("Empty APK download")
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                true
            } finally {
                conn.disconnect()
            }
        }.onFailure {
            tmp.delete()
            Log.w(TAG, "APK download failed: $it")
        }.getOrDefault(false)

        if (!downloaded || !isValidRecompApk(activity, dest)) {
            if (downloaded) dest.delete()
            openReleasesPage(activity)
            return false
        }

        activity.runOnUiThread { installApk(activity, dest) }
        return true
    }

    /** Resumes launching the installer if the user just granted "install unknown apps" permission. */
    fun resumePendingInstall(activity: ComponentActivity) {
        val apk = pendingApk ?: return
        if (!apk.isFile) {
            pendingApk = null
            return
        }
        if (canInstallPackages(activity)) {
            pendingApk = null
            launchApkInstaller(activity, apk)
        }
    }

    fun openReleasesPage(activity: ComponentActivity) {
        activity.runOnUiThread {
            runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RecompCatalog.UPSTREAM_RELEASES_PAGE)))
            }
        }
    }

    private fun isValidRecompApk(ctx: Context, apk: File): Boolean = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ctx.packageManager.getPackageArchiveInfo(apk.path, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageArchiveInfo(apk.path, 0)
        }
        info != null && info.packageName in PACKAGES
    }.getOrDefault(false)

    private fun canInstallPackages(activity: ComponentActivity): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()

    private fun installApk(activity: ComponentActivity, apk: File) {
        if (!canInstallPackages(activity)) {
            val opened = runCatching {
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")),
                )
            }.isSuccess
            if (opened) {
                pendingApk = apk
                Toast.makeText(activity, tr("Allow PokeFlower to install apps, then come back"), Toast.LENGTH_LONG).show()
                return
            }
        }
        launchApkInstaller(activity, apk)
    }

    private fun launchApkInstaller(activity: ComponentActivity, apk: File) {
        val launched = runCatching {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            @Suppress("DEPRECATION")
            val candidates = activity.packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != activity.packageName }
            val isSystem = { c: ResolveInfo ->
                c.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            }
            val isInstaller = { c: ResolveInfo -> "packageinstaller" in c.activityInfo.packageName }
            (candidates.firstOrNull { isSystem(it) && isInstaller(it) }
                ?: candidates.firstOrNull(isInstaller)
                ?: candidates.firstOrNull(isSystem)
                ?: candidates.firstOrNull())
                ?.let { intent.setClassName(it.activityInfo.packageName, it.activityInfo.name) }
            activity.startActivity(intent)
        }.isSuccess
        if (!launched) openReleasesPage(activity)
    }

    // ---- Direct game launch -------------------------------------------------

    /**
     * Snapshots any existing canonical `.sav`, stages an unpacked copy of [rom] into
     * `<storageRoot>/imports/<rom.name>` (when writable) so Gen1Recomp can import it effortlessly
     * on first run, and launches Gen1Recomp directly into [game].
     *
     * Blocking I/O runs before launching the intent — invoke off the UI thread.
     */
    fun launchGame(activity: ComponentActivity, prefs: Prefs, rom: File, game: RecompGame): Boolean {
        val pkg = installedPackage(activity) ?: return false

        // 1. Snapshot canonical .sav before handing off to Gen1Recomp.
        runCatching {
            val sav = SavesLocation.saveFor(activity, prefs, rom)
            if (sav.isFile) SaveBackups.snapshot(sav, settings = SaveBackups.Settings.from(prefs))
        }.onFailure { Log.w(TAG, "Pre-launch save snapshot failed: $it") }

        // 2. Stage unpacked ROM copy into <storageRoot>/imports/<name> if writable.
        runCatching {
            val playable = RomArchive.playable(rom, activity.cacheDir) ?: rom
            val importsDir = File(storageRoot(activity), IMPORTS_SUBDIR)
            if (isWritableDir(importsDir)) {
                val destName = if (RomArchive.isArchive(rom)) playable.name else rom.name
                val dest = File(importsDir, destName)
                if (!dest.isFile || dest.length() != playable.length()) {
                    val tmp = File(importsDir, "$destName.tmp")
                    playable.inputStream().use { input ->
                        FileOutputStream(tmp).use { out ->
                            input.copyTo(out, 1 shl 16)
                            out.flush()
                        }
                    }
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }.onFailure { Log.w(TAG, "ROM staging into imports/ skipped: $it") }

        // 3. Launch official Gen1Recomp via gen1recomp++://launch?game=<id> (+ package & extra).
        val uri = Uri.parse(RecompCatalog.launchUri(game.id))
        val deepLink = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(pkg)
            putExtra("game", game.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { activity.startActivity(deepLink) }.isSuccess) return true

        // Fallback for older Gen1Recomp builds without the deep-link filter registered.
        val launcherIntent = activity.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            putExtra("game", game.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        return runCatching { activity.startActivity(launcherIntent) }.isSuccess
    }

    // ---- Networking helpers -------------------------------------------------

    private fun fetchUrlText(url: String): Result<String> = runCatching {
        val conn = openHttpsFollowingRedirects(url)
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode} for $url")
            conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    private fun openHttpsFollowingRedirects(startUrl: String): HttpURLConnection {
        var current = startUrl
        repeat(MAX_REDIRECTS) {
            require(current.startsWith("https://")) { "Only HTTPS URLs are permitted: $current" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json, */*")
                setRequestProperty("User-Agent", "PokeFlower/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirect without Location header")
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects for $startUrl")
    }
}
