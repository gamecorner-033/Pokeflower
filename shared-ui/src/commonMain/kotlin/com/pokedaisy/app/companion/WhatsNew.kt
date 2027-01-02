package com.pokedaisy.app.companion

/**
 * WHAT'S NEW: the few lines a player cares about in a release, which the Library shows once after an update
 * ([com.pokedaisy.app.companion.ui.WhatsNewWindow]). Written with each release, beside `make bump` (docs/RELEASING.md):
 * short, the highlights only - RELEASE PAGE opens the release on the website's releases page for the rest. Every line starts with what it is
 * about and a colon ("SHINY ODDS: ..."), which the window draws red. English, like the manual; the window's own words
 * (title, section titles, buttons) are translated. WhatsNewTest fails while the app's version has no notes, or a line
 * has no lead-in.
 */
object WhatsNew {
    class Section(
        /** Drawn through tr(): NEW or FIXES. */
        val title: String,
        val items: List<String>,
    )

    class Notes(val version: String, val sections: List<Section>)

    const val NEW = "NEW"
    const val FIXES = "FIXES"

    /**
     * A hotfix (a fourth version part: 1.5.0.1) is its release's notes again, its own [line] first under FIXES (the
     * user's call: the same WHAT'S NEW, saying it's a hotfix). A player who saw the release's notes isn't shown them
     * again ([due]).
     */
    private fun hotfix(version: String, of: Notes, line: String): Notes {
        val fixes = of.sections.firstOrNull { it.title == FIXES }
        val sections = if (fixes == null) of.sections + Section(FIXES, listOf(line))
        else of.sections.map { if (it === fixes) Section(FIXES, listOf(line) + it.items) else it }
        return Notes(version, sections)
    }

    /** A hotfix's or a beta's release (1.5.0.1 -> 1.5.0, 1.7.0-rc.2 -> 1.7.0); PokeFlower tags stay distinct per build. */
    fun releaseOf(version: String): String {
        if (version.contains("-pokeflower.")) return version
        return version.substringBefore('-').split('.').let { if (it.size > 3) it.take(3).joinToString(".") else it.joinToString(".") }
    }

    /** Standalone PokeFlower releases (separate from upstream PokeDaisy versioning), newest first. */
    private val POKEFLOWER_RELEASES: List<Notes> by lazy {
        listOf(NOTES_1_1_4, NOTES_1_1_3, NOTES_1_1_2, NOTES_1_1_1, NOTES_1_1_0, NOTES_1_0_1, NOTES_1_0_0)
    }

    /** True for PokeFlower releases (standalone 1.0.0+ or legacy *-pokeflower.<N> tags). */
    fun isPokeFlowerRelease(version: String): Boolean =
        version.contains("-pokeflower.") || POKEFLOWER_RELEASES.any { it.version == releaseOf(version) }

    /** Newest first. */
    val RELEASES: List<Notes> by lazy {
        POKEFLOWER_RELEASES + listOf(
            NOTES_1_7_3,
            hotfix("1.7.2.4", NOTES_1_7_2, "1.7.2.4 HOTFIX: 3DS games on Windows are drawn by your graphics card and no longer close as they start, and a second DS game no longer closes the app."),
            NOTES_1_7_2,
            NOTES_1_7_1,
            NOTES_1_7_0,
            hotfix(
                "1.6.2.2", NOTES_1_6_2,
                "1.6.2.2 HOTFIX: updates now come from pokedaisy.com, and games open again on the Anbernic RG Rotate.",
            ),
            hotfix("1.6.2.1", NOTES_1_6_2, "1.6.2.1 HOTFIX: games open again on the Anbernic RG Rotate instead of closing at once."),
            NOTES_1_6_1,
            NOTES_1_6_0,
            hotfix("1.5.0.1", NOTES_1_5_0, "1.5.0.1 HOTFIX: turning a Samsung Galaxy sideways no longer closes the game."),
        ) + OLDER
    }

