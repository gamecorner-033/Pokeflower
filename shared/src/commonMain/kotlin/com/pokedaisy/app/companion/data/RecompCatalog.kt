package com.pokedaisy.app.companion.data

import com.pokedaisy.app.companion.i18n.tk

/** Generation bucket for Gen1Recomp-supported vanilla games. */
enum class RecompGeneration(val number: Int, val label: String) {
    GEN1(1, "GEN 1"),
    GEN2(2, "GEN 2"),
    GEN3(3, "GEN 3"),
}

/**
 * All 11 vanilla US English Gen 1–3 games supported by Gen1Recomp (`src/core/GameVersion.lua`),
 * with exact byte sizes and all 18 accepted lowercase SHA-1 hashes.
 *
 * ROM hacks, trimmed/patched copies, and non-US regional dumps are strictly excluded and must
 * always route to the standard emulator.
 */
enum class RecompGame(
    val id: String,
    val displayName: String,
    val generation: RecompGeneration,
    val expectedBytes: Long,
    val sha1s: Set<String>,
    val tags: Set<String>,
) {
    RED(
        id = "red",
        displayName = "Pokémon Red",
        generation = RecompGeneration.GEN1,
        expectedBytes = 1_048_576L,
        sha1s = setOf("ea9bcae617fdf159b045185467ae58b2e4a48b9a"),
        tags = setOf("gen1"),
    ),
    BLUE(
        id = "blue",
        displayName = "Pokémon Blue",
        generation = RecompGeneration.GEN1,
        expectedBytes = 1_048_576L,
        sha1s = setOf("d7037c83e1ae5b39bde3c30787637ba1d4c48ce2"),
        tags = setOf("gen1"),
    ),
    YELLOW(
        id = "yellow",
        displayName = "Pokémon Yellow",
        generation = RecompGeneration.GEN1,
        expectedBytes = 1_048_576L,
        sha1s = setOf("cc7d03262ebfaf2f06772c1a480c7d9d5f4a38e1"),
        tags = setOf("gen1"),
    ),
    GOLD(
        id = "gold",
        displayName = "Pokémon Gold",
        generation = RecompGeneration.GEN2,
        expectedBytes = 2_097_152L,
        sha1s = setOf("d8b8a3600a465308c9953dfa04f0081c05bdcb94"),
        tags = setOf("gen2"),
    ),
    SILVER(
        id = "silver",
        displayName = "Pokémon Silver",
        generation = RecompGeneration.GEN2,
        expectedBytes = 2_097_152L,
        sha1s = setOf("49b163f7e57702bc939d642a18f591de55d92dae"),
        tags = setOf("gen2"),
    ),
    CRYSTAL(
        id = "crystal",
        displayName = "Pokémon Crystal",
        generation = RecompGeneration.GEN2,
        expectedBytes = 2_097_152L,
        sha1s = setOf(
            "f4cd194bdee0d04ca4eac29e09b8e4e9d818c133", // 1.0
            "f2f52230b536214ef7c9924f483392993e226cfb", // 1.1
        ),
        tags = setOf("gen2"),
    ),
    FIRERED(
        id = "firered",
        displayName = "Pokémon FireRed",
        generation = RecompGeneration.GEN3,
        expectedBytes = 16_777_216L,
        sha1s = setOf(
            "41cb23d8dccc8ebd7c649cd8fbb58eeace6e2fdc", // 1.0
            "dd5945db9b930750cb39d00c84da8571feebf417", // 1.1
        ),
        tags = setOf("gen3", "frlg"),
    ),
    LEAFGREEN(
        id = "leafgreen",
        displayName = "Pokémon LeafGreen",
        generation = RecompGeneration.GEN3,
        expectedBytes = 16_777_216L,
        sha1s = setOf(
            "574fa542ffebb14be69902d1d36f1ec0a4afd71e", // 1.0
            "7862c67bdecbe21d1d69ce082ce34327e1c6ed5e", // 1.1
        ),
        tags = setOf("gen3", "frlg"),
    ),
    RUBY(
        id = "ruby",
        displayName = "Pokémon Ruby",
        generation = RecompGeneration.GEN3,
        expectedBytes = 16_777_216L,
        sha1s = setOf(
            "f28b6ffc97847e94a6c21a63cacf633ee5c8df1e", // 1.0
            "610b96a9c9a7d03d2bafb655e7560ccff1a6d894", // 1.1
            "5b64eacf892920518db4ec664e62a086dd5f5bc8", // 1.2
        ),
        tags = setOf("gen3", "rse"),
    ),
    SAPPHIRE(
        id = "sapphire",
        displayName = "Pokémon Sapphire",
        generation = RecompGeneration.GEN3,
        expectedBytes = 16_777_216L,
        sha1s = setOf(
            "3ccbbd45f8553c36463f13b938e833f652b793e4", // 1.0
            "4722efb8cd45772ca32555b98fd3b9719f8e60a9", // 1.1
            "89b45fb172e6b55d51fc0e61989775187f6fe63c", // 1.2
        ),
        tags = setOf("gen3", "rse"),
    ),
    EMERALD(
        id = "emerald",
        displayName = "Pokémon Emerald",
        generation = RecompGeneration.GEN3,
        expectedBytes = 16_777_216L,
        sha1s = setOf("f3ae088181bf583e55daf962a92bb46f4f1d07b7"), // 1.0
        tags = setOf("gen3", "rse"),
    ),
}

/** User-configurable engine preference for eligible vanilla Gen 1–3 games. */
enum class Gen13Engine(val id: Int, val key: String, val label: String) {
    AUTO(0, "auto", tk("AUTO")),
    RECOMP(1, "recomp", tk("RECOMP")),
    EMULATOR(2, "emulator", tk("EMULATOR")),
    ;

