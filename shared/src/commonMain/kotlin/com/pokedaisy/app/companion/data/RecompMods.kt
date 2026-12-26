package com.pokedaisy.app.companion.data

/** Parsed metadata from a Gen1Recomp mod's `manifest.json`. */
data class RecompModManifest(
    val id: String,
    val folderName: String,
    val name: String,
    val version: String,
    val entry: String,
    val api: Int? = null,
    val profile: String? = null,
    val category: String? = null,
    val games: List<String> = emptyList(),
    val priority: Int = 0,
    val dependencies: List<String> = emptyList(),
    val optionalDependencies: List<String> = emptyList(),
    val conflicts: List<String> = emptyList(),
    val experimental: Boolean = false,
    val github: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val gen2compat: Boolean = false,
) {
    /**
     * Checks whether this mod declares compatibility with [game], matching Gen1Recomp's rules:
     * - Empty `games`: Gen 1 always supported, Gen 2 supported if `gen2compat == true`, Gen 3 false.
     * - Non-empty `games`: supports `"all"`, generation/group tags (`"gen1"`, `"gen2"`, `"gen3"`,
     *   `"frlg"`, `"rse"`), canonical game ids (`"red"`..`"emerald"`), or short aliases.
     */
    fun supportsGame(game: RecompGame): Boolean {
        if (games.isEmpty()) {
            return when (game.generation) {
                RecompGeneration.GEN1 -> true
                RecompGeneration.GEN2 -> gen2compat
                RecompGeneration.GEN3 -> false
            }
        }
        return gamesMatch(games, game)
    }
}

/** Entry from the official Gen1Recomp mod index (`data/index.json`). */
data class RecompModIndexEntry(
    val id: String,
    val folder: String,
    val title: String,
    val author: String,
    val version: String,
    val summary: String,
    val categories: List<String> = emptyList(),
    val games: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val repo: String? = null,
    val github: String? = null,
    val license: String? = null,
    val api: Int? = null,
    val profile: String? = null,
    val experimental: Boolean = false,
    val featured: Boolean = false,
    val dependencies: List<String> = emptyList(),
    val conflicts: List<String> = emptyList(),
    val downloadUrl: String? = null,
    val downloadSize: Long? = null,
    val latestVersion: String? = null,
    val publishedAt: String? = null,
    val downloadsTotal: Int = 0,
    val downloadsRecent: Int = 0,
    val thumbnailPath: String? = null,
) {
    val effectiveVersion: String get() = latestVersion?.takeIf { it.isNotBlank() } ?: version

    fun supportsGame(game: RecompGame): Boolean {
        if (games.isEmpty()) return game.generation == RecompGeneration.GEN1
        return gamesMatch(games, game)
    }
}

/** A pair of simultaneously enabled mods that declare a conflict with each other. */
data class RecompModConflict(
    val modId: String,
    val conflictsWith: String,
)

/** Dependency and conflict diagnostics across currently enabled mods for a game (or global scope). */
data class RecompModDiagnostics(
    val missingDependencies: Map<String, List<String>> = emptyMap(),
    val activeConflicts: List<RecompModConflict> = emptyList(),
) {
    val hasIssues: Boolean get() = missingDependencies.isNotEmpty() || activeConflicts.isNotEmpty()

    fun missingFor(modId: String): List<String> = missingDependencies[modId].orEmpty()

    fun conflictsFor(modId: String): List<String> =
        activeConflicts
            .filter { it.modId == modId || it.conflictsWith == modId }
            .map { if (it.modId == modId) it.conflictsWith else it.modId }
            .distinct()
}

/**
 * Mod enablement, per-game overrides, load order, compatibility overrides, and safe mode
 * backed by Gen1Recomp's `<storageRoot>/options.lua`.
 */