    private val NOTES_1_1_4 = Notes(
        "1.1.4",
        listOf(
            Section(
                NEW,
                listOf(
                    "DS/3DS OVERWORLD CROSS-PLAY: Share the exact same live Johto & Kanto overworld (with synced follower Pokémon!) between PokeFlower and real Nintendo DS / 2DS / 3DS hardware via Link Radar.",
                    "LINK RADAR & PAL PAD SYNC: DS/3DS trainers appear with a [DS] badge in the Lobby & overworld; pressing A auto-registers their Friend Code in your Pal Pad and relays Basement Wi-Fi Club invites.",
                    "ZERO-CONFIG MELONDS WFC: PokeFlower's built-in melonDS core now pre-configures WFC DNS (150.136.49.161) automatically for instant Basement Wi-Fi Club battles & trades with real DS/3DS players.",
                ),
            ),
        ),
    )

    private val NOTES_1_1_3 = Notes(
        "1.1.3",
        listOf(
            Section(
                FIXES,
                listOf(
                    "IOS OVERWORLD MULTIPLAYER STABILITY: Fixed iOS locking up when interacting with another player in HeartGold Reloaded Overworld Multiplayer — high-frequency RAM polling no longer triggers full Companion resamples, and switching between Companion and the DS touch screen no longer cancels live co-op sync.",
                    "QUETZAL 24-BADGE LEADERBOARD: Pokémon Quetzal now tracks and displays all 24 badges across Hoenn (8), Johto (8), and Kanto (8) in Trainer Profiles and Online Leaderboards.",
                    "QUETZAL GTS RADIANT SHINY FIX: Pokémon received from GTS, Wonder Trade, or cross-game transfers into Pokémon Quetzal now preserve their exact shiny state instead of defaulting to Radiant Shiny.",
                ),
            ),
        ),
    )

    private val NOTES_1_1_2 = Notes(
        "1.1.2",
        listOf(
            Section(
                FIXES,
                listOf(
                    "COMPANION CONTROLLER FOCUS: Bringing up the Companion UI with a controller now immediately moves focus into it across iOS and Android (side panel, floating window, and portrait).",
                    "IOS CONTROLLER R FAST-THROW: Pressing R on a Bluetooth or wired controller on iOS now throws the selected Poké Ball and R + Left/Right cycles balls in battle.",
                ),
            ),
        ),
    )

    private val NOTES_1_1_1 = Notes(
        "1.1.1",
        listOf(
            Section(
                NEW,
                listOf(
                    "CONTROLLER SETTINGS TAB: Dedicated CONTROLLER page nested under SETTINGS > CONTROLS showing your connected USB, Bluetooth, or handheld gamepad.",
                    "XBOX & BLUETOOTH MAPPING: Plug-and-play USB Xbox controller support on Windows/Android and Bluetooth Xbox/PS/MFi support on iPhone & iPad with interactive button mapping.",
                    "FULLSCREEN WITH CONTROLLER: Automatically runs games full screen (hiding touch controls and companion chrome) whenever a controller is connected.",
                    "MAPPABLE COMPANION BUTTON: Bind any controller button right inside CONTROLLER settings to toggle the Companion overlay over your fullscreen game.",
                ),
            ),
        ),
    )

