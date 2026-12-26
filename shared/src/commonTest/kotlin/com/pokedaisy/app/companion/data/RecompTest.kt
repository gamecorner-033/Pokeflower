package com.pokedaisy.app.companion.data

import kotlin.test.*

class RecompTest {
    @Test fun catalogContainsAll11GamesAnd18ExactSha1Hashes() {
        assertEquals(11, RecompGame.entries.size)
        val allHashes = RecompGame.entries.flatMap { it.sha1s }
        assertEquals(18, allHashes.size)
        assertEquals(18, allHashes.toSet().size)
        for (h in allHashes) {
            assertEquals(40, h.length)
            assertEquals(h.lowercase(), h)
        }

        // Exact byte sizes per generation
        assertEquals(1_048_576L, RecompGame.RED.expectedBytes)
        assertEquals(1_048_576L, RecompGame.BLUE.expectedBytes)
        assertEquals(1_048_576L, RecompGame.YELLOW.expectedBytes)
        assertEquals(2_097_152L, RecompGame.GOLD.expectedBytes)
        assertEquals(2_097_152L, RecompGame.SILVER.expectedBytes)
        assertEquals(2_097_152L, RecompGame.CRYSTAL.expectedBytes)
        assertEquals(16_777_216L, RecompGame.FIRERED.expectedBytes)
        assertEquals(16_777_216L, RecompGame.LEAFGREEN.expectedBytes)
        assertEquals(16_777_216L, RecompGame.RUBY.expectedBytes)
        assertEquals(16_777_216L, RecompGame.SAPPHIRE.expectedBytes)
        assertEquals(16_777_216L, RecompGame.EMERALD.expectedBytes)

        // Spot-check every game's SHA-1 matching (including case-insensitivity & trimming)
        assertEquals(RecompGame.RED, RecompCatalog.matchSha1("  EA9BCAE617FDF159B045185467AE58B2E4A48B9A \n"))
        assertEquals(RecompGame.BLUE, RecompCatalog.matchSha1("d7037c83e1ae5b39bde3c30787637ba1d4c48ce2"))
        assertEquals(RecompGame.YELLOW, RecompCatalog.matchSha1("cc7d03262ebfaf2f06772c1a480c7d9d5f4a38e1"))
        assertEquals(RecompGame.GOLD, RecompCatalog.matchSha1("d8b8a3600a465308c9953dfa04f0081c05bdcb94"))
        assertEquals(RecompGame.SILVER, RecompCatalog.matchSha1("49b163f7e57702bc939d642a18f591de55d92dae"))
        assertEquals(RecompGame.CRYSTAL, RecompCatalog.matchSha1("f4cd194bdee0d04ca4eac29e09b8e4e9d818c133"))
        assertEquals(RecompGame.CRYSTAL, RecompCatalog.matchSha1("f2f52230b536214ef7c9924f483392993e226cfb"))
        assertEquals(RecompGame.FIRERED, RecompCatalog.matchSha1("41cb23d8dccc8ebd7c649cd8fbb58eeace6e2fdc"))
        assertEquals(RecompGame.FIRERED, RecompCatalog.matchSha1("dd5945db9b930750cb39d00c84da8571feebf417"))
        assertEquals(RecompGame.LEAFGREEN, RecompCatalog.matchSha1("574fa542ffebb14be69902d1d36f1ec0a4afd71e"))
        assertEquals(RecompGame.LEAFGREEN, RecompCatalog.matchSha1("7862c67bdecbe21d1d69ce082ce34327e1c6ed5e"))
        assertEquals(RecompGame.RUBY, RecompCatalog.matchSha1("f28b6ffc97847e94a6c21a63cacf633ee5c8df1e"))
        assertEquals(RecompGame.RUBY, RecompCatalog.matchSha1("610b96a9c9a7d03d2bafb655e7560ccff1a6d894"))
        assertEquals(RecompGame.RUBY, RecompCatalog.matchSha1("5b64eacf892920518db4ec664e62a086dd5f5bc8"))
        assertEquals(RecompGame.SAPPHIRE, RecompCatalog.matchSha1("3ccbbd45f8553c36463f13b938e833f652b793e4"))
        assertEquals(RecompGame.SAPPHIRE, RecompCatalog.matchSha1("4722efb8cd45772ca32555b98fd3b9719f8e60a9"))
        assertEquals(RecompGame.SAPPHIRE, RecompCatalog.matchSha1("89b45fb172e6b55d51fc0e61989775187f6fe63c"))
        assertEquals(RecompGame.EMERALD, RecompCatalog.matchSha1("f3ae088181bf583e55daf962a92bb46f4f1d07b7"))

        // Rejects hacks, non-US, null, blank, wrong length, wrong byte size
        assertNull(RecompCatalog.matchSha1(null))
        assertNull(RecompCatalog.matchSha1(""))
        assertNull(RecompCatalog.matchSha1("0000000000000000000000000000000000000000"))
        assertNull(RecompCatalog.matchSha1("ea9bcae617fdf159"))
        assertEquals(RecompGame.EMERALD, RecompCatalog.matchRom("f3ae088181bf583e55daf962a92bb46f4f1d07b7", 16_777_216L))
        assertNull(RecompCatalog.matchRom("f3ae088181bf583e55daf962a92bb46f4f1d07b7", 33_554_432L))
    }