data class RecompModState(
    val mods: Map<String, Boolean> = emptyMap(),
    val modsByVersion: Map<String, Map<String, Boolean>> = emptyMap(),
    val modsByVersionMigrated: Boolean = true,
    val modOrder: List<String> = emptyList(),
    val modsGen2: Map<String, Set<String>> = emptyMap(),
    val safeMode: Boolean = false,
) {
    /** Whether "Try here anyway" (`modsGen2[modId][game.id]`) is enabled for [modId] on [game]. */
    fun isCompatOverridden(modId: String, game: RecompGame): Boolean =
        modsGen2[modId]?.contains(game.id) == true

    /** Sets or clears the "Try here anyway" compatibility override for [modId] on [game]. */
    fun setCompatOverride(modId: String, game: RecompGame, allow: Boolean): RecompModState {
        val current = modsGen2[modId].orEmpty()
        val updated = if (allow) current + game.id else current - game.id
        val nextMap = if (updated.isEmpty()) modsGen2 - modId else modsGen2 + (modId to updated)
        return copy(modsGen2 = nextMap)
    }

    /**
     * Resolves whether [modId] is enabled for [game] (or globally when `game == null`).
     * - When both [game] and [manifest] are provided and `!manifest.supportsGame(game)`, returns
     *   `false` unless `modsGen2[modId]` overrides compatibility for [game].
     * - Per-game `modsByVersion[game.id][modId]` takes precedence over global `mods[modId]`.
     * - Unspecified mods default to `false`.
     */
    fun isEnabled(
        modId: String,
        game: RecompGame? = null,
        manifest: RecompModManifest? = null,
    ): Boolean {
        if (game != null && manifest != null && !manifest.supportsGame(game) && !isCompatOverridden(modId, game)) {
            return false
        }
        val perGame = game?.let { modsByVersion[it.id]?.get(modId) }
        if (perGame != null) return perGame
        return mods[modId] ?: false
    }

    /**
     * Updates enablement for [modId]. When [game] is non-null, writes to `modsByVersion[game.id]`
     * and sets `modsByVersionMigrated = true`; when `game == null`, updates the global `mods` table.
     */
    fun setEnabled(modId: String, game: RecompGame?, enabled: Boolean): RecompModState {
        if (game == null) {
            return copy(mods = mods + (modId to enabled))
        }
        val existing = modsByVersion[game.id].orEmpty()
        return copy(
            modsByVersion = modsByVersion + (game.id to (existing + (modId to enabled))),
            modsByVersionMigrated = true,
        )
    }

    /**
     * Moves [modId] by [delta] positions (negative = earlier load priority, positive = later)
     * within the combined list of `modOrder` and [allIds].
     */
    fun moveOrder(modId: String, delta: Int, allIds: List<String>): RecompModState {
        val combined = LinkedHashSet<String>()
        for (id in modOrder) {
            if (id.isNotBlank()) combined.add(id)
        }
        for (id in allIds) {
            if (id.isNotBlank()) combined.add(id)
        }
        val list = combined.toMutableList()
        val index = list.indexOf(modId)
        if (index < 0 || delta == 0) return this
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return copy(modOrder = list)
        val item = list.removeAt(index)
        list.add(target, item)
        return copy(modOrder = list)
    }

    /**
     * Computes the effective load order for [manifests]:
     * 1. Explicit [modOrder] entries first, then unlisted mods sorted by `priority` ascending then `id`.
     * 2. Hard `dependencies` between present manifests are respected via stable topological ordering
     *    (dependencies load before dependents; cycles fall back to base order deterministically).
     */
    fun effectiveOrder(manifests: List<RecompModManifest>): List<RecompModManifest> {
        if (manifests.size <= 1) return manifests.toList()
        val explicitRank = HashMap<String, Int>(modOrder.size)
        modOrder.forEachIndexed { idx, id -> if (id !in explicitRank) explicitRank[id] = idx }

        val baseSorted = manifests.sortedWith(
            compareBy<RecompModManifest>(
                { explicitRank[it.id] ?: Int.MAX_VALUE },
                { it.priority },
                { it.id },
            )
        )
        val indexById = HashMap<String, Int>(baseSorted.size)
        baseSorted.forEachIndexed { idx, m -> if (m.id !in indexById) indexById[m.id] = idx }

        val n = baseSorted.size
        val inDegree = IntArray(n)
        val dependents = Array(n) { mutableListOf<Int>() }
        for (i in 0 until n) {
            val seenDeps = HashSet<Int>()
            for (depId in baseSorted[i].dependencies) {
                val depIdx = indexById[depId] ?: continue
                if (depIdx != i && seenDeps.add(depIdx)) {
                    dependents[depIdx].add(i)
                    inDegree[i]++
                }
            }
        }

        val emitted = BooleanArray(n)
        val result = ArrayList<RecompModManifest>(n)
        repeat(n) {
            var next = -1
            for (i in 0 until n) {
                if (!emitted[i] && inDegree[i] == 0) {
                    next = i
                    break
                }
            }
            if (next == -1) {
                // Cycle fallback: pick earliest remaining in base order.
                for (i in 0 until n) {
                    if (!emitted[i]) {
                        next = i
                        break
                    }
                }
            }
            emitted[next] = true
            result.add(baseSorted[next])
            for (depOf in dependents[next]) {
                if (inDegree[depOf] > 0) inDegree[depOf]--
            }
        }
        return result
    }

    /**
     * Checks enabled mods in [manifests] (for [game], or globally when `game == null`) for
     * missing required dependencies and active mutual conflicts.
     */
    fun diagnostics(
        manifests: List<RecompModManifest>,
        game: RecompGame? = null,
    ): RecompModDiagnostics {
        val enabled = manifests.filter { isEnabled(it.id, game, it) }
        val enabledIds = enabled.map { it.id }.toSet()

        val missing = LinkedHashMap<String, List<String>>()
        val conflictPairs = LinkedHashSet<Pair<String, String>>()
        val conflicts = mutableListOf<RecompModConflict>()

        for (mod in enabled) {
            val missingDeps = mod.dependencies.filter { dep -> dep.isNotBlank() && dep !in enabledIds }.distinct()
            if (missingDeps.isNotEmpty()) {
                missing[mod.id] = missingDeps
            }
            for (other in mod.conflicts) {
                if (other.isBlank() || other == mod.id || other !in enabledIds) continue
                val key = if (mod.id <= other) mod.id to other else other to mod.id
                if (conflictPairs.add(key)) {
                    conflicts.add(RecompModConflict(mod.id, other))
                }
            }
        }

        return RecompModDiagnostics(
            missingDependencies = missing,
            activeConflicts = conflicts,
        )
    }
}

/** Pure-KMP parsers for Gen1Recomp `manifest.json` and `gen1recomp-mod-index` `index.json`. */
object RecompMods {
    private val MOD_ID_REGEX = Regex("^[A-Za-z0-9_-]+$")