    private val NOTES_1_1_0 = Notes(
        "1.1.0",
        listOf(
            Section(
                NEW,
                listOf(
                    "UPSTREAM 1.7.3 CORE: Merged PokeDaisy 1.7.3 engine, DS/GBA/3DS upgrades, and all PokeFlower Online, Quetzal, Recomp, and Vanilla UI features.",
                    "DS AREA MAPS & ITEMS: Live cave, building, and town maps with marked item balls, corrected HG/SS hidden items, and One-Screen Dowsing Machine.",
                    "EXP SHARE MODERN: Active battlers gain 100% EXP and the rest of the party gains 50% in Gen 3 GBA and Gen 4 DS games.",
                    "DS GBA SLOT & TUTORS: Mount a GBA game in Slot-2 for Pal Park migration, plus egg moves and move tutors right in the DS Pokédex.",
                    "SAVE GAME & JOURNEY: Native SAVE GAME shortcut for GB/GBA, plus Save Editor JOURNEY (items/legendaries), Wonder Cards, Memory Link, and 3DS saves.",
                    "IOS & SOUND POLISH: Edge-to-edge iPhone landscape layout, Text Click mute toggle, GB Clock/FF Sounds, and PokeFlower iOS update alerts.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "DS BAD EGG & EVO FIXES: Fixed DS HEAL/SWITCH/TM Bad Egg corruption, post-evolution single-color top screen, stuck Level Cap, and Shiny Alert.",
                    "DS TWO-SCREEN UX: Companion now auto-yields for HeartGold's X menu and touch prompts, plus partner switching in HG/SS double battles.",
                    "120 HZ & SLOW PHONES: Fixed 120 Hz screen speed-up/audio issues, DS frame-copy freezes on slow phones, and Desktop DS box-move data loss.",
                ),
            ),
        ),
    )

    private val NOTES_1_0_1 = Notes(
        "1.0.1",
        listOf(
            Section(
                NEW,
                listOf(
                    "OUTFIT CASE SYNC: Two-way live sync between HeartGold Reloaded's new in-game Outfit Case Key Item (54 sprites, saved in .sav) and PokeFlower's WORLD → SPRITES.",
                    "CO-OP OUTFIT PRESERVE: Joining Online Overworld Co-op MP now preserves outfits chosen in-game instead of resetting to default.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "OFFLINE SPRITE SYNC: Switching characters in-game updates PokeFlower's selected sprite automatically even when completely offline.",
                ),
            ),
        ),
    )

    private val NOTES_1_0_0 = Notes(
        "1.0.0",
        listOf(
            Section(
                NEW,
                listOf(
                    "POKEFLOWER 1.0 + HGR v9.8: Standalone PokeFlower 1.0 release paired with HeartGold Reloaded v9.8 (46 Mega events, Primal Reversion quest, Nugget Bridge gauntlet).",
                    "POKÉMON QUETZAL: Alpha 9 v1 support with 1-tap 2–4 player GBA Link Cable rooms (ONLINE → LINK) plus Party-backed GTS, Store, and PokeLab.",
                    "VANILLA POKÉMON FONTS: Crisp classic Pokémon pixel font and Classic Retro frames now default everywhere, plus automatic Gen 4 DS ROM font extraction.",
                    "VANILLA BATTLE UI: Pixel-locked HGSS, Platinum, and BW battle strips, stepped two-tone buttons, move Category icons, PP cur/max, and slim PokéGear headers.",
                    "QUICK BALL THROW: Tap R in wild DS battles to throw a Poké Ball instantly; hold R + Left/Right to cycle balls in your bag.",
                    "CLEANER UI: 5-tab companion bar (MAP restored, WORLD in MORE & HOME), 4-tab ONLINE, 3-tab offline WORLD, 7-group Settings, and 4-icon Library bar.",
                    "GEN 1–3 RECOMP & MEGAS: Automatic Gen1Recomp + mod support for vanilla Gen 1–3 games, WORLD → MEGAS tracker, and live Overworld Co-op MP in ONLINE → LOBBY.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "LEADERBOARDS & GYMS: Fixed gym-win Pokémon and level recording across screen fades, added offline sync queue, fixed Hall of Fame E4 tracking, and added Quetzal stats.",
                    "CONTROLLER NAVIGATION: Fixed L2/R2/X/Y sub-tab switching in ONLINE and WORLD → MEGAS, and hid unavailable N/A Settings rows by default.",
                    "SAVES & STABILITY: Automatic in-game saves after Online trades, Store/Lab edits, and Co-op disconnects, plus smoother battle transitions.",
                ),
            ),
        ),
    )