    companion object {
        fun of(id: Int): Gen13Engine = entries.firstOrNull { it.id == id } ?: AUTO

        fun ofKey(key: String?): Gen13Engine? {
            val normalized = key?.trim()?.lowercase() ?: return null
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.key == normalized || it.label.lowercase() == normalized }
        }
    }
}

/** Concrete runtime target chosen for launching a ROM. */
enum class ResolvedEngine {
    RECOMP,
    EMULATOR,
}

/** Catalog, constants, eligibility lookup, engine resolution, and launch URIs for Gen1Recomp. */
object RecompCatalog {
    const val UPSTREAM_REPO = "bryanthaboi/gen1recomp"
    const val UPSTREAM_URL = "https://github.com/bryanthaboi/gen1recomp"
    const val UPSTREAM_RELEASES_API = "https://api.github.com/repos/bryanthaboi/gen1recomp/releases/latest"
    const val UPSTREAM_RELEASES_PAGE = "https://github.com/bryanthaboi/gen1recomp/releases"
    const val MOD_INDEX_URL = "https://bryanthaboi.github.io/gen1recomp-mod-index/data/index.json"
    const val MOD_INDEX_FALLBACK_URL = "https://raw.githubusercontent.com/bryanthaboi/gen1recomp-mod-index/main/site/data/index.json"
    const val ANDROID_PACKAGE = "com.theboisclub.pokemonred"
    const val LAUNCH_SCHEME = "gen1recomp++"
    const val ATTRIBUTION =
        "Based on the Pokemon Gen 1 Recompilation Project by BOIS CLUB GAMES, LLC (https://github.com/bryanthaboi/gen1recomp)"

    private val sha1Index: Map<String, RecompGame> = buildMap {
        for (game in RecompGame.entries) {
            for (hash in game.sha1s) {
                put(hash, game)
            }
        }
    }

    private val idAndAliasIndex: Map<String, RecompGame> = mapOf(
        "red" to RecompGame.RED,
        "r" to RecompGame.RED,
        "blue" to RecompGame.BLUE,
        "b" to RecompGame.BLUE,
        "yellow" to RecompGame.YELLOW,
        "y" to RecompGame.YELLOW,
        "gold" to RecompGame.GOLD,
        "g" to RecompGame.GOLD,
        "silver" to RecompGame.SILVER,
        "s" to RecompGame.SILVER,
        "crystal" to RecompGame.CRYSTAL,
        "c" to RecompGame.CRYSTAL,
        "firered" to RecompGame.FIRERED,
        "fr" to RecompGame.FIRERED,
        "leafgreen" to RecompGame.LEAFGREEN,
        "lg" to RecompGame.LEAFGREEN,
        "ruby" to RecompGame.RUBY,
        "ru" to RecompGame.RUBY,
        "sapphire" to RecompGame.SAPPHIRE,
        "sa" to RecompGame.SAPPHIRE,
        "emerald" to RecompGame.EMERALD,
        "em" to RecompGame.EMERALD,
    )

    /** Matches an exact vanilla US Gen 1–3 SHA-1 hash (case-insensitive, trims whitespace). */
    fun matchSha1(sha1: String?): RecompGame? {
        val normalized = sha1?.trim()?.lowercase() ?: return null
        if (normalized.length != 40) return null
        return sha1Index[normalized]
    }

    /** Matches by SHA-1 and (when provided) verifies exact expected byte length. */
    fun matchRom(sha1: String?, byteSize: Long?): RecompGame? {
        val game = matchSha1(sha1) ?: return null
        if (byteSize != null && byteSize != game.expectedBytes) return null
        return game
    }

    /** Looks up a [RecompGame] by canonical id (`red`..`emerald`) or short alias (`r`..`em`). */
    fun byId(id: String?): RecompGame? {
        val normalized = id?.trim()?.lowercase() ?: return null
        if (normalized.isEmpty()) return null
        return idAndAliasIndex[normalized]
    }

    /**
     * Resolves which engine should run a ROM.
     * - Non-eligible ROMs (`game == null`, including ROM hacks, non-US, DS/3DS/Wii) always use [ResolvedEngine.EMULATOR].
     * - Per-game [gameOverride] overrides [globalMode] when non-null.
     * - [Gen13Engine.RECOMP] always resolves to [ResolvedEngine.RECOMP] (caller prompts install if `!runtimeInstalled`).
     * - [Gen13Engine.AUTO] uses [ResolvedEngine.RECOMP] when [runtimeInstalled] is true, else [ResolvedEngine.EMULATOR].
     */
    fun resolveEngine(
        game: RecompGame?,
        globalMode: Gen13Engine,
        gameOverride: Gen13Engine?,
        runtimeInstalled: Boolean,
    ): ResolvedEngine {
        if (game == null) return ResolvedEngine.EMULATOR
        return when (gameOverride ?: globalMode) {
            Gen13Engine.EMULATOR -> ResolvedEngine.EMULATOR
            Gen13Engine.RECOMP -> ResolvedEngine.RECOMP
            Gen13Engine.AUTO -> if (runtimeInstalled) ResolvedEngine.RECOMP else ResolvedEngine.EMULATOR
        }
    }

    /** Builds the `gen1recomp++://launch?game=...` deep-link URI (with optional `&slot=<N>`). */
    fun launchUri(gameId: String, slot: Int? = null): String {
        val id = gameId.trim()
        return if (slot != null) {
            "$LAUNCH_SCHEME://launch?game=$id&slot=$slot"
        } else {
            "$LAUNCH_SCHEME://launch?game=$id"
        }
    }

    /** Convenience overload taking a [RecompGame]. */
    fun launchUri(game: RecompGame, slot: Int? = null): String = launchUri(game.id, slot)
}