    /**
     * Parses a mod's `manifest.json`. Returns `null` if JSON is malformed or required fields
     * (`id`, `name`, valid `entry`) are missing or invalid.
     */
    fun parseManifest(json: String, folderName: String): RecompModManifest? {
        val root = MinimalJson.parseObjectOrNull(json) ?: return null
        val id = root.stringOrNull("id")?.trim() ?: return null
        if (!MOD_ID_REGEX.matches(id)) return null
        val name = root.stringOrNull("name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val version = root.stringOrNull("version")?.trim() ?: ""
        val rawEntry = root["entry"]
        val entry = when (rawEntry) {
            null -> "main.lua"
            is String -> rawEntry.trim()
            else -> return null
        }
        if (entry.isEmpty() || entry.contains("..")) return null

        val api = root.intOrNull("api")
        val profile = root.stringOrNull("profile")?.trim()?.takeIf { it.isNotEmpty() }
        val category = root.stringOrNull("category")?.trim()?.takeIf { it.isNotEmpty() }
            ?: root.stringList("categories").firstOrNull()
        val games = root.stringOrList("games")
        val priority = root.intOrNull("priority") ?: 0
        val dependencies = root.idList("dependencies")
        val optionalDependencies = root.idList("optional_dependencies")
        val conflicts = (root.idList("conflicts") + root.idList("incompatible")).distinct()
        val experimental = root.boolOrNull("experimental") ?: false
        val github = root.stringOrNull("github")?.trim()?.takeIf { it.isNotEmpty() }
        val summary = root.stringOrNull("summary")?.trim()?.takeIf { it.isNotEmpty() }
        val author = root.stringOrNull("author")?.trim()?.takeIf { it.isNotEmpty() }
        val gen2compat = root.boolOrNull("gen2compat") ?: false

        return RecompModManifest(
            id = id,
            folderName = folderName,
            name = name,
            version = version,
            entry = entry,
            api = api,
            profile = profile,
            category = category,
            games = games,
            priority = priority,
            dependencies = dependencies,
            optionalDependencies = optionalDependencies,
            conflicts = conflicts,
            experimental = experimental,
            github = github,
            summary = summary,
            author = author,
            gen2compat = gen2compat,
        )
    }

    /**
     * Parses the official `gen1recomp-mod-index` `data/index.json` (either `{ "mods": [...] }`
     * or a bare JSON array of mod objects). Malformed entries are skipped safely.
     */
    fun parseModIndex(json: String): List<RecompModIndexEntry> {
        val parsed = MinimalJson.parseOrNull(json) ?: return emptyList()
        val rawList: List<*> = when (parsed) {
            is Map<*, *> -> parsed["mods"] as? List<*> ?: return emptyList()
            is List<*> -> parsed
            else -> return emptyList()
        }
        val out = ArrayList<RecompModIndexEntry>(rawList.size)
        for (item in rawList) {
            @Suppress("UNCHECKED_CAST")
            val obj = item as? Map<String, Any?> ?: continue
            val id = obj.stringOrNull("id")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val folder = obj.stringOrNull("folder")?.trim()?.takeIf { it.isNotEmpty() } ?: id
            val title = obj.stringOrNull("title")?.trim()?.takeIf { it.isNotEmpty() }
                ?: obj.stringOrNull("name")?.trim()?.takeIf { it.isNotEmpty() }
                ?: id
            val author = obj.stringOrNull("author")?.trim() ?: ""
            val version = obj.stringOrNull("version")?.trim() ?: ""
            val summary = obj.stringOrNull("summary")?.trim() ?: ""
            val categories = obj.stringOrList("categories").ifEmpty { obj.stringOrList("category") }
            val games = obj.stringOrList("games")
            val tags = obj.stringList("tags")
            val repo = obj.stringOrNull("repo")?.trim()?.takeIf { it.isNotEmpty() }
            val github = obj.stringOrNull("github")?.trim()?.takeIf { it.isNotEmpty() }
            val license = obj.stringOrNull("license")?.trim()?.takeIf { it.isNotEmpty() }
            val api = obj.intOrNull("api")
            val profile = obj.stringOrNull("profile")?.trim()?.takeIf { it.isNotEmpty() }
            val experimental = obj.boolOrNull("experimental") ?: false
            val featured = obj.boolOrNull("featured") ?: false
            val dependencies = obj.idList("dependencies")
            val conflicts = (obj.idList("conflicts") + obj.idList("incompatible")).distinct()

            @Suppress("UNCHECKED_CAST")
            val latest = obj["latest"] as? Map<String, Any?>
            @Suppress("UNCHECKED_CAST")
            val latestZip = latest?.get("zip") as? Map<String, Any?>
            val downloadUrl = latestZip?.stringOrNull("url")?.trim()?.takeIf { it.isNotEmpty() }
                ?: obj.stringOrNull("downloadURL")?.trim()?.takeIf { it.isNotEmpty() }
                ?: obj.stringOrNull("download_url")?.trim()?.takeIf { it.isNotEmpty() }
            val downloadSize = latestZip?.longOrNull("size")
            val latestVersion = latest?.stringOrNull("version")?.trim()?.takeIf { it.isNotEmpty() }
                ?: latest?.stringOrNull("tag")?.trim()?.takeIf { it.isNotEmpty() }
            val publishedAt = latest?.stringOrNull("published_at")?.trim()?.takeIf { it.isNotEmpty() }

            @Suppress("UNCHECKED_CAST")
            val downloads = obj["downloads"] as? Map<String, Any?>
            val downloadsTotal = downloads?.intOrNull("total") ?: 0
            val downloadsRecent = downloads?.intOrNull("recent") ?: 0
            val thumbnailPath = obj.stringOrNull("thumbnail")?.trim()?.takeIf { it.isNotEmpty() }

            out.add(
                RecompModIndexEntry(
                    id = id,
                    folder = folder,
                    title = title,
                    author = author,
                    version = version,
                    summary = summary,
                    categories = categories,
                    games = games,
                    tags = tags,
                    repo = repo,
                    github = github,
                    license = license,
                    api = api,
                    profile = profile,
                    experimental = experimental,
                    featured = featured,
                    dependencies = dependencies,
                    conflicts = conflicts,
                    downloadUrl = downloadUrl,
                    downloadSize = downloadSize,
                    latestVersion = latestVersion,
                    publishedAt = publishedAt,
                    downloadsTotal = downloadsTotal,
                    downloadsRecent = downloadsRecent,
                    thumbnailPath = thumbnailPath,
                )
            )
        }
        return out
    }
}

/**
 * Lossless parser and updater for Gen1Recomp's `<storageRoot>/options.lua` (`return { ... }`).
 *
 * Reads and updates the 6 mod-management keys (`mods`, `modsByVersion`, `modsByVersionMigrated`,
 * `modOrder`, `modsGen2`, `safeMode`) while preserving every other top-level key, nested table,
 * array, and comment verbatim.
 */
object RecompOptionsLua {
    private val MANAGED_KEYS = listOf(
        "mods",
        "modsByVersion",
        "modsByVersionMigrated",
        "modOrder",
        "modsGen2",
        "safeMode",
    )
    private val MANAGED_KEY_SET = MANAGED_KEYS.toSet()