    private val NOTES_1_7_3 = Notes(
        "1.7.3",
        listOf(
            Section(
                NEW,
                listOf(
                    "VAULT: Pokémon in boxes of your own, outside every game, to put in another one later. It's in TOOLS.",
                    "SAVE EDITOR: Game Boy and 3DS saves too, Wonder Cards, sets as text, JOURNEY, MEMORY LINK and backups you can name.",
                    "New games: Pokémon Conquest, Fire of Sky, FireRed Reignited, Light and Shadow, Phoenix Red 2.0, RiverTeal, Wild Indigo, the original Light Platinum and the German Unbound.",
                    "SAVE GAME: the game's own save, from the QUICK MENU or HOME. CLOCK is there too, for the day and time in Gold, Silver and Crystal.",
                    "Diamond and Pearl: battles, MAP, DEX and GUIDE in every language. Platinum has its Italian version.",
                    "DS games: GBA SLOT puts a GBA game in the second slot, MAP has AREA maps, and DEX lists egg moves and tutors.",
                    "TYPES and double battles: a tab with your game's type chart, and buttons for both of your Pokémon in GBA games.",
                    "3DS games: CHEATS with GameShark, Action Replay and CodeBreaker codes, and a border round the touch screen you can switch off.",
                    "DSPERATE: EXPAND, ZOOM, BATTLE ZOOM, DS 60 FPS, OTHER VERSION and the field helpers work on this DS core too.",
                    "QUALITY OF LIFE: EXP SHARE's MODERN in GBA and DS games, MIRAGE ISLAND, SKIP NICKNAMES, a WILD PIN that stays, and the helpers in many more hacks.",
                    "WEB COMPANION: the companion in a browser on your phone or computer, on the same network.",
                    "HUD, DEX and SOUND: FADE WHILE WALKING, HUD parts in the black bars, ALL MY GAMES shows which game has a Pokémon, and TEXT CLICK can be off.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "DS games: a form has its own picture, types and stats, SHINY ALERT notices a shiny again, and BananaDS no longer closes the app as a game starts.",
                    "3DS games: they open where you left them, a long session no longer closes the app, nor does turning the screen as a state loads.",
                    "Freezes: opening the QUICK MENU in fast forward, leaving while a game opens and the first look at MODERN no longer lock up.",
                ),
            ),
        ),
    )

    private val NOTES_1_7_2 = Notes(
        "1.7.2",
        listOf(
            Section(
                NEW,
                listOf(
                    "New games: Ultra Sun and Ultra Moon, HG Reloaded, Ambrosia, Emerald Ex, Light Platinum+, Platinum Redux, Blaze Black and Volt White, Black 2 251 Edition, PureGreen, Homestead and Journey.",
                    "3DS games: USE, GIVE and TMs from the bag, the POKéMON CENTER, QUICK HATCH, WILD ENCOUNTERS, SHINY HUNT, NUZLOCKE and BOSS RETRY.",
                    "EXPAND and BATTLE ZOOM: a 3DS game fills a wide screen, and battles in the Gen 5 DS games and the 3DS games move their camera back.",
                    "3DS CORE: AZAHAR RF, a second core for Adreno GPUs, downloaded the first time you pick it.",
                    "POKéMON CENTER: heal, relearn or forget a move and nickname anywhere in the DS games, heal or forget a move in the Game Boy games.",
                    "DS games: TMs from the bag, party and move order by dragging, LAST BALL, each ball's catch chance and DS 60 FPS.",
                    "Game Boy games: GIVE and TAKE, WILD PIN, AUTO REFILL, BOSS RETRY, HINTS ON GAME and wider menus and battles with EXPAND.",
                    "QUALITY OF LIFE: ALWAYS CATCH, EASY FISHING, UNCAUGHT ALERT and SHINY ODDS down to 1 in 1, and the helpers in Platinum, HeartGold, SoulSilver and Boundless Black 2.",
                    "DEX and MAP: tap a Pokémon anywhere to open its entry with all its forms, tap an ability to read what it does, and pick a place on the map to see its card or FLY there.",
                    "HOME and your screen: the party in six rows, quick menu shortcuts and EDIT, new buttons in MODERN, CAMERA NOTCH, ROTATION and a HEAL button on the HUD.",
                    "GUIDE: EVOLUTIONS in many more hacks, and NEXT BOSS says who to bring.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "Speed and memory: fewer dropped frames, and 32 MB GBA games no longer run the app out of memory.",
                    "Saves: a save that can't be written says so as the game starts, and a crashed game is never your resume point.",
                    "DS games: Black, White and their sequels no longer freeze with TRADE EVOS or go white with NO HMS NEEDED, and a crashed DS game no longer closes the app.",
                    "3DS games: no crash when one opens straight from a frontend, and names in the battle's HP boxes no longer go missing.",
                ),
            ),
        ),
    )