    @Test fun byIdSupportsCanonicalIdsAndAllShortAliases() {
        val pairs = listOf(
            "red" to RecompGame.RED, "r" to RecompGame.RED,
            "blue" to RecompGame.BLUE, "b" to RecompGame.BLUE,
            "yellow" to RecompGame.YELLOW, "y" to RecompGame.YELLOW,
            "gold" to RecompGame.GOLD, "g" to RecompGame.GOLD,
            "silver" to RecompGame.SILVER, "s" to RecompGame.SILVER,
            "crystal" to RecompGame.CRYSTAL, "c" to RecompGame.CRYSTAL,
            "firered" to RecompGame.FIRERED, "fr" to RecompGame.FIRERED,
            "leafgreen" to RecompGame.LEAFGREEN, "lg" to RecompGame.LEAFGREEN,
            "ruby" to RecompGame.RUBY, "ru" to RecompGame.RUBY,
            "sapphire" to RecompGame.SAPPHIRE, "sa" to RecompGame.SAPPHIRE,
            "emerald" to RecompGame.EMERALD, "em" to RecompGame.EMERALD,
        )
        for ((token, expected) in pairs) {
            assertEquals(expected, RecompCatalog.byId(token))
            assertEquals(expected, RecompCatalog.byId("  ${token.uppercase()} "))
        }
        assertNull(RecompCatalog.byId(null))
        assertNull(RecompCatalog.byId(""))
        assertNull(RecompCatalog.byId("heartgold"))
    }