    private val LUA_IDENT = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    private val LUA_KEYWORDS = setOf(
        "and", "break", "do", "else", "elseif", "end", "false", "for", "function",
        "goto", "if", "in", "local", "nil", "not", "or", "repeat", "return",
        "then", "true", "until", "while",
    )

    /** Parses mod state from an `options.lua` file. Returns empty defaults on blank/malformed input. */
    fun parse(lua: String): RecompModState {
        if (lua.isBlank()) return RecompModState()
        val table = LuaTableParser.parseReturnTableOrNull(lua) ?: return RecompModState()

        val mods = LinkedHashMap<String, Boolean>()
        val modsTable = table.keyed["mods"] as? LuaVal.Table
        if (modsTable != null) {
            for ((k, v) in modsTable.keyed) {
                if (v is LuaVal.Bool) mods[k] = v.value
            }
        }

        val modsByVersion = LinkedHashMap<String, Map<String, Boolean>>()
        val mbvTable = table.keyed["modsByVersion"] as? LuaVal.Table
        if (mbvTable != null) {
            for ((versionId, v) in mbvTable.keyed) {
                val inner = v as? LuaVal.Table ?: continue
                val map = LinkedHashMap<String, Boolean>()
                for ((modId, mv) in inner.keyed) {
                    if (mv is LuaVal.Bool) map[modId] = mv.value
                }
                modsByVersion[versionId] = map
            }
        }

        val modsByVersionMigrated = (table.keyed["modsByVersionMigrated"] as? LuaVal.Bool)?.value ?: false

        val modOrder = mutableListOf<String>()
        val orderTable = table.keyed["modOrder"] as? LuaVal.Table
        if (orderTable != null) {
            val ordered = orderTable.asArrayStrings()
            for (id in ordered) {
                if (id.isNotBlank() && id !in modOrder) modOrder.add(id)
            }
        }

        val modsGen2 = LinkedHashMap<String, Set<String>>()
        val gen2Table = table.keyed["modsGen2"] as? LuaVal.Table
        if (gen2Table != null) {
            for ((modId, v) in gen2Table.keyed) {
                val inner = v as? LuaVal.Table ?: continue
                val versions = LinkedHashSet<String>()
                for ((verId, vv) in inner.keyed) {
                    if (vv is LuaVal.Bool && vv.value) versions.add(verId)
                }
                if (versions.isNotEmpty()) modsGen2[modId] = versions
            }
        }

        val safeMode = (table.keyed["safeMode"] as? LuaVal.Bool)?.value ?: false

        return RecompModState(
            mods = mods,
            modsByVersion = modsByVersion,
            modsByVersionMigrated = modsByVersionMigrated,
            modOrder = modOrder,
            modsGen2 = modsGen2,
            safeMode = safeMode,
        )
    }

    /** Serializes a standalone `options.lua` containing only [state]. */
    fun serialize(state: RecompModState): String = update(null, state)