    private val NOTES_1_7_1 = Notes(
        "1.7.1",
        listOf(
            Section(
                NEW,
                listOf(
                    "New games: Royal Sapphire, Hasep, Azoth, Pisces, Super Dark Worship, Platinum Emerald, FireRed & LeafGreen+, Shin Pokémon Red and Blue, Following Platinum and Following Renegade Platinum.",
                    "Battle numbers: how much of the foe's HP each move takes, the hits it needs, who moves first, the BEST move and each ball's CATCH chance.",
                    "BATTLE COACH and UNDO TURN: advice on your turn's screen, hold a move to see how the turn ends, and take back a turn you regret.",
                    "3DS games: MAP, DEX, GUIDE with NEXT BOSS, BOXES and CARD tabs, IVs and EVs in the summary, GAME SPEED and 3DS RESOLUTION.",
                    "DS games: a BOXES tab, the DEX's AREA, LEVEL CAP, SOFT RESET in the QUICK MENU and STEADY music on DSperate.",
                    "RANDOMIZE and GAME KITS: make a shuffled new run of your own game, and get the official kits, both in TOOLS.",
                    "HUD WINGS: your party, the minimap and the battle's matchup fill the black bars beside the game.",
                    "AREA maps and MAP ITEMS: towns, routes and every building in the GBA games, with the items to find there.",
                    "EXPAND: about twenty more hacks and the Game Boy games' openings, and AUTO ZOOM picks what text, menus and battles do with your zoom.",
                    "QUALITY OF LIFE: GAME CLOCK sets each game's time of day, and INSTANT TEXT, REUSABLE TMS, NO HMS NEEDED, EXP SHARE, QUICK HATCH and WILD PIN reach many more games.",
                    "Languages: the whole app in Simplified Chinese, and Black's Russian translation in pixel letters.",
                    "Saves: EXPORT SAVE in a game's menu copies its save out, and 3DS DATA picks where 3DS games keep theirs.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "Smoother play: 1x no longer turns choppy after a while on the Retroid Pocket Nova and similar devices, and SMOOTHING works on Mali GPUs.",
                    "DS and 3DS: no white screen on Intel Chromebooks, BananaDS no longer crashes as a game starts, and X and Y Legacy build on phones with less memory.",
                    "Freezes: none in the library while it reads your folders, none after fishing from the bag in Red, Blue and Yellow, and a patch too big for your device says so.",
                ),
            ),
        ),
    )

