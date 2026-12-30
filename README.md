<p align="center">
  <img src="docs/screenshots/pokeflower-logo.png" alt="PokeFlower Logo" width="140" />
</p>

<h1 align="center">🌸 PokeFlower v1.1.1</h1>

<h3 align="center">The Ultimate Pokémon Companion &amp; Online Experience</h3>

<p align="center">
  <a href="https://github.com/gamecorner-033/Pokeflower/releases/latest"><strong>⬇️ Download Latest Release</strong></a> &nbsp;&bull;&nbsp;
  <a href="http://150.136.49.161/bug-report"><strong>🐛 Report a Bug (No GitHub Account Needed)</strong></a> &nbsp;&bull;&nbsp;
  <a href="https://github.com/gamecorner-033/Pokeflower/issues"><strong>📋 Open Issues</strong></a>
</p>

PokeFlower is a standalone Pokémon emulator and companion platform (versioned independently from upstream PokeDaisy, now incorporating the **PokeDaisy v1.7.3** core upgrades). Originally forked from [PokeDaisy](https://gitlab.com/pokedaisy/pokedaisy), PokeFlower brings together enhanced emulation, vanilla Pokémon fonts & battle UI, DS Area Maps & Modern Exp. Share, live game data, online multiplayer, cross-game trading, competitive leaderboards, and trainer customization.

Designed around **Pokémon HeartGold Reloaded v9.8**, **Pokémon Boundless Black 2**, **Pokémon Quetzal (Alpha 9 v1)**, and vanilla Gen 1–3 games with **Gen1Recomp** mod support, PokeFlower connects multiple Pokémon adventures through one shared online ecosystem.

Whether you're exploring Johto, completing your National Pokédex, battling other trainers, or trading Pokémon between games, PokeFlower aims to bring everything together in one place.

---

## 📸 Screenshots

<p align="center">
  <img src="docs/screenshots/online-battle-handhelds.jpg" alt="Live Online Multiplayer Battle on Two Handhelds" width="760" />
  <br />
  <sub><em>Live online multiplayer battle running side-by-side on two retro handhelds</em></sub>
</p>

| Live Companion & Gym Clear Records | Trainer Card Studio |
| :---: | :---: |
| <img src="docs/screenshots/companion-gym-history.jpg" alt="Side-by-Side Live Companion and Gym Clear Team History" width="420" /> | <img src="docs/screenshots/trainer-card.jpg" alt="Custom Trainer Card Studio with Battle Challenge" width="420" /> |
| **Cross-Game Online Hub & Leaderboards** | **Expanded Gen 9 & Live Move Effectiveness HUD** |
| <img src="docs/screenshots/online-hub.jpg" alt="PokeFlower Online Hub for HeartGold Reloaded and Boundless Black 2" width="420" /> | <img src="docs/screenshots/battle-hud-move-advice.jpg" alt="Live Battle HUD with Type Effectiveness Badges" width="420" /> |

---

## ✨ Features

### 🌐 PokeFlower Online Hub

A shared online ecosystem connecting supported Pokémon games (backed by our custom Oracle Cloud Hub & WFC server at `150.136.49.161`).

- **Online Battles (`PFB1`):** Battle other players online directly inside HeartGold Reloaded across Android, iOS, and Windows.
- **Global Gym & Elite 4 Leaderboards:** Compete across badges, battle wins, Pokédex, playtime, trades, and **Elite 4 rematches** (tracking teams used, clear count, and moves used).
- **Automatic Gym Clear Recording:** Winning parties and levels are recorded automatically as you earn badges, with an offline-safe retry queue.
- **Trainer Profiles & ROM-Extracted Trainer Cards:** View trainer stats, live parties, badges, and authentic ROM-extracted trainer sprites.
- **Cross-Game Trading (`PFT1`):** Trade Pokémon between HeartGold Reloaded and Boundless Black 2 via **GTS**, **Wonder Trade**, and **Link Trade Rooms** — triggering authentic in-game trade animations and trade evolutions!
- **Shared Accounts:** Link multiple supported games under one PokeFlower trainer profile.

---

### 🗺️ Offline-First `WORLD` Tab (HeartGold Reloaded v9.8+)

Built directly for **HeartGold Reloaded v9.8+**, the dedicated **`WORLD`** tab (accessible from `MORE` & `HOME`) brings live overworld tools that work even completely offline:

- **DexNav Hunter (`PFD1` — Works Offline):** View the live land, cave, and water encounter pool for your current area, pick any target species, and trigger instant overworld scans with chain bonuses (guaranteed 31 IVs, Hidden Ability boost, and boosted Shiny odds).
- **Character Selector (Works Offline):** Swap your overworld protagonist into **54 visually verified HGSS sprites** — organized across `HEROES`, `RIVALS`, `JOHTO`, `KANTO`, `ELITE 4`, `ROCKET`, and `NPCS` (including Red, Blue, Silver, Lance, Gym Leaders, and Team Rocket) with zero map-transition flash and smooth fast-walk running.
- **Mega Encounter Tracker (`WORLD → MEGAS`):** Track all **46 Mega Pokémon** across Kanto & Johto (seen, caught, remaining, and weekly Sunday respawns).
- **Live Overworld Co-Op MP (`ONLINE → LOBBY`):** Join live Overworld Co-Op Multiplayer to see other online PokeFlower players and their follower Pokémon walking around Johto & Kanto in real time, with in-game battle & trade prompts.
- **Pokémon Quetzal 1-Tap Link Cable (`ONLINE → LINK`):** 2–4 player GBA Link Cable rooms over our Oracle Cloud relay plus Party-backed GTS, PokeStore, PokeLab, and Hoenn Leaderboard tracking.

---

### 🏦 PokeStore, PokeLab Studio & Generator

Manage, transfer, tune, and generate Pokémon across games using real in-game currency:

- **Cross-Game PokeStore:** Deposit and withdraw Pokémon between **HeartGold Reloaded (Gen 4)** and **Boundless Black 2 (Gen 5)** with automatic `PK4` ↔ `PK5` conversion and checksum handling.
- **PokeLab Studio:** Spend real in-game Pokédollars (`₽`) for Nature Mints, Hyper Training (`31 IVs`), EV Training/Reset, Poké Ball Swaps, Max Friendship, and Shiny Polish — validated by PokeFlower's built-in **PKHeX-style Legality Engine**.
- **PokeStore Generator:** Build custom legal Pokémon (species, level, nature, IVs, EV preset, Hidden Ability, Poké Ball, Shiny) for **`₽50,000 – ₽125,000`** deducted live from your save, with a sticky cost bar and automatic refund if PC boxes are full.

---

### ⚔️ Online Multiplayer & Competitive Play

PokeFlower expands the traditional Pokémon experience with online functionality.

- Native online battle support through the PFB1 protocol.
- Multiplayer support across Android, iOS, and supported handheld/emulator environments.
- Custom Wi-Fi Connection (WFC) infrastructure.
- Automatic Gym Clear team recording.
- Battle win tracking.
- Global and game-specific competitive leaderboards.

Supported multiplayer environments include DSperate, BananaDS, melonDS, and compatible hardware configurations.

---

### 🔄 Cross-Game Pokémon Trading

One of PokeFlower's major features is the ability to trade Pokémon between different Pokémon generations.

**Currently supported:**
- Pokémon HeartGold Reloaded (Generation 4)
- Pokémon Boundless Black 2 (Generation 5)

**Trading features include:**
- Global Trade System.
- Wonder Trade.
- Direct Link Trades.
- Cross-game Pokémon conversion.
- Automatic handling of supported species, forms, stats, moves, and text encodings.
- Received Pokémon are transferred directly into the destination game's PC storage.

PokeFlower handles the differences between Generation 4 and Generation 5 Pokémon data formats, allowing supported games to communicate with each other.

---

### 🪪 Trainer Card Studio

Create and customize your own trainer identity with the built-in Trainer Card Studio.

Inspired by PokeCharms-style trainer cards, this feature lets you build a personalized trainer profile that other players can see throughout the online ecosystem.

**Customization includes:**
- 4 Trainer Card templates: `HGSS`, `BW2`, `HOLO`, and `RETRO`.
- 12 elemental and regional themes.
- 9 trainer avatars.
- 10 trainer classes.
- 18 favorite-type badges.
- Custom trainer motto.
- Live Pokémon party sprites.
- Shiny Pokémon support.
- Badge progression and achievements.
- Battle and trading statistics.

Your Trainer Card automatically displays verified information from your connected game saves.

---

### 📱 Live Pokémon Companion

PokeFlower isn't just an emulator. It also provides a companion interface that reads information directly from supported games.

**Available companion features include:**
- Live Pokémon party information.
- Pokémon stats and details.
- Move information and type effectiveness.
- Expanded National Pokédex.
- Pokémon evolution information.
- Level-up learnsets.
- Item bag information.
- Repel HUD.
- Move Advice.
- In-game map and Pokégear information.
- Battle information and HUD.
- Full save editor functionality.

---

### 📖 Expanded Pokémon Support

PokeFlower includes expanded Pokémon data support for its compatible ROM hacks.

#### HeartGold Reloaded
- Expanded National Pokédex through Generation 9.
- Support for Pecharunt.
- Custom Pokémon forms.
- Custom stats and learnsets.
- Custom evolutions.
- Expanded move and item databases.
- Updated Fairy-type effectiveness chart.
- Custom Pokémon icon palettes.

#### Boundless Black 2
- Expanded 1,025-species National Pokédex.
- 18-type effectiveness chart.
- Expanded Unova and Johto maps.
- 1 MB save support.
- Live PC Box synchronization.

---

### ⚡ Gen1Recomp (Gen 1–3) & Mod Support

PokeFlower integrates native **Gen1Recomp++** support for vanilla US Generation 1–3 games alongside its built-in emulators:

- **Automatic Core Switching (`AUTO` / `RECOMP` / `EMULATOR`):** Supported vanilla US Gen 1–3 ROMs launch natively in Gen1Recomp++ automatically when available, while ROM hacks, DS, 3DS, and Wii titles stay on their emulator cores. Override globally in Settings or per game from the Library.
- **Library `RECOMP` Badge:** Eligible Gen 1–3 titles display a `RECOMP` badge right in your library so you can tell at a glance which core will run.
- **Gen 1–3 Mod Manager:** Browse and install mods from the official mod index or import local `.zip` mod packages, toggle per-game mods, and launch directly into Gen1Recomp++ with your selected mod loadout.

> Based on the Pokemon Gen 1 Recompilation Project by BOIS CLUB GAMES, LLC (https://github.com/bryanthaboi/gen1recomp)

---

### 🎮 Emulator Features

PokeFlower includes multiple emulator cores and quality-of-life improvements.

- DSperate.
- BananaDS.
- melonDS.
- Configurable emulation speed.
- 2× Battle Speed.
- Instant Text.
- Automatic Battle Text.
- Adjustable audio and sound-effect handling.
- Save management.
- Save editor integration.

---

### 🖥️ Multi-Platform Support & Auto-Updates

PokeFlower ships native builds across **4 platforms** with full online feature parity:

- **Android (`.apk`):** Built-in in-app auto-updater pulling releases directly from this GitHub repository (`com.pokeflower.hgreloaded`, installs alongside PokeDaisy).
- **iOS (`.ipa`):** Sideloadable via AltStore, SideStore, or TrollStore — includes an auto-generated AltStore/SideStore `source.json` attached to every release.
- **iOS 12 (Legacy `.ipa`):** Dedicated build for older iPhones and iPads.
- **Windows (`.zip`):** Standalone `PokeFlower.exe` with full Online Hub, GTS, Trade, PokeStore, Leaderboards, and Trainer Card parity.

---

## 🎮 Supported Games

| Game | Support |
| --- | --- |
| Pokémon HeartGold Reloaded | Full companion and online integration |
| Pokémon Boundless Black 2 | Companion and online integration |
| Other compatible DS games | Emulator functionality varies |

> **Important:** Some PokeFlower features depend on custom game modifications and are not available in vanilla Pokémon games.

---

## 📥 Downloads & Installation

Official releases can be found here:  
👉 [Download PokeFlower Releases](https://github.com/gamecorner-033/Pokeflower/releases)

### Android
1. Download the latest PokeFlower APK.
2. Install the APK on your Android device.
3. Load a supported Pokémon game.
4. Connect to the PokeFlower ecosystem and enjoy!

PokeFlower uses its own Android package identifier (`com.pokeflower.hgreloaded`), allowing it to coexist with the original PokeDaisy application.

### Windows
1. Download the latest Windows release.
2. Extract the ZIP archive.
3. Run `PokeFlower.exe`.
4. Load your supported game and save file.

### iOS
Unsigned IPA builds are available for sideloading through AltStore, SideStore, or TrollStore.
- **AltStore / SideStore Auto-Update Source:** `https://github.com/gamecorner-033/Pokeflower/releases/latest/download/source.json`
- Legacy **iOS 12** IPA builds are also included on every release.

### Nintendo 3DS
The included 3DS homebrew target supports Game Boy, Game Boy Color, and Game Boy Advance software, not Nintendo DS ROMs.

For HeartGold Reloaded and Boundless Black 2, use **TWiLight Menu++** with **nds-bootstrap**. Compatible save files can be transferred between supported environments and PokeFlower.

---

## 🌍 Community & Links

Join the community, follow development, and explore the projects behind PokeFlower.

- **PokeFlower GitHub:** https://github.com/gamecorner-033/Pokeflower
- **Discord Community:** https://discord.gg/A7yHJXAQbS
- **HeartGold Reloaded (HackDex):** https://www.hackdex.app/hack/hg-reloaded
- **Original PokeDaisy Project:** https://gitlab.com/pokedaisy/pokedaisy

---

## 🛠️ Development & Contributions

PokeFlower is an actively developed project built upon the foundation of PokeDaisy.

The project combines emulator development, game-data integration, custom ROM hack support, online infrastructure, and cross-generation Pokémon compatibility.

Contributions, bug reports, feature suggestions, and community feedback are welcome.

If you encounter a problem, please open an issue in the GitHub repository with:
- Your device and operating system.
- PokeFlower version.
- The Pokémon game you are using.
- A description of the issue.
- Relevant logs or screenshots, if available.

---

## 📜 Credits & Licensing

PokeFlower is distributed under the **GNU General Public License v3.0 (GPL-3.0)**.

This project would not exist without the work of the original PokeDaisy developers and the wider open-source emulation community.

**Credits:**
- **PokeDaisy:** Original application and foundational code.
- **PokeFlower:** Custom development, integration, expanded game support, online infrastructure, and additional features.
- **HeartGold Reloaded:** Custom Generation 4 Pokémon game project.
- **Boundless Black 2:** Custom Generation 5 Pokémon game project.
- **Gen1Recomp:** Based on the Pokemon Gen 1 Recompilation Project by BOIS CLUB GAMES, LLC (https://github.com/bryanthaboi/gen1recomp).
- **Third-party libraries and emulator cores:** See `NOTICE` and the applicable third-party licenses.

See the repository's `LICENSE` and `NOTICE` files for complete licensing and attribution information.

---

## ❤️ The Vision

PokeFlower is about bringing the Pokémon community closer together.

Different games, different generations, and different platforms shouldn't have to mean disconnected experiences.

By combining custom Pokémon games, companion functionality, online multiplayer, competitive rankings, and cross-generation trading, PokeFlower aims to create a connected Pokémon ecosystem where your adventures extend beyond a single game.

**One community. Multiple generations. One Pokémon ecosystem.**

Welcome to PokeFlower. 🌸