    /**
     * Updates [existingLua] with [state], preserving every non-mod top-level key and table
     * verbatim. If [existingLua] is null, blank, or not a valid `return { ... }` Lua table,
     * produces a fresh formatted `return { ... }` table.
     */
    fun update(existingLua: String?, state: RecompModState): String {
        val managedRendered = linkedMapOf(
            "mods" to renderBoolMap(state.mods, indent = "  "),
            "modsByVersion" to renderNestedBoolMap(state.modsByVersion, indent = "  "),
            "modsByVersionMigrated" to if (state.modsByVersionMigrated) "true" else "false",
            "modOrder" to renderStringList(state.modOrder, indent = "  "),
            "modsGen2" to renderNestedSetMap(state.modsGen2, indent = "  "),
            "safeMode" to if (state.safeMode) "true" else "false",
        )

        val split = existingLua?.takeIf { it.isNotBlank() }?.let { LuaTableParser.splitTopLevelEntries(it) }
        if (split == null) {
            val sb = StringBuilder()
            sb.append("return {\n")
            for (key in MANAGED_KEYS) {
                sb.append("  ").append(key).append(" = ").append(managedRendered.getValue(key)).append(",\n")
            }
            sb.append("}\n")
            return sb.toString()
        }

        val seenManaged = HashSet<String>()
        val renderedEntries = mutableListOf<String>()

        for (entry in split.entries) {
            val key = entry.key
            if (key != null && key in MANAGED_KEY_SET) {
                if (seenManaged.add(key)) {
                    renderedEntries.add("  $key = ${managedRendered.getValue(key)},")
                }
            } else {
                val trimmed = entry.raw.trimEnd()
                if (trimmed.isNotEmpty()) {
                    val withComma = if (trimmed.endsWith(",") || trimmed.endsWith(";")) trimmed else "$trimmed,"
                    renderedEntries.add(withComma)
                }
            }
        }

        for (key in MANAGED_KEYS) {
            if (key !in seenManaged) {
                renderedEntries.add("  $key = ${managedRendered.getValue(key)},")
            }
        }

        val sb = StringBuilder()
        sb.append(split.prefix)
        sb.append("{\n")
        for (line in renderedEntries) {
            sb.append(line).append('\n')
        }
        if (split.trailingInner.isNotBlank()) {
            sb.append(split.trailingInner.trimEnd()).append('\n')
        }
        sb.append('}')
        sb.append(split.suffix)
        if (!sb.endsWith("\n")) sb.append('\n')
        return sb.toString()
    }

    private fun formatLuaKey(key: String): String =
        if (LUA_IDENT.matches(key) && key !in LUA_KEYWORDS) key else "[${quoteLuaString(key)}]"

    private fun quoteLuaString(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\u0000' -> sb.append("\\0")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun renderBoolMap(map: Map<String, Boolean>, indent: String): String {
        if (map.isEmpty()) return "{}"
        val innerIndent = "$indent  "
        val sb = StringBuilder("{\n")
        for (k in map.keys.sorted()) {
            val v = if (map.getValue(k)) "true" else "false"
            sb.append(innerIndent).append(formatLuaKey(k)).append(" = ").append(v).append(",\n")
        }
        sb.append(indent).append('}')
        return sb.toString()
    }

    private fun renderNestedBoolMap(map: Map<String, Map<String, Boolean>>, indent: String): String {
        if (map.isEmpty()) return "{}"
        val innerIndent = "$indent  "
        val sb = StringBuilder("{\n")
        for (k in map.keys.sorted()) {
            val sub = map.getValue(k)
            sb.append(innerIndent)
                .append(formatLuaKey(k))
                .append(" = ")
                .append(renderBoolMap(sub, innerIndent))
                .append(",\n")
        }
        sb.append(indent).append('}')
        return sb.toString()
    }

    private fun renderNestedSetMap(map: Map<String, Set<String>>, indent: String): String {
        val nonEmpty = map.filterValues { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) return "{}"
        val innerIndent = "$indent  "
        val sb = StringBuilder("{\n")
        for (k in nonEmpty.keys.sorted()) {
            val subMap = nonEmpty.getValue(k).associateWith { true }
            sb.append(innerIndent)
                .append(formatLuaKey(k))
                .append(" = ")
                .append(renderBoolMap(subMap, innerIndent))
                .append(",\n")
        }
        sb.append(indent).append('}')
        return sb.toString()
    }

    private fun renderStringList(list: List<String>, indent: String): String {
        if (list.isEmpty()) return "{}"
        val innerIndent = "$indent  "
        val sb = StringBuilder("{\n")
        for (item in list) {
            sb.append(innerIndent).append(quoteLuaString(item)).append(",\n")
        }
        sb.append(indent).append('}')
        return sb.toString()
    }
}

private fun gamesMatch(games: List<String>, game: RecompGame): Boolean {
    for (raw in games) {
        val token = raw.trim().lowercase()
        if (token.isEmpty()) continue
        if (token == "all" || token == game.id || token in game.tags) return true
        if (RecompCatalog.byId(token) == game) return true
    }
    return false
}

// ---------------------------------------------------------------------------
// Pure-KMP RFC 8259 JSON parser (zero JVM / org.json dependencies)
// ---------------------------------------------------------------------------

private object MinimalJson {
    fun parseOrNull(input: String): Any? = try {
        val p = Parser(input)
        val v = p.parseValue()
        p.skipWhitespace()
        if (!p.eof()) null else v
    } catch (_: Throwable) {
        null
    }

    @Suppress("UNCHECKED_CAST")
    fun parseObjectOrNull(input: String): Map<String, Any?>? = parseOrNull(input) as? Map<String, Any?>