    private val NOTES_1_7_0 = Notes(
        "1.7.0",
        listOf(
            Section(
                NEW,
                listOf(
                    "3DS games: Pokémon X, Y, Omega Ruby, Alpha Sapphire, Sun and Moon, with their party, bag and map on the companion.",
                    "Mystery Dungeon: Red Rescue Team and Explorers of Sky, Time and Darkness, with TEAM, DUNGEON and JOBS.",
                    "New games: Boundless Black 2, Generation 3 Evolved, Heart and Soul Legends and Green in English.",
                    "VIEW MODERN and CUSTOMIZE: a new look after the newer games, set up step by step.",
                    "MY LOOK: your own themes, pictures, moving backgrounds and fonts, and a snowy CHRISTMAS theme.",
                    "HOME tab: your party, map and trainer at a glance, with shortcuts to every tab.",
                    "SHINY HUNT and SPOILERS: count your hunts, and keep what's ahead hidden.",
                    "Backups and AUTO STATE: your save backed up and your resume point kept while you play.",
                    "BUILT-IN CHEATS: infinite HP and PP and max money in GBA games, and DS cheat databases.",
                    "Battle INFO and GUIDE: how much HP each move takes, and every boss's team.",
                    "MISSIONS: Unbound's mission log and the quest menus of other hacks.",
                    "Save editor: ROM hacks' saves, PAL PARK, POKé TRANSFER and your whole COLLECTION.",
                    "PATCH A ROM: .xdelta, IPS and UPS patches, and X and Y Legacy made from your own games.",
                    "Bug reports and offline achievements: SEND A BUG REPORT in SETTINGS, and RetroAchievements offline through RAOfflineProxy.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "Starting a game: its name and a spinner show until it's up, instead of a frozen screen.",
                ),
            ),
        ),
    )

    private val NOTES_1_6_2 = Notes(
        "1.6.2",
        listOf(
            Section(
                NEW,
                listOf(
                    "New games: Clover, Elysium, Sacred Gold and Storm Silver, Oops All Eevees!, Rhythm, Ceruleum, RecordKeepers, Red and Yellow with Gen II Graphics, Italian Unbound, and the German Platinum.",
                    "New look: the menus in the games' summary style in PokeDaisy's blue, a move page, and FONT to pick the app's letters.",
                    "POKéMON PICTURES: each Pokémon's own picture on PARTY, in the summary, in battle and on the HUD.",
                    "Summary: drag a Pokémon's moves into a new order, and see an egg's types and stats before it hatches.",
                    "ITEM POPUPS and MOVE ADVICE: a card when you pick up an item, and advice on which move to forget.",
                    "Game Boy games: shiny Pokémon, RUNNING SHOES, EXP SHARE, INSTANT TEXT, REUSABLE TMS and NUZLOCKE.",
                    "DS games: INSTANT TEXT, REUSABLE TMS, EXP SHARE, SHINY ODDS, NUZLOCKE and IVs and EVs on STATS.",
                    "Ruby and Sapphire: HIDE BATTLE MENU, the POKéMON switch, LAST BALL, EXP SHARE, LEVEL CAP and the PC's moves.",
                    "DS CORE: BANANADS, a third DS emulator, on Android 10 and up.",
                    "BETA UPDATES: try new versions before everyone else, in Settings > APP.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "DS on one screen: the music keeps playing through menus, and Gen 5 no longer leaves an empty touch screen after a battle.",
                    "DS at normal speed: every frame shows on 120 Hz screens, with the faster DS cores too.",
                    "EXPAND: weather now fills the whole view when you zoom out.",
                    "Cheats: read when a game starts, not every time you flip one.",
                    "Weak devices: games run lighter, with EXPAND on too.",
                ),
            ),
        ),
    )

    private val NOTES_1_6_1 = Notes(
        "1.6.1",
        listOf(
            Section(
                FIXES,
                listOf(
                    "Normal speed: games no longer stutter at 1x on 120 Hz screens (AYN Thor, Retroid Pocket 6, many phones), and DS games' top screen no longer stays white.",
                    "Library: your games stay listed after an update, and a long folder scan keeps what it has found if you leave.",
                    "FLY in Unbound: works with any Pokémon the game's own menu would fly with, even one that doesn't know the move.",
                    "DS on one screen: SHADERS now reach the battle buttons and messages too.",
                    "Archives: a .zip with no game inside says so instead of closing the app.",
                ),
            ),
        ),
    )