    @Test fun engineLookupAndResolutionFollowExactRules() {
        assertEquals(Gen13Engine.AUTO, Gen13Engine.of(0))
        assertEquals(Gen13Engine.RECOMP, Gen13Engine.of(1))
        assertEquals(Gen13Engine.EMULATOR, Gen13Engine.of(2))
        assertEquals(Gen13Engine.AUTO, Gen13Engine.of(99))

        assertEquals(Gen13Engine.AUTO, Gen13Engine.ofKey("auto"))
        assertEquals(Gen13Engine.RECOMP, Gen13Engine.ofKey(" RECOMP "))
        assertEquals(Gen13Engine.EMULATOR, Gen13Engine.ofKey("Emulator"))
        assertNull(Gen13Engine.ofKey(null))
        assertNull(Gen13Engine.ofKey("unknown"))

        // Non-eligible ROM always resolves to EMULATOR regardless of settings
        assertEquals(ResolvedEngine.EMULATOR, RecompCatalog.resolveEngine(null, Gen13Engine.RECOMP, Gen13Engine.RECOMP, true))

        // Global AUTO follows runtimeInstalled
        assertEquals(ResolvedEngine.RECOMP, RecompCatalog.resolveEngine(RecompGame.RED, Gen13Engine.AUTO, null, true))
        assertEquals(ResolvedEngine.EMULATOR, RecompCatalog.resolveEngine(RecompGame.RED, Gen13Engine.AUTO, null, false))

        // Global RECOMP resolves RECOMP even if not installed (caller prompts install)
        assertEquals(ResolvedEngine.RECOMP, RecompCatalog.resolveEngine(RecompGame.EMERALD, Gen13Engine.RECOMP, null, false))

        // Global EMULATOR resolves EMULATOR
        assertEquals(ResolvedEngine.EMULATOR, RecompCatalog.resolveEngine(RecompGame.CRYSTAL, Gen13Engine.EMULATOR, null, true))

        // Per-game override wins over global
        assertEquals(ResolvedEngine.EMULATOR, RecompCatalog.resolveEngine(RecompGame.RED, Gen13Engine.RECOMP, Gen13Engine.EMULATOR, true))
        assertEquals(ResolvedEngine.RECOMP, RecompCatalog.resolveEngine(RecompGame.RED, Gen13Engine.EMULATOR, Gen13Engine.RECOMP, false))
        assertEquals(ResolvedEngine.EMULATOR, RecompCatalog.resolveEngine(RecompGame.RED, Gen13Engine.RECOMP, Gen13Engine.AUTO, false))
        assertEquals(ResolvedEngine.RECOMP, RecompCatalog.resolveEngine(RecompGame.RED, Gen13Engine.EMULATOR, Gen13Engine.AUTO, true))
    }

    @Test fun launchUriAndConstantsMatchUpstreamSpec() {
        assertEquals("gen1recomp++://launch?game=red", RecompCatalog.launchUri("red"))
        assertEquals("gen1recomp++://launch?game=emerald&slot=2", RecompCatalog.launchUri("emerald", 2))
        assertEquals("gen1recomp++://launch?game=firered&slot=1", RecompCatalog.launchUri(RecompGame.FIRERED, 1))
        assertEquals("com.theboisclub.pokemonred", RecompCatalog.ANDROID_PACKAGE)
        assertEquals("bryanthaboi/gen1recomp", RecompCatalog.UPSTREAM_REPO)
        assertTrue(RecompCatalog.ATTRIBUTION.contains("BOIS CLUB GAMES, LLC"))
        assertTrue(RecompCatalog.ATTRIBUTION.contains(RecompCatalog.UPSTREAM_URL))
    }