    private class Parser(private val s: String) {
        private var pos = 0

        fun eof(): Boolean = pos >= s.length

        fun skipWhitespace() {
            while (pos < s.length) {
                when (s[pos]) {
                    ' ', '\t', '\r', '\n', '\uFEFF' -> pos++
                    else -> return
                }
            }
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (eof()) error("Unexpected EOF")
            return when (s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected char '${s[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!eof() && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (eof() || s[pos] != '"') error("Expected string key at $pos")
                val key = parseString()
                skipWhitespace()
                if (eof() || s[pos] != ':') error("Expected ':' at $pos")
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (eof()) error("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (!eof() && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (eof()) error("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) error("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) error("Truncated \\u escape")
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                sb.append(Char(hex.toInt(16)))
                            }
                            else -> error("Invalid escape \\$esc")
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) error("Unescaped control char")
                        sb.append(ch)
                    }
                }
            }
            error("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            if (eof()) error("Invalid number")
            if (s[pos] == '0') {
                pos++
            } else if (s[pos] in '1'..'9') {
                while (!eof() && s[pos] in '0'..'9') pos++
            } else {
                error("Invalid number at $pos")
            }
            var isFloat = false
            if (!eof() && s[pos] == '.') {
                isFloat = true
                pos++
                if (eof() || s[pos] !in '0'..'9') error("Invalid fraction")
                while (!eof() && s[pos] in '0'..'9') pos++
            }
            if (!eof() && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (!eof() && (s[pos] == '+' || s[pos] == '-')) pos++
                if (eof() || s[pos] !in '0'..'9') error("Invalid exponent")
                while (!eof() && s[pos] in '0'..'9') pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
        }

        private fun expect(literal: String) {
            if (!s.startsWith(literal, pos)) error("Expected $literal at $pos")
            pos += literal.length
        }
    }
}

private fun Map<String, Any?>.stringOrNull(key: String): String? = this[key] as? String

private fun Map<String, Any?>.boolOrNull(key: String): Boolean? = this[key] as? Boolean

private fun Map<String, Any?>.intOrNull(key: String): Int? = (this[key] as? Number)?.toInt()

private fun Map<String, Any?>.longOrNull(key: String): Long? = (this[key] as? Number)?.toLong()

private fun Map<String, Any?>.stringList(key: String): List<String> {
    val raw = this[key] as? List<*> ?: return emptyList()
    return raw.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
}

private fun Map<String, Any?>.stringOrList(key: String): List<String> = when (val v = this[key]) {
    is String -> v.trim().takeIf { it.isNotEmpty() }?.let(::listOf) ?: emptyList()
    is List<*> -> v.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
    else -> emptyList()
}