    private val NOTES_1_6_0 = Notes(
        "1.6.0",
        listOf(
            Section(
                NEW,
                listOf(
                    "FREE FLIGHT: take off from the MAP tab or the quick menu and fly over the map yourself.",
                    "Scenic FLY: FLY takes you there through the sky. FLY STYLE brings back the classic way.",
                    "FLY ON and RIDE ON: fly in a balloon, a helicopter, a zeppelin or a plane, and ride a motorcycle or a scooter instead of the bike.",
                    "New games: Epsilon Emerald, Heartfelt Gold, Pokémon Brown, Blaze Black 2 and Volt White 2 Redux, Team Rocket Edition 2026 v3.1, Monomyth v1.2, and German Red, Blue, Crystal, Gold and Silver.",
                    "GAME LOOK: the companion and the HUD in each game's own colours.",
                    "GAMEPLAY: NO HMS NEEDED, EXP SHARE, LEVEL CAP, AUTO REFILL, SHINY ALERT and BOSS RETRY.",
                    "POKéMON CENTER: heal your party, relearn or forget a move and rename a Pokémon from anywhere.",
                    "SAVE EDITOR: a Pokémon's own page (nature, IVs, EVs, level, shiny), box tools and the Pokédex, now for DS saves too.",
                    "PAL PARK and POKé TRANSFER: bring Pokémon from your GBA saves to the DS games. COLLECTION lists every save's Pokémon.",
                    "HIDE BATTLE MENU: on two screens, pick from the companion and keep the game's battle menu off the top screen.",
                    "MAP: caves and big buildings get their own map, floor by floor.",
                    "DS CORE: a second DS emulator, faster on weaker devices. AUTO picks it for you.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "Smoother play: a game that turns choppy gets smooth again by itself, and DS games skip a frame on devices that can't keep up.",
                    "STEADY music: comes back after the screen sleeps, like the AYN Thor's lid closed and opened.",
                    "DS battles on one screen: the companion's tab stays where you can tap it.",
                ),
            ),
        ),
    )

    private val NOTES_1_5_0 = Notes(
        "1.5.0",
        listOf(
            Section(
                NEW,
                listOf(
                    "New games: Monomyth v1.1, Yellow Legacy, Crystal Legacy, Renegade Platinum and Modern Emerald.",
                    "Korean: the whole app in Korean.",
                    "Fresh look: a refreshed HUD, quick menu and battle buttons, with new animations.",
                    "DS in more languages: HeartGold to White 2 in French, German, Spanish, Italian, Japanese and Korean, and Platinum in Spanish.",
                    "DS on one screen: menus load faster, behind a steady picture instead of the fades.",
                    "CHEATS on DS: Action Replay DS codes.",
                    "INSTANT TEXT: the GBA games' dialogue shows all at once.",
                    "BATTLE STYLE: a Gen 5 battle screen for the companion, beside the Gen 4 one.",
                    "Field moves: teach TMs from the bag, FLASH from the quick menu, and the whole PC menu anywhere.",
                    "Library: search your games, show SUPPORTED ONLY, and ADD TO HOME for a game's own icon.",
                    "FOLD LAYOUT: a half open foldable puts the game and the companion on either side of the hinge.",
                    "Touch controls: new layouts, looks and colours, X and Y buttons, and Delta skins.",
                ),
            ),
            Section(
                FIXES,
                listOf(
                    "SoulGold: switching Pokémon from the companion follows your PARTY MENU option.",
                    "Smoother play: steadier frames on the RG DS and other screens that tick unevenly.",
                    "Unbound: no more white box behind the text boxes with EXPAND on.",
                ),
            ),
        ),
    )