    @Test fun parseManifestAndGameCompatibilityRules() {
        val json = """
            {
              "id": "battle_info_hud",
              "name": "Battle Info HUD",
              "version": "1.2.3",
              "entry": "main.lua",
              "api": 3,
              "profile": "content",
              "category": "UI",
              "games": ["gen1", "frlg"],
              "priority": -10,
              "dependencies": ["core_lib"],
              "optional_dependencies": ["theme_pack"],
              "conflicts": ["old_hud"],
              "incompatible": ["mini_hud", "old_hud"],
              "experimental": true,
              "github": "owner/battle_info_hud",
              "summary": "Shows move effectiveness & stats\nin battle.",
              "author": "Tester"
            }
        """.trimIndent()

        val m = assertNotNull(RecompMods.parseManifest(json, "battle_info_hud"))
        assertEquals("battle_info_hud", m.id)
        assertEquals("Battle Info HUD", m.name)
        assertEquals("1.2.3", m.version)
        assertEquals("main.lua", m.entry)
        assertEquals(3, m.api)
        assertEquals("content", m.profile)
        assertEquals("UI", m.category)
        assertEquals(listOf("gen1", "frlg"), m.games)
        assertEquals(-10, m.priority)
        assertEquals(listOf("core_lib"), m.dependencies)
        assertEquals(listOf("theme_pack"), m.optionalDependencies)
        assertEquals(listOf("old_hud", "mini_hud"), m.conflicts)
        assertTrue(m.experimental)
        assertEquals("owner/battle_info_hud", m.github)
        assertEquals("Shows move effectiveness & stats\nin battle.", m.summary)
        assertEquals("Tester", m.author)

        // Game compatibility
        assertTrue(m.supportsGame(RecompGame.RED))
        assertTrue(m.supportsGame(RecompGame.YELLOW))
        assertFalse(m.supportsGame(RecompGame.GOLD))
        assertTrue(m.supportsGame(RecompGame.FIRERED))
        assertTrue(m.supportsGame(RecompGame.LEAFGREEN))
        assertFalse(m.supportsGame(RecompGame.EMERALD))

        // Empty games = Gen 1 only unless gen2compat = true
        val gen1Default = RecompMods.parseManifest("""{"id":"g1","name":"G1","version":"1.0.0","entry":"main.lua"}""", "g1")!!
        assertTrue(gen1Default.supportsGame(RecompGame.BLUE))
        assertFalse(gen1Default.supportsGame(RecompGame.CRYSTAL))
        assertFalse(gen1Default.supportsGame(RecompGame.RUBY))

        val gen2Flag = RecompMods.parseManifest("""{"id":"g2","name":"G2","version":"1.0.0","entry":"main.lua","gen2compat":true}""", "g2")!!
        assertTrue(gen2Flag.supportsGame(RecompGame.RED))
        assertTrue(gen2Flag.supportsGame(RecompGame.CRYSTAL))
        assertFalse(gen2Flag.supportsGame(RecompGame.EMERALD))

        val allGames = RecompMods.parseManifest("""{"id":"all_mod","name":"All","version":"1.0.0","entry":"main.lua","games":["all"]}""", "all_mod")!!
        for (g in RecompGame.entries) assertTrue(allGames.supportsGame(g))

        val rseOnly = RecompMods.parseManifest("""{"id":"rse_mod","name":"RSE","version":"1.0.0","entry":"main.lua","games":["rse"]}""", "rse_mod")!!
        assertTrue(rseOnly.supportsGame(RecompGame.RUBY))
        assertTrue(rseOnly.supportsGame(RecompGame.SAPPHIRE))
        assertTrue(rseOnly.supportsGame(RecompGame.EMERALD))
        assertFalse(rseOnly.supportsGame(RecompGame.FIRERED))

        // Invalid manifests rejected cleanly
        assertNull(RecompMods.parseManifest("not json", "bad"))
        assertNull(RecompMods.parseManifest("""{"name":"No ID","entry":"main.lua"}""", "bad"))
        assertNull(RecompMods.parseManifest("""{"id":"bad id!","name":"Bad","entry":"main.lua"}""", "bad"))
        assertNull(RecompMods.parseManifest("""{"id":"ok","name":"Bad Entry","entry":"../evil.lua"}""", "bad"))
    }