private fun Map<String, Any?>.idList(key: String): List<String> {
    val raw = this[key] as? List<*> ?: return emptyList()
    val out = ArrayList<String>(raw.size)
    for (item in raw) {
        when (item) {
            is String -> item.trim().takeIf { it.isNotEmpty() }?.let(out::add)
            is Map<*, *> -> (item["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let(out::add)
        }
    }
    return out
}

// ---------------------------------------------------------------------------
// Pure-KMP Lua table parser + lossless top-level entry splitter for options.lua
// ---------------------------------------------------------------------------

private sealed class LuaVal {
    data class Str(val value: String) : LuaVal()
    data class Bool(val value: Boolean) : LuaVal()
    data class Num(val value: Double) : LuaVal()
    data object Nil : LuaVal()
    data class Table(
        val keyed: Map<String, LuaVal>,
        val indexed: Map<Int, LuaVal>,
        val positional: List<LuaVal>,
    ) : LuaVal() {
        fun asArrayStrings(): List<String> {
            val out = mutableListOf<String>()
            for (v in positional) {
                if (v is Str) out.add(v.value)
            }
            if (indexed.isNotEmpty()) {
                for (k in indexed.keys.sorted()) {
                    val v = indexed[k]
                    if (v is Str) out.add(v.value)
                }
            }
            return out
        }
    }
}

private data class LuaTopEntry(val key: String?, val raw: String)

private data class LuaTopSplit(
    val prefix: String,
    val entries: List<LuaTopEntry>,
    val trailingInner: String,
    val suffix: String,
)

private object LuaTableParser {
    fun parseReturnTableOrNull(lua: String): LuaVal.Table? = try {
        val scanner = Scanner(lua)
        scanner.skipWsAndComments()
        if (!scanner.consumeKeyword("return")) null
        else {
            scanner.skipWsAndComments()
            if (scanner.peek() != '{') null else scanner.parseTable()
        }
    } catch (_: Throwable) {
        null
    }

    fun splitTopLevelEntries(lua: String): LuaTopSplit? = try {
        val scanner = Scanner(lua)
        scanner.skipWsAndComments()
        if (!scanner.consumeKeyword("return")) null
        else {
            scanner.skipWsAndComments()
            val openBrace = scanner.pos
            if (scanner.peek() != '{') null
            else {
                val prefix = lua.substring(0, openBrace)
                scanner.pos++ // skip '{'

                val entries = mutableListOf<LuaTopEntry>()
                var result: LuaTopSplit? = null
                while (true) {
                    val rawStart = scanner.pos
                    scanner.skipWsAndComments()
                    if (scanner.eof()) break
                    if (scanner.peek() == '}') {
                        val closeBrace = scanner.pos
                        val trailingInner = lua.substring(rawStart, closeBrace)
                        val suffix = lua.substring(closeBrace + 1)
                        result = LuaTopSplit(prefix, entries, trailingInner, suffix)
                        break
                    }

                    val entryKey = scanner.tryParseEntryKeyAndEquals()
                    scanner.skipValue()
                    val valueEnd = scanner.pos
                    scanner.skipWsAndComments()
                    if (!scanner.eof() && (scanner.peek() == ',' || scanner.peek() == ';')) {
                        scanner.pos++
                    }
                    val raw = lua.substring(rawStart, valueEnd).trimStart('\r', '\n')
                    entries.add(LuaTopEntry(entryKey, raw))
                }
                result
            }
        }
    } catch (_: Throwable) {
        null
    }

    private class Scanner(private val s: String) {
        var pos = 0

        fun eof(): Boolean = pos >= s.length
        fun peek(offset: Int = 0): Char = if (pos + offset < s.length) s[pos + offset] else '\u0000'

        fun skipWsAndComments() {
            while (!eof()) {
                val c = s[pos]
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\uFEFF') {
                    pos++
                    continue
                }
                if (c == '-' && peek(1) == '-') {
                    pos += 2
                    val longEq = matchLongBracketOpen()
                    if (longEq >= 0) {
                        skipLongBracket(longEq)
                    } else {
                        while (!eof() && s[pos] != '\n') pos++
                    }
                    continue
                }
                break
            }
        }

        fun consumeKeyword(kw: String): Boolean {
            if (!s.startsWith(kw, pos)) return false
            val after = pos + kw.length
            if (after < s.length && isIdentPart(s[after])) return false
            pos = after
            return true
        }

        private fun isIdentStart(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z' || c == '_'
        private fun isIdentPart(c: Char): Boolean = isIdentStart(c) || c in '0'..'9'

        private fun matchLongBracketOpen(): Int {
            if (eof() || s[pos] != '[') return -1
            var i = pos + 1
            while (i < s.length && s[i] == '=') i++
            return if (i < s.length && s[i] == '[') i - (pos + 1) else -1
        }

        private fun skipLongBracket(eqCount: Int): String {
            pos += 2 + eqCount // '[' + '='*eqCount + '['
            if (!eof() && s[pos] == '\n') pos++
            else if (!eof() && s[pos] == '\r') {
                pos++
                if (!eof() && s[pos] == '\n') pos++
            }
            val start = pos
            val closing = "]" + "=".repeat(eqCount) + "]"
            val end = s.indexOf(closing, pos)
            if (end < 0) error("Unterminated long bracket")
            val content = s.substring(start, end)
            pos = end + closing.length
            return content
        }

        fun parseQuotedString(): String {
            val quote = s[pos++]
            val sb = StringBuilder()
            while (!eof()) {
                val ch = s[pos++]
                if (ch == quote) return sb.toString()
                if (ch == '\\') {
                    if (eof()) error("Unterminated Lua string escape")
                    when (val esc = s[pos++]) {
                        'a' -> sb.append('\u0007')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'v' -> sb.append('\u000B')
                        '\\' -> sb.append('\\')
                        '"' -> sb.append('"')
                        '\'' -> sb.append('\'')
                        '\n' -> sb.append('\n')
                        '\r' -> {
                            if (!eof() && s[pos] == '\n') pos++
                            sb.append('\n')
                        }
                        'x' -> {
                            if (pos + 2 > s.length) error("Truncated \\x escape")
                            sb.append(Char(s.substring(pos, pos + 2).toInt(16)))
                            pos += 2
                        }
                        in '0'..'9' -> {
                            var code = esc - '0'
                            var digits = 1
                            while (digits < 3 && !eof() && s[pos] in '0'..'9') {
                                code = code * 10 + (s[pos++] - '0')
                                digits++
                            }
                            sb.append(Char(code))
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            error("Unterminated Lua string")
        }

        private fun parseIdent(): String {
            val start = pos
            while (!eof() && isIdentPart(s[pos])) pos++
            return s.substring(start, pos)
        }

        fun tryParseEntryKeyAndEquals(): String? {
            val save = pos
            skipWsAndComments()
            if (eof()) { pos = save; return null }
            if (s[pos] == '[' && matchLongBracketOpen() < 0) {
                pos++ // '['
                skipWsAndComments()
                val keyVal = parseValue()
                skipWsAndComments()
                if (!eof() && s[pos] == ']') {
                    pos++
                    skipWsAndComments()
                    if (!eof() && s[pos] == '=') {
                        pos++
                        skipWsAndComments()
                        return (keyVal as? LuaVal.Str)?.value
                    }
                }
                pos = save
                return null
            }
            if (isIdentStart(s[pos])) {
                val ident = parseIdent()
                skipWsAndComments()
                if (!eof() && s[pos] == '=' && peek(1) != '=') {
                    pos++
                    skipWsAndComments()
                    return ident
                }
            }
            pos = save
            return null
        }

        fun parseValue(): LuaVal {
            skipWsAndComments()
            if (eof()) error("Unexpected EOF in Lua value")
            val c = s[pos]
            if (c == '{') return parseTable()
            if (c == '"' || c == '\'') return LuaVal.Str(parseQuotedString())
            val longEq = matchLongBracketOpen()
            if (longEq >= 0) return LuaVal.Str(skipLongBracket(longEq))
            if (consumeKeyword("true")) return LuaVal.Bool(true)
            if (consumeKeyword("false")) return LuaVal.Bool(false)
            if (consumeKeyword("nil")) return LuaVal.Nil
            if (c == '-' || c == '+' || c in '0'..'9' || (c == '.' && peek(1) in '0'..'9')) {
                return LuaVal.Num(parseNumber())
            }
            // Fallback for unknown expressions (e.g. inf, -0/0, identifiers): skip token cleanly
            val start = pos
            while (!eof()) {
                val ch = s[pos]
                if (ch == ',' || ch == ';' || ch == '}' || ch == ']') break
                pos++
            }
            return LuaVal.Str(s.substring(start, pos).trim())
        }

        fun skipValue() {
            skipWsAndComments()
            if (eof()) error("Unexpected EOF skipping Lua value")
            val c = s[pos]
            if (c == '{') {
                skipTable()
                return
            }
            if (c == '"' || c == '\'') {
                parseQuotedString()
                return
            }
            val longEq = matchLongBracketOpen()
            if (longEq >= 0) {
                skipLongBracket(longEq)
                return
            }
            // Generic expression (numbers, booleans, nil, arithmetic like 1/0, identifiers)
            while (!eof()) {
                val ch = s[pos]
                if (ch == ',' || ch == ';' || ch == '}') return
                if (ch == '{') { skipTable(); continue }
                if (ch == '"' || ch == '\'') { parseQuotedString(); continue }
                if (ch == '-' && peek(1) == '-') { skipWsAndComments(); continue }
                val eq = matchLongBracketOpen()
                if (eq >= 0) { skipLongBracket(eq); continue }
                pos++
            }
        }

        private fun skipTable() {
            pos++ // '{'
            var depth = 1
            while (!eof() && depth > 0) {
                skipWsAndComments()
                if (eof()) error("Unterminated Lua table")
                val c = s[pos]
                when {
                    c == '{' -> { depth++; pos++ }
                    c == '}' -> { depth--; pos++ }
                    c == '"' || c == '\'' -> parseQuotedString()
                    matchLongBracketOpen() >= 0 -> skipLongBracket(matchLongBracketOpen())
                    else -> pos++
                }
            }
        }

        fun parseTable(): LuaVal.Table {
            pos++ // '{'
            val keyed = LinkedHashMap<String, LuaVal>()
            val indexed = LinkedHashMap<Int, LuaVal>()
            val positional = mutableListOf<LuaVal>()
            while (true) {
                skipWsAndComments()
                if (eof()) error("Unterminated Lua table")
                if (s[pos] == '}') {
                    pos++
                    return LuaVal.Table(keyed, indexed, positional)
                }
                val save = pos
                var handled = false
                if (s[pos] == '[' && matchLongBracketOpen() < 0) {
                    pos++ // '['
                    skipWsAndComments()
                    val k = parseValue()
                    skipWsAndComments()
                    if (!eof() && s[pos] == ']') {
                        pos++
                        skipWsAndComments()
                        if (!eof() && s[pos] == '=') {
                            pos++
                            val v = parseValue()
                            when (k) {
                                is LuaVal.Str -> keyed[k.value] = v
                                is LuaVal.Num -> indexed[k.value.toInt()] = v
                                else -> {}
                            }
                            handled = true
                        }
                    }
                    if (!handled) pos = save
                } else if (isIdentStart(s[pos])) {
                    val ident = parseIdent()
                    skipWsAndComments()
                    if (!eof() && s[pos] == '=' && peek(1) != '=') {
                        pos++
                        val v = parseValue()
                        keyed[ident] = v
                        handled = true
                    } else {
                        pos = save
                    }
                }
                if (!handled) {
                    positional.add(parseValue())
                }
                skipWsAndComments()
                if (!eof() && (s[pos] == ',' || s[pos] == ';')) {
                    pos++
                }
            }
        }

        private fun parseNumber(): Double {
            val start = pos
            if (s[pos] == '-' || s[pos] == '+') pos++
            if (!eof() && s[pos] == '0' && (peek(1) == 'x' || peek(1) == 'X')) {
                pos += 2
                while (!eof() && (s[pos] in '0'..'9' || s[pos] in 'a'..'f' || s[pos] in 'A'..'F')) pos++
                return s.substring(start, pos).removePrefix("+").let { tok ->
                    val neg = tok.startsWith("-")
                    val hex = tok.removePrefix("-").removePrefix("0x").removePrefix("0X")
                    val v = hex.toLongOrNull(16)?.toDouble() ?: 0.0
                    if (neg) -v else v
                }
            }
            while (!eof() && s[pos] in '0'..'9') pos++
            if (!eof() && s[pos] == '.') {
                pos++
                while (!eof() && s[pos] in '0'..'9') pos++
            }
            if (!eof() && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (!eof() && (s[pos] == '+' || s[pos] == '-')) pos++
                while (!eof() && s[pos] in '0'..'9') pos++
            }
            return s.substring(start, pos).toDoubleOrNull() ?: 0.0
        }
    }
}