    private val OLDER: List<Notes> = listOf(
        NOTES_1_5_0,
        Notes(
            "1.4.0",
            listOf(
                Section(
                    NEW,
                    listOf(
                        "DS on one screen: hold your device sideways and the touch screen floats in when the game needs it.",
                        "New DS games: Pokémon White, Black 2, White 2, Origin HeartGold, and German HeartGold and SoulSilver.",
                        "New GBA games: Let's Go, Monomyth, Team Rocket Edition 2026 (Spanish), and randomized FireRed and Emerald.",
                        "BOXES: your PC's boxes in the companion. Move Pokémon between a box and your party.",
                        "THEME: colour the app and the companion, with eight new themes and a few for the holidays.",
                        "TRADE EVOLUTIONS: evolve a Pokémon that needs a trade, from its summary.",
                        "GAME VOLUME: a volume slider, MUTE GAME and a MUTE hotkey.",
                        "PATCH A ROM: turn a .bps patch into a game, from the library's TOOLS.",
                        "LINK PLAY: two to four GBA games joined by a link cable, to trade and battle between them.",
                        "SAVE EDITOR: change a game's boxes, bag and money in its save.",
                        "TRADE SAVES: move Pokémon between your games' saves, the way a trade would.",
                    ),
                ),
                Section(
                    FIXES,
                    listOf(
                        "Game Boy sound: no more crackle in Yellow, Crystal and the other Game Boy games.",
                        "Sound: no more wobble in the music's pitch while you play.",
                        "Black: a party of six no longer blanks the companion.",
                        "Black 2 and White 2: the battle's text box looks like the game's, and the bag shows the item you pick.",
                    ),
                ),
            ),
        ),
        Notes(
            "1.3.3",
            listOf(
                Section(
                    NEW,
                    listOf(
                        "New games: Pokémon Black, Wishes of Tomorrow, PureRed / PureBlue and Dreamstone Mysteries.",
                        "SHINY ODDS: pick how often wild Pokémon are shiny. Shiny ones get their own icons and marks.",
                        "NUZLOCKE: a new tab that keeps score of your run.",
                        "DS RESOLUTION: the DS games' 3D drawn sharper, up to 8x.",
                    ),
                ),
                Section(
                    FIXES,
                    listOf(
                        "Hotkeys: one with SELECT or START in it no longer swallows that button in the game.",
                        "WILD ENCOUNTERS: turning it back on always brings the wild Pokémon back.",
                        "Fast-forward and Game Boy sound: FF takes effect as soon as you turn it on, and loud Game Boy music no longer crackles.",
                    ),
                ),
            ),
        ),
        Notes(
            "1.3.2",
            listOf(
                Section(
                    NEW,
                    listOf(
                        "Phones held upright: the game on top, the companion in the middle and the touch controls at the bottom.",
                        "DS games: X and Y on the touch controls, and the buttons in the bottom corners when you hold one screen sideways.",
                        "COMPANION hotkey: opens the companion on one screen.",
                        "Nicknames: the party shows them in the Game Boy games, R.O.W.E. and Elite Redux too.",
                    ),
                ),
                Section(
                    FIXES,
                    listOf(
                        "GBA games: no longer crash when you close them.",
                        "Gold and Silver: listed under GBC.",
                        "SoulGold: shiny party icons, and NEXT BOSS follows the Elite Four.",
                        "Library: no longer freezes while it reads new games.",
                    ),
                ),
            ),
        ),
    )

    /** [version]'s notes; PokeFlower builds resolve to their release notes; betas show their release's. */
    fun notesFor(version: String): Notes? =
        RELEASES.firstOrNull { it.version == version }
            ?: (if (version.contains("-pokeflower.")) POKEFLOWER_RELEASES.firstOrNull() else null)
            ?: RELEASES.firstOrNull { it.version == version.substringBefore('-') }

    /**
     * [current]'s notes when they're due: shown once per PokeFlower release (including sideloads/fresh installs)
     * or after an update to an upstream release the player hasn't seen yet ([lastSeen]: Prefs.whatsNewSeen).
     */
    fun due(current: String, lastSeen: String?, updated: Boolean): Notes? {
        val eligible = updated || isPokeFlowerRelease(current)
        return if (eligible && lastSeen != current && lastSeen?.let(::releaseOf) != releaseOf(current)) notesFor(current) else null
    }
}