    @Test fun parseModIndexHandlesLiveSchemaAndFallbacks() {
        val sampleIndex = """
            {
              "schema_version": 1,
              "count": 2,
              "mods": [
                {
                  "folder": "hydhyro@gen1_pt-br_mod",
                  "id": "gen1_pt-br_mod",
                  "title": "(PT-BR) Vers\u00e3o Brasileira",
                  "author": "hydhyro",
                  "version": "0.1.12",
                  "categories": ["TRANSLATION"],
                  "repo": "https://github.com/hydhyro/gen1_pt-br_mod",
                  "github": "hydhyro/gen1_pt-br_mod",
                  "api": 2,
                  "profile": "content",
                  "thumbnail": "data/mods/hydhyro@gen1_pt-br_mod/thumbnail.png",
                  "summary": "Tradu\u00e7\u00e3o em portugu\u00eas.",
                  "latest": {
                    "version": "0.1.13",
                    "tag": "0.1.13",
                    "published_at": "2026-09-27T22:22:20Z",
                    "zip": {
                      "name": "gen1_pt-br_mod-0.1.13.zip",
                      "url": "https://github.com/hydhyro/gen1_pt-br_mod/releases/download/0.1.13/gen1_pt-br_mod-0.1.13.zip",
                      "size": 158154
                    }
                  },
                  "featured": false,
                  "downloads": { "total": 1773, "recent": 317 }
                },
                {
                  "id": "decap",
                  "title": "Gen 3 Decap",
                  "author": "JOttenmiller",
                  "version": "0.2.1",
                  "games": ["gen3"],
                  "categories": ["UI", "QOL"],
                  "downloadURL": "https://example.com/decap-0.2.1.zip",
                  "experimental": true,
                  "conflicts": ["other_font"]
                }
              ]
            }
        """.trimIndent()

        val entries = RecompMods.parseModIndex(sampleIndex)
        assertEquals(2, entries.size)

        val first = entries[0]
        assertEquals("gen1_pt-br_mod", first.id)
        assertEquals("(PT-BR) Versão Brasileira", first.title)
        assertEquals("0.1.13", first.effectiveVersion)
        assertEquals(158154L, first.downloadSize)
        assertEquals(1773, first.downloadsTotal)
        assertEquals(317, first.downloadsRecent)
        assertTrue(first.downloadUrl!!.endsWith(".zip"))
        assertTrue(first.supportsGame(RecompGame.RED))
        assertFalse(first.supportsGame(RecompGame.EMERALD))

        val second = entries[1]
        assertEquals("decap", second.id)
        assertEquals("https://example.com/decap-0.2.1.zip", second.downloadUrl)
        assertTrue(second.experimental)
        assertEquals(listOf("other_font"), second.conflicts)
        assertTrue(second.supportsGame(RecompGame.EMERALD))
        assertFalse(second.supportsGame(RecompGame.RED))

        assertTrue(RecompMods.parseModIndex("broken {").isEmpty())
    }

    @Test fun optionsLuaRoundTripsAndPreservesUnrelatedKeysLosslessly() {
        val original = """
            -- Gen1Recomp user options
            return {
              scale = 3,
              volume = 0.75,
              controls = {
                a = "z",
                ["up"] = "w",
                comment_string = "contains } and , safely",
              },
              saveSlots = {
                red = {
                  active = "slot1",
                  list = { "slot1", "slot2" },
                },
              },
              mods = {
                ["gen1_pt-br_mod"] = true,
                old_mod = false,
              },
              modsByVersion = {
                red = {
                  ["gen1_pt-br_mod"] = false,
                },
              },
              modsByVersionMigrated = true,
              modOrder = { "gen1_pt-br_mod", "old_mod" },
              modsGen2 = {
                ["gen1_pt-br_mod"] = {
                  gold = true,
                },
              },
              safeMode = false,
              modOptions = {
                my_mod = { threshold = 42 },
              },
            }
        """.trimIndent()

        val state = RecompOptionsLua.parse(original)
        assertEquals(mapOf("gen1_pt-br_mod" to true, "old_mod" to false), state.mods)
        assertEquals(false, state.modsByVersion["red"]?.get("gen1_pt-br_mod"))
        assertTrue(state.modsByVersionMigrated)
        assertEquals(listOf("gen1_pt-br_mod", "old_mod"), state.modOrder)
        assertEquals(setOf("gold"), state.modsGen2["gen1_pt-br_mod"])
        assertFalse(state.safeMode)

        // Mutate state and write back losslessly
        val updatedState = state
            .setEnabled("gen1_pt-br_mod", RecompGame.RED, true)
            .setEnabled("new-mod", RecompGame.EMERALD, true)
            .setCompatOverride("old_mod", RecompGame.CRYSTAL, true)
            .moveOrder("old_mod", -1, listOf("gen1_pt-br_mod", "old_mod", "new-mod"))
            .copy(safeMode = true)

        val updatedLua = RecompOptionsLua.update(original, updatedState)

        // All unrelated keys/tables/strings must survive verbatim!
        assertTrue(updatedLua.contains("-- Gen1Recomp user options"))
        assertTrue(updatedLua.contains("scale = 3"))
        assertTrue(updatedLua.contains("volume = 0.75"))
        assertTrue(updatedLua.contains("""comment_string = "contains } and , safely""""))
        assertTrue(updatedLua.contains("saveSlots = {"))
        assertTrue(updatedLua.contains("""active = "slot1""""))
        assertTrue(updatedLua.contains("modOptions = {"))
        assertTrue(updatedLua.contains("threshold = 42"))

        // Re-parsing updatedLua yields the exact updated state
        val reparsed = RecompOptionsLua.parse(updatedLua)
        assertEquals(updatedState, reparsed)
        assertTrue(reparsed.safeMode)
        assertEquals(listOf("old_mod", "gen1_pt-br_mod", "new-mod"), reparsed.modOrder)
        assertTrue(reparsed.isEnabled("gen1_pt-br_mod", RecompGame.RED))
        assertTrue(reparsed.isEnabled("new-mod", RecompGame.EMERALD))
        assertTrue(reparsed.isCompatOverridden("old_mod", RecompGame.CRYSTAL))
    }

    @Test fun modStateHelpersOrderingAndDiagnostics() {
        val lib = RecompModManifest(id = "core_lib", folderName = "core_lib", name = "Core Lib", version = "1.0.0", entry = "main.lua", games = listOf("all"), priority = 50)
        val a = RecompModManifest(id = "mod_a", folderName = "mod_a", name = "Mod A", version = "1.0.0", entry = "main.lua", games = listOf("gen1"), priority = 10, dependencies = listOf("core_lib"), conflicts = listOf("mod_b"))
        val b = RecompModManifest(id = "mod_b", folderName = "mod_b", name = "Mod B", version = "1.0.0", entry = "main.lua", games = listOf("gen1"), priority = 5, conflicts = listOf("mod_a"))
        val c = RecompModManifest(id = "mod_c", folderName = "mod_c", name = "Mod C", version = "1.0.0", entry = "main.lua", games = listOf("gen3"), priority = 1)

        // Effective order: explicit modOrder puts mod_a before core_lib, but dependency rule forces core_lib before mod_a!
        val state = RecompModState(
            mods = mapOf("mod_a" to true, "mod_b" to true),
            modOrder = listOf("mod_a", "core_lib"),
        )
        val ordered = state.effectiveOrder(listOf(a, b, c, lib))
        assertEquals(listOf("core_lib", "mod_a", "mod_c", "mod_b"), ordered.map { it.id })

        // Diagnostics on RED: mod_a enabled (missing core_lib), mod_a & mod_b active conflict (deduplicated)
        val diagRed = state.diagnostics(listOf(lib, a, b, c), RecompGame.RED)
        assertTrue(diagRed.hasIssues)
        assertEquals(listOf("core_lib"), diagRed.missingFor("mod_a"))
        assertEquals(1, diagRed.activeConflicts.size)
        assertEquals(listOf("mod_b"), diagRed.conflictsFor("mod_a"))
        assertEquals(listOf("mod_a"), diagRed.conflictsFor("mod_b"))

        // Compatibility gating: mod_a is gen1-only, so on EMERALD it is not enabled unless overridden
        assertFalse(state.isEnabled("mod_a", RecompGame.EMERALD, a))
        val overridden = state.setCompatOverride("mod_a", RecompGame.EMERALD, true)
        assertTrue(overridden.isEnabled("mod_a", RecompGame.EMERALD, a))

        // Enabling core_lib & disabling mod_b clears all diagnostics
        val cleanState = state
            .setEnabled("core_lib", RecompGame.RED, true)
            .setEnabled("mod_b", RecompGame.RED, false)
        val cleanDiag = cleanState.diagnostics(listOf(lib, a, b, c), RecompGame.RED)
        assertFalse(cleanDiag.hasIssues)
    }
}
