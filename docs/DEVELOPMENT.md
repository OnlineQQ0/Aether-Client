# Developing Aether Client

This repository holds two programs: a client-side mod for Fabric 1.21.11, and a launcher that installs the game, the mods and the client itself.

| | Where | Built with | Output |
|---|---|---|---|
| Mod | repository root | Fabric Loom, Mojang mappings, Java 21, MixinExtras | `build/libs/aether-client-2.5.3.jar` |
| Launcher | `launcher/` | Kotlin, Compose Multiplatform, coroutines | `launcher/dist/Aether Launcher/Aether Launcher.exe` (2.14.4) |

The mod jar is bundled inside the launcher jar as `/client/aether-client-1.21.11.jar`, so the launcher installs it on its own. The launcher keeps everything in `~/AetherLauncher`: the game in `versions/1.21.11`, extra profiles in `instances/<name>`, settings in `launcher.properties`. Signing in to Microsoft happens in the game through In-Game Account Switcher; the launcher never stores passwords or tokens.

## Building

```bash
./gradlew build -q              # the mod
./gradlew -p launcher jar -q    # the launcher
```

The launcher app is packaged with jpackage from JDK 21 (run from `launcher/`):

```bash
jpackage --type app-image --name "Aether Launcher" --input build/libs --main-jar aether-launcher.jar \
  --main-class dev.aether.launcher.Launcher --icon icon.ico --dest dist --runtime-image build/runtime \
  --java-options "-Dfile.encoding=UTF-8" --app-version X.Y.Z
```

To update an app that's already packaged, replacing `app/aether-launcher.jar` is enough; the exe and shortcuts keep working. Files in `dist` are locked while the launcher or a game started from there is running.

`launcher/build/runtime` is a trimmed Java runtime made from JDK 21 (currently Eclipse Temurin 21.0.13.1). Both the launcher and the game run on it, so its version is the player's Java version. Don't go below 21.0.13.1: earlier builds have the Base64 decoder hole (Java4Shell, CVE-2026-114938) that a server can reach through a server-list icon.

```bash
jlink --module-path <jdk>/jmods --add-modules ALL-MODULE-PATH --strip-debug --no-header-files --no-man-pages --generate-cds-archive --output build/runtime
```

### Installer

`python launcher/installer/build_installer.py X.Y.Z` builds `launcher/dist/AetherLauncherSetup-X.Y.Z.exe`. Windows' own IExpress wraps the zipped app, `install.ps1`, `uninstall.ps1` and the setup window's pictures and fonts into one exe that unpacks silently and runs `install.ps1`. The setup window is WPF straight from PowerShell: a borderless rounded window over the launcher's night sky (`installer/setup-bg.png`), the logo, the install folder, two switches (a desktop shortcut, start when done), a progress line and the primary button with the flowing violet edge. Unpacking runs in a separate runspace so the window stays responsive. When the app is already installed, the button says Update. Two chips in the top corner pick Russian or English for the window and for the launcher: the default is the language already saved in `~/AetherLauncher/launcher.properties`, otherwise the Windows language, and the choice is written there as `language` when the install finishes. The uninstaller speaks the same language. It installs for the current user into `%LOCALAPPDATA%\Programs\Aether Launcher` with a Start menu shortcut and an entry in Installed apps, and never touches the game folder. IExpress can't handle paths with spaces, so the build happens in `~/.aether-installer-build`. With `AETHER_SETUP_TEST=<folder>` set, the installer installs there on its own, without shortcuts or registry entries. The file isn't signed, so SmartScreen shows a warning.

### Releases and updates

`python launcher/installer/release.py X.Y.Z` (after building the mod and the launcher with `version` set to the same number in `launcher/build.gradle`) puts the new jar into the packaged app, builds the installer and fills `launcher/dist/release-X.Y.Z/` with what goes on the GitHub release `vX.Y.Z`: the installer, `aether-launcher.jar`, `update.json` (version, the jar's address, size and sha256, the Java version it needs) and `update.json.sig`.

The signature is Ed25519, made by `installer/Sign.java` with a private key kept outside the repository (`~/.aether-release/update-key.pk8`; `java Sign.java keygen <folder>` makes a new pair). The public key is built into `Updater.kt`. An installed launcher checks `releases/latest/download/update.json` five seconds after start and then every six hours, and only takes an update whose signature matches and whose jar matches the signed size and checksum, so neither a tampered download nor a stolen GitHub account can push code to players. A newer release shows as an Update button at the bottom of the sidebar. The client mod is inside the launcher jar, so one jar updates both. Windows won't replace a running jar, so the launcher writes `aether-launcher.jar.new`, starts a hidden PowerShell that waits for it to exit, swaps the file and starts it again. If a release needs a newer Java than the installed runtime, the button opens the release page for the installer instead. Losing the private key means installed launchers can't be updated anymore except by the installer.

### Launcher flags

| Flag | What it does |
|---|---|
| `--run <nick>` | starts the game without the launcher window; prints `pid N`, then `GAME IS UP` |
| `-Daether.profile=<name>` | the profile for `--run` |
| `--prepare` | only downloads libraries and assets |
| `--analyze file.jfr` | summarizes a Java Flight Recorder file |
| `--shot file [tab or project id]` | renders the window to an image and exits |
| `--new-profile <name> [light]` | creates a profile |
| `--update` | installs a newer signed release and restarts into it |
| `--export`, `--import` | a profile to a file and back |

## How the mod is put together

The code lives in `src/main/java/dev/aether`: `module/` (the module base and `ModuleManager`), `modules/` (the features), `mixin/`, `ui/` (menus, screens, drawing), `util/` and `config/`. A module is registered in `ModuleManager`, its mixins go into `aether.mixins.json`, and its texts into `assets/aether/lang/ru_ru.json` and `en_us.json` (both cover every key; the game's language picks one). Russian words left in the Java code are patterns for reading server messages, not interface text.

In 1.21.11 `ResourceLocation` is called `Identifier`, and a `Style` font is set with `FontDescription.Resource`. Loom puts the game's sources in `.gradle/loom-cache/minecraftMaven/.../*-sources.jar`.

### Features

| Feature | How it works | Files |
|---|---|---|
| Armor recolor | vanilla armor is recolored to match the pack while textures load | `util/ArmorRecolor`, `mixin/TextureContentsMixin` |
| Motion blur | blur along the camera's movement: from the depth and the matrices of two frames, each pixel finds where it was last frame, and the image is blurred along that path (16 jittered samples). Old frames are never blended in, so the picture doesn't lag behind a turn. The trail covers the movement of `strength × 2.5 ms`, independent of FPS. The pass runs right after `LevelRenderer.renderLevel`, while the depth buffer still holds the world, so the hand, HUD and menus stay sharp. The game creates the parameter buffer read-only, so it's swapped for our own through `PostPassAccessor` | `modules/MotionBlur`, `mixin/GameRendererMixin`, `post_effect/motion_blur.json`, `shaders/post/motion_blur.fsh` |
| Clean screen | effect icons, our own particles, and optionally hiding blindness and darkness | `modules/CleanScreen` |
| Effect timers, TPS, ping | `ItemHud` HUD elements. TPS is counted from time packets; "server not responding" shows after three of them and a pause longer than 2.5 s, and resets when a proxy moves you between servers. The ping graph is 12 bars drawn as rectangles, because the HUD font has no block characters | `modules/ItemHud`, `util/ServerLag` |
| Fog and sky | custom fog; a sky with the Milky Way, nebulae, an aurora and clouds | `modules/CustomFog`, `modules/CustomSky`, `util/SkyDome` |
| Loot highlight and item physics | size and a beam on dropped items; items settle softly over 7 ticks (the landing moment is kept in `LANDINGS`) | `modules/LootHighlight`, `modules/ItemPhysics`, `mixin/ItemEntityRendererMixin` |
| Enchantment and effect icons | an icon in front of the tooltip line; effect icons come from the `gui` atlas, so they follow the resource pack | `modules/EnchantIcons`, `font/ench.json` |
| Held item view | offset, size, swing speed (only on your own screen), a lower shield, no bobbing; separate sizes for swords and for tools, since packs often draw them larger than everything else | `modules/ViewModel`, `mixin/ItemInHandRendererMixin` |
| Cape | our cape is only visible to the player wearing it, and elytra use the same picture. The flexible cape is drawn as 16 strips instead of `CapeLayer.submit`, and the wave follows `ageInTicks` | `modules/Cosmetics`, `util/FlexCape`, `mixin/CapeLayerMixin` |
| Discord status | no library: the `discord-ipc-N` named pipe, a handshake and `SET_ACTIVITY`. The module ticks on its own through `ClientTickEvents`, because client modules only tick inside a world | `modules/DiscordStatus`, `DiscordIpc` |
| Packet log | the Packets page in the menu: the last 4000 packets plus a separate list of 600 commands and chat messages, with filters, search and export to `logs/aether-packets-<time>.txt`. Only commands and chat messages can be sent from it | `util/PacketLog`, `mixin/ConnectionMixin` |
| Auto Input | timed clicks and held keys, switched off for listed nicks | `modules/AutoInput` |
| Server shortcuts and auto reconnect | a shortcut is recorded by walking through a lobby menu once: the item that opens the menu (its look and name) and the entries clicked (by name). After a reconnect, Auto Reconnect replays the last shortcut that took you somewhere on that server (`ServerShortcuts.routeFor`). With "Go back if sent to the hub" on, the shortcut is replayed when the world changes and the hub's menu item has been in the hotbar for 4 s. Neither reconnecting nor going back has an attempt limit; they're meant to run with nobody at the computer. The first three tries in a row use the set pause, after that it doubles up to 30 s, and a visit longer than a minute resets the count. Auto Reconnect reads why the connection ended from the disconnect screen (`DisconnectedScreenAccessor`): it won't go back after a ban or when the same account logs in elsewhere (the `multiplayer.disconnect.banned*` and `duplicate_login` translation keys, or words in the text; "blocked" next to "wait", "too fast" or "bot" counts as an antibot, not a ban), and after a kick for refusing the resource pack it rejoins with the pack accepted. While you're on a server, or on your way back, the client keeps `config/aether/session.json` (the server, the resource pack answer, the last shortcut; refreshed every 30 s). If the game ends without quitting (a crash, or the launcher's watchdog restarting it), the next start with a file younger than 5 minutes goes straight back and replays the shortcut ("Back after a game crash"). The file is removed on quitting, going back to the menus, "Stay here", a ban, and the launcher's Stop button, which ends the process without a proper quit. A full game mode is retried with a pause. Every shortcut has its own "Server resource pack" checkbox: joining by shortcut or reconnecting answers the pack prompt by itself; a plain reconnect keeps the answer given in the server list. Menu Navigator uses the same machinery: its one route is recorded with a button just like a shortcut, kept in the same `shortcuts.json` (`navigator`), and started when the hub item shows up in the hotbar (2 s after the world changes) or on a key | `modules/ServerShortcuts`, `modules/AutoReconnect`, `modules/MenuNavigator` |
| Auto login | on servers with their own login (`/login`), the password is remembered the first time you log in by hand (`/login`, `/l`, `/register`, `/changepassword`) and typed for you when the server asks (at most twice per world, 15 s apart; it never registers for you). The password is encrypted with Windows DPAPI for the current user, with the computer's `MachineGuid`, the server and the nick mixed into the key, so `config/aether/logins.json` is useless on another computer. It's only ever sent to the server and nick it was saved for, and a password the server rejects is forgotten. Whether a server message asks to log in is decided by `LoginPrompt`: a message that names `/login` is a login prompt even when it also mentions registering (some servers greet with "this account is already registered … /login password"), and one that only asks to register is left alone. Commands carrying a password never reach the chat history (the up arrow), `command_history.txt` (older entries are cleaned out at startup) or the packet log (which shows `/login •••`). Exporting a profile skips `logins.json` and `session.json`. Saved passwords are listed in the module settings, where they can be removed | `modules/AutoLogin`, `util/LoginVault`, `mixin/ChatComponentMixin`, `mixin/CommandHistoryMixin` |
| Instant replay | keeps the last 15–300 s of play on disk and saves them to `Videos/Aether` as mp4 when you press F8. The frame is taken from the game itself just before it's shown (`ReplayFrameMixin`, before `blitToScreen`), HUD and menus included, other windows never, even in true fullscreen. Reading the frame back from the GPU is asynchronous (`copyTextureToBuffer` with a callback, two buffers in turn), and a writer thread feeds ffmpeg exactly 60 or 120 frames a second, repeating the last one when the game draws fewer. ffmpeg encodes on the GPU (NVENC, then AMF, Quick Sync, and the CPU as a last resort — whichever passes a one-second test) into a ring of two-second MPEG-TS pieces in a temp folder. Saving waits for the current piece to finish, copies the pieces it needs and joins them without re-encoding. A new window size, frame rate or quality starts a new ring, and recording stops in eco mode. The launcher downloads ffmpeg only when asked: a client with replay on and no ffmpeg leaves `aether-wants-ffmpeg` in the game folder, and on the next start `Game.prepare` downloads the pinned 9.1 build (gyan.dev), checks its sha256 and keeps just `ffmpeg.exe` and its license in `~/AetherLauncher/tools/ffmpeg`. In the dev client with no frame cap, recording took the frame rate from 539 to about 495 FPS, about the same at 30 and 60 recorded frames a second. With "Game sound" on (the default), the game's own sound goes in as well: Windows process loopback (Windows 10 version 2004 and newer) hands over what this process plays and nothing else on the computer, so Discord and music stay out. Windows only offers it through COM, so `GameAudio` calls the few interfaces it needs by their table slots through JNA and builds the one callback object Windows wants. The sound arrives as 48 kHz 16-bit stereo; the writer cuts exactly a frame's worth of it with every frame (800 samples at 60 fps), so picture and sound can't drift apart, pads with silence when there's nothing and drops what's more than 0.1 s behind. The slices reach ffmpeg over a local socket from a thread of their own (ffmpeg reads the start of the picture before it connects for the sound, so one thread for both would wait on itself) and are encoded as AAC; saving moves them into the mp4 without re-encoding (`aac_adtstoasc`). Where process loopback isn't available, recording goes on without sound | `modules/InstantReplay`, `util/ReplayRecorder`, `util/GameAudio`, `mixin/ReplayFrameMixin`, `Game.ffmpeg` |
| Notifications | client messages (`Notify.show(kind, text)`) appear as small dark glass panels at the edge of the screen: the kind's icon, wrapped text, up to four at once. They slide 10 units in from their side of the screen, stay 5 s (configurable) and fade out. Their place is the `notifications` HUD element, moved in the HUD editor like the rest; by default it sits on the left under the counters, away from the screenshot preview. For each kind (friends, totems, events, screenshots and replays, server, client) the Notifications module picks the edge, the chat, both or nowhere. Without the module, or with the HUD off, everything goes to the chat. The screenshot line with buttons stays in the chat, where the buttons can be clicked | `util/Notify`, `modules/Notifications`, element in `modules/ItemHud` |
| Game window | the title reads "Aether · nick · profile". The nick comes from the current session, so switching accounts in game changes the title too, and the profile arrives from the launcher in `-Daether.instance`. Any `Window.setTitle` call, including from mods like CustomWindowTitle, gets this title. The window and taskbar icon is the launcher's mark with inverted colors (gradient square, dark mark) so the game and launcher are easy to tell apart; `branding/make_game_icon.py` draws it. In fullscreen GLFW minimizes the window on any focus loss, and Print Screen used to hide the game under the snipping overlay. That auto-minimize is off (`GLFW_AUTO_ICONIFY`), and the game minimizes itself only if something other than a screenshot tool comes to the front (the list is `GameWindow.CAPTURE_TOOLS`). Focus loss in fullscreen and the decision to minimize are logged as `Aether window:` lines | `util/GameWindow`, `mixin/WindowMixin`, `textures/window/` |
| Eco mode and minimized windows | a minimized window draws no frames at all (vanilla draws ten a second there and just doesn't show them). The launcher turns eco mode on with an `aether-eco` file in the profile's game folder, which the client checks once a second. In eco mode the game stays on the server and ticks normally (auto reconnect, shortcuts, returning to the mode, Menu Navigator and Auto Input all keep working), but the game loop runs 10 times a second and draws one frame a second without the world (HUD and screens on black, "Eco mode" in the middle, "eco" in the window title), and none at all while minimized. Sound goes off, render distance drops to 2 (the server sends fewer chunks; chunks still tick by the server's simulation distance, so farms next to the player keep working), particles go to minimal, and the process gets below-normal priority and Windows efficiency mode (EcoQoS). Modules aren't switched off: everything heavy in them is drawing, which no longer happens. The previous settings are saved to `config/aether/eco-restore.properties` before the first change, so they come back even after a crash or closing the game in eco mode: a start without the flag applies and deletes the file, and a restart with the flag (the watchdog) doesn't overwrite it. The graphics preset is restored as a value without being applied (`OptionInstanceAccessor`). The resource reload screen is always drawn, because the reload finishes from its rendering | `util/EcoMode`, `mixin/MinecraftFrameMixin`, `mixin/GameRendererEcoMixin`, `mixin/FramerateLimitTrackerMixin` |
| Account on the multiplayer screen | a chip with your head and nick in the top right corner, to the left of other mods' buttons there (ViaFabricPlus). With In-Game Account Switcher it opens the account list, and IAS's own text line over the title is switched off (in memory only, never written to its settings) | `ui/AccountChip` |
| Protection | see Security | `modules/Protection`, `util/ClientGuard` |

The client has three themes and no color editing: Aether (the default, the blue-black of the night sky), Dark (neutral graphite) and Light, all with the Aether violet as the accent (`Theme.Base`, `Theme.accent`). Older settings fold into them: light stays light, graphite becomes Dark, everything else becomes Aether. Panel opacity, corner radius, menu size and the main menu picture are still adjustable.

Settings live in `config/aether/`; per-server profiles are in `ConfigManager.serverConfigs`.

### Main menu and loading screens

The sky of the main menu and the loading screens is alive: a separate aurora band, `textures/menu/aurora_band.png` (drawn by `branding/make_aurora.py`, seamless horizontally), drifts over the painted aurora. `LoadingArt.aurora` draws it as narrow vertical strips, each lifted by a slow wave of its own place along the band, so the curtains ripple while the band drifts sideways; a second, fainter copy drifts the other way. The launcher draws the same thing (`Night.kt`).

`ui/AetherTitleScreen` replaces the main menu; next to the buttons there's a Quick Join panel with server shortcuts that narrows when space runs out.

The loading screens are drawn in `ui/LoadingArt`:

- startup and resource reloads (`LoadingOverlayMixin`): the main menu's sky and mountains, the mountain layers rising at different speeds, twinkling stars; the mark rises into place, then the letters of AETHER come in one by one (pieces of a single `loading_logo.png`, letter boundaries in `LoadingArt.LETTERS`), with a progress line underneath. The sky layers and the aurora band are loaded from the jar under their own names (`aether:loading/*`) once at startup, and the main menu draws the same textures, so its first frame reads nothing from disk. The animation clock advances at most 100 ms per frame, so when the game holds the render thread for half a second (that's how it applies loaded resources), the splash picks up where it was instead of jumping. While loading, a background thread warms up the menu fonts and icons and runs Java2D once (`Tex.warmUp`); otherwise the first menu frame spent about 0.1 s on that. The line follows real progress over time (`LoadingArt.Follower`) rather than vanilla's per-frame smoothing, which lagged badly; when loading is done it runs to the end in 250 ms and only then fades. At that point the mod's resources aren't loaded yet, so pictures are registered as `LoadingArt.JarTexture` and read straight from the jar, and no fonts are used on that screen. `branding/make_loading_logo.py` draws the logo picture;
- joining a world (`LevelLoadingScreenMixin`): a caption and the same line instead of the chunk map; the game only moves progress on ticks, so the line catches up over time here too;
- connecting to a server (`ConnectScreenMixin`): a caption and a gliding segment.

The glowing part of the line is drawn in real screen pixels with partly covered edges; in GUI units its end would jump 2–3 pixels at a time.

### Built-in resource pack

`aether:aether_pvp` (`src/main/resources/resourcepacks/aether_pvp`, format 75), the "Obsidian" style: 16×16 icons for swords, pearls, apples, totems, potions and armor; 40 3D models for items and tools; 40 18×18 effect icons. The netherite "Eclipse" sword is flat, and its in-hand position is set in the model's `display`.

### Item editor

Opens with I. Sections on the left, the section's content in the middle, the item with a live tooltip on the right.

- Edits go to a copy of the item, `work`, with the original kept in `original`; every change goes through `edit(...)` and onto the undo stack.
- Input fields are made with `box(id, value, ..., setter)` and show the item's value while unfocused, so undo updates every field by itself.
- Sections are listed in `Section`; a new one needs a method, a branch in `drawSection` and an `aether.ui.ed.section_<name>` key.
- In creative mode the item is applied with a creative inventory packet; in survival the editor shows the data and copies a `/give` command.
- `util/ColorText` parses colored text (`&c`, `&l`, `&#rrggbb`, gradients); the collection is kept in `config/aether/items.json` as `/give` commands.

### Training arena

Separate from the Training Bot module (a dummy that only exists on the client), the arena is its own single-player world, `saves/aether-arena` (flat, no structures), where bots fight like real players. It opens from the crossed swords icon in the main menu, the Arena button in the pause menu while inside, and the `/arena` command. `ui/ArenaScreen` picks the style, map, number of bots (1–4) and difficulty; settings are in `config/aether/arena.json` (`arena/ArenaSettings`). Inside the arena, Apply starts a new round with the new settings, and the score resets when the style or map changes.

**Kit layout.** The Layout button (outside the arena it opens the world first) hands out the chosen style's kit and opens the inventory; while it's open there's no damage and the bots stand still. When you close it, `Kits.layoutOf` records which kit slot each of your stacks came from (`{to, from, count}`, so split and merged stacks are remembered too), the layout is saved in `arena.json` per style, and the round starts. `Kits.give` lays the kit out accordingly; anything the layout doesn't cover (the kit changed) goes to its own slot or a free one. Bots get the kit in the default order. The client opens the inventory itself (`Arena.tickLayout`), and closing it is sent to the server, which waits two ticks so the window close and the cursor stack both arrive.

The code is in `src/main/java/dev/aether/arena`:

| File | Responsible for |
|---|---|
| `Arena` | integrated server events (tick, `ALLOW_DAMAGE`, `ALLOW_DEATH`, stop), creating and opening the world, the pause menu button, `/arena` |
| `ArenaSession` | rounds on the world's server: game rules, a 3 s countdown, the fight, 2.5 s of results, then rebuilding the arena and handing out gear |
| `ArenaMaps` | a 29×29 arena at the origin, rebuilt every round; a barrier up to height 26 sits over the walls |
| `Kits` | identical gear for the player and the bots, per style |
| `ArenaBot` | a bot: a `ServerPlayer` on a connection that goes nowhere |
| `BotBrain` | the bot's behavior on every server tick |

**The bot.** `ArenaBot.join` creates a `ServerPlayer` and calls the normal `PlayerList.placeNewPlayer` with a `Nowhere` connection that drops everything sent to it. So the client sees the bot as a player with a skin (the default skin for its UUID; each slot has a fixed UUID), in the player list, with real damage, armor, shields and totems. Nobody sends the bot's movement, so it calls `doTick()` after `tick()` itself, the way the network handler does for a real player, and `BotBrain` sets `xxa`, `zza`, jumping, sprinting and rotation. Three mixins: `ServerGamePacketListenerInvoker` marks the bot's "client" as having loaded the world (otherwise it can't be hurt for the first 3 s); `ArenaKnockbackMixin` keeps the player's knockback on the bot (vanilla `causeExtraKnockback` sends it to the player's client and resets the velocity on the server); `ArenaJoinMessageMixin` hides "Bot1 joined the game" from the chat.

**Death.** The killing blow is caught in `ALLOW_DEATH`. A totem in hand works as usual. The player gets their health back at once and the round is lost. A bot stays at zero health: the client plays the death animation, `ArenaBot.tickDeath` keeps the body for 20 ticks, then a puff of smoke and the bot disappears from clients (`ServerChunkCache.removeEntity`). Next round it's back at the start and tracked again, so the client gets a fresh entity with no leftover animation. During the countdown and the results there's no damage. Hunger stays full without saturation, so health regenerates slowly.

**Behavior (`BotBrain`).** The bot sees the player with a reaction delay (a queue of snapshots `reactionMs / 50` ticks long), turns toward them at a limited speed with a wandering aim error, and only hits if its line of sight crosses the player's hitbox within reach, so poor aim really misses. Difficulty is set by `ArenaSettings.Skill`: presets Easy, Medium, Hard and Master, and moving a slider switches to Custom. The Dummy preset turns behavior off: the bot stands still and only turns to face the player, but takes damage, armor and knockback as usual.

| Setting | What it changes |
|---|---|
| Reaction | perception delay, 50–600 ms; it's also how fast the bot puts a totem back in the off hand |
| Aim | error spread and turn speed (12–60° per tick), leading the player's movement |
| Hit timing | how charged a hit it waits for (0.5–1.0), chance of jump crits; in spam style, 5–14 clicks per second; how fast it uses crystals and mace launches |
| Strafing | strength and unpredictability of sideways movement, jumps when closing in |
| W-tap | chance of letting go of forward for 1–2 ticks after a hit, so the next one is a sprint hit again |
| Shield | chance of raising the shield when the player is close with a full charge and its own hit isn't ready |
| Healing | the health threshold, 4–12 points, for a golden apple or healing potion (it saves enchanted apples for really low health), and the time to move potions into the hotbar |
| Dodging | chance of backing off from a charged player, a player falling from above with a mace, or crystals nearby; backing off while eating; using fewer crystals near itself at low health |

Styles and kits (`Kits`). The kits and their layouts follow the MCTiers tier-test kits as PvP Club shows them (mcpvp.club/tiertest): "Sword and shield" is Axe, "Spam" is Sword, "Crystals" is Vanilla, "Mace" is Mace, "Potions" is Pot, "Netherite pot" is Netherite OP, and "SMP" and "UHC" are the same names; "OP" is the OP kit of duel servers. Style chips on the arena screen wrap onto a second line.

- "Sword and shield": diamond armor, diamond sword and axe, a bow, a loaded crossbow, 5 arrows, a shield. Against a raised shield the bot switches to the axe, which disables it.
- "Spam": diamond armor (Protection IV/IV/III/III, Unbreaking III) and a diamond sword. Base attack speed is 1024, so hits don't charge, like before 1.9; other styles set it back to 4.
- "Crystals": netherite armor with Blast Protection IV on the leggings and boots; in the hotbar a sword, pearls, apples, obsidian, crystals, anchors, glowstone, a crossbow and a totem; in the inventory six stacks of pearls, 12 totems, an axe, a pickaxe, spare apples, obsidian and crystals, XP bottles, slow falling arrows and a shield; a totem in the off hand. The bot places a crystal on obsidian or bedrock at the player's feet and hits it; if there's no such block, it places obsidian next to the player.
- "Mace": netherite armor with Protection IV, boots with Feather Falling IV; in the hotbar a sword, an axe, pearls, apples, elytra, wind charges, two maces (Breach IV; Density V and Wind Burst) and a shield; in the inventory pearls, splash Strength II and Speed II potions, a shulker box with more of them, wind charges and a totem; a totem in the off hand. The bot jumps, throws a wind charge under itself, hovers over the player in the air and hits with the Density mace on the way down.
- "Potions": diamond armor with Protection IV, a Sharpness V sword, 8 splash Healing II potions in the hotbar, in each inventory row 6 Healing plus Strength II, Speed II and Regeneration, and 5 steaks in the off hand. The bot throws potions at its feet and refills the hotbar from the inventory.
- "Netherite pot": netherite armor with Protection IV, a sword with Sharpness V and Fire Aspect II; in the hotbar 5 splash Healing II, Strength II, Speed II and a totem; in the inventory 17 more Healing, 4 each of Strength and Speed, XP bottles and a totem; golden apples in the off hand. The bot heals with potions, keeps Strength and Speed up and holds a totem in the off hand (the apples move to the inventory then).
- "SMP": fully enchanted netherite armor, two netherite swords (the second with Knockback), an axe, pearls, apples, XP bottles, 12 splash Strength II, 12 Speed II, 3 Fire Resistance, a totem and a shield in the off hand. The bot keeps Strength, Speed and Fire Resistance up, eats apples, blocks with the shield and takes the axe against a shield.
- "UHC": diamond armor (Protection III/II/II/III), a Sharpness III sword, an axe, golden heads (they look like a golden player head, with a texture from the open TheSilentPro/heads catalog; inside they're golden apples with Regeneration II for 9 s, so right-clicking the ground eats the head instead of placing it), 8 golden apples, water and lava buckets, a loaded Piercing crossbow, a bow, 10 arrows, a pickaxe, planks, cobwebs and a shield. Natural regeneration is off in this style (`NATURAL_HEALTH_REGENERATION`); only apples and heads heal.
- "OP": fully enchanted netherite armor (Protection IV, Mending, Unbreaking III and the slot's own enchantments), a Sharpness V netherite sword without Fire Aspect, 5 stacks of ender pearls, golden apples in the off hand and inventory, and every other slot alternating splash Strength II and Speed II. No healing potions and no totems. The bot keeps Strength and Speed up and eats apples from the off hand.

In every style with pearls the bot throws one in an arc when the player is more than 10 blocks away. In "Crystals", "Mace" and "Netherite pot", after a totem pops the bot takes a new one into the off hand after its reaction time; whatever was there stays in the inventory.

Maps: "Platform", "Pillars" (four 2×2 pillars and a low block in the middle), "Obsidian" (obsidian floor and walls for crystals) and "Steps" (a three-level hill for the mace).

## The launcher

The launcher is all Kotlin, with the interface in Compose Multiplatform (drawn with Skia on the GPU). The code is in `launcher/src/main/kotlin/dev/aether/launcher`:

| File | Responsible for |
|---|---|
| `Launcher.kt` | entry point, service flags, single instance (port 45781 on localhost), the window |
| `LauncherState.kt` | everything except drawing: settings, running games, the watchdog, profiles, Discord status, crash reports |
| `ConsoleState.kt` | game output and launcher messages; the Modrinth catalog state |
| `LoadPage.kt` | the Load page: measuring running games and their eco mode |
| `Shell.kt` | the window: background, the sidebar with its sections, page transitions, splash |
| `Night.kt` | the living night sky of the window and splash: sky and mountain layers, drifting aurora, twinkling stars |
| `Controls.kt`, `Theme.kt` | buttons, toggle, field, list row, menu; colors, fonts, easing curves |
| `*Page.kt`, `Pages.kt` | the pages; project descriptions from Markdown are drawn node by node with commonmark |
| `Game.kt` | preparing libraries and launching the game |
| `Installer.kt` | installing and updating mods, with a backup in `aether-backup/<date>` |
| `Modrinth.kt`, `Images.kt` | the catalog, mod versions, cached images from the web |
| `ProfileFile.kt`, `Profile.kt`, `Prism.kt`, `DiscordIpc.kt` | profile files, JFR analysis, reading Prism Launcher lists |

The sections (`Tab`) are listed down the sidebar under the version card, in groups split by a thin line: play; mods, catalog, resource packs, shaders; worlds and screenshots; console, load, settings (`Shell.SECTIONS`). Rows are 32 units apart, and a single highlight for the whole list slides to the chosen section. There are no tabs across the top: ten of them in a row ran into the window buttons.

The launcher speaks Russian and English. Texts sit in the code as pairs, `tr("Играть", "Play")`, so each keeps its context and template values; `Lang.english` is Compose state, so switching on the Settings page redraws everything at once. The first start follows the Windows language, the choice is saved as `language` in `launcher.properties`, and `-Daether.lang=en|ru` overrides it for one run (screenshots). Numbers follow the language too (`Lang.locale`). The Settings page shows the launcher version (`Updater.current`, from the jar manifest) and the bundled client version (`Updater.client`, read from the bundled jar's `fabric.mod.json`). The JFR summary (`Profile.kt`) stays Russian.

`LauncherState` keeps its state in Compose snapshots (`mutableStateOf`). Background work runs on coroutines: a user action (`run`) runs in `runInterruptible(Dispatchers.IO)`, one at a time, and the Cancel button next to the status line stops it, interrupting the thread along with any download or wait. Loading things to show (`load`) doesn't block the buttons. `revision` goes up whenever something on disk or in the running games may have changed, and pages reread their lists. The mod list is read in the background (`produceState`); reading dozens of jars used to hold up the page change.

A profile is a separate game folder with its own mods and settings; libraries and assets are shared. Profiles show as chips above the buttons: the chosen one is highlighted, a running one has a green dot, and the main button of a running profile turns into Stop. A game closed with that button counts as closed normally, even with a non-zero exit code. Rare profile actions live in a menu (`MenuButton`) that closes on a second press, a click elsewhere or Esc. "New, a copy…" opens a row of profile chips under the buttons, the current profile already chosen: the new profile gets the mods, resource packs, shaders and settings of the one picked there (`Installer.createProfile(name, light, source)`). Per-profile settings are written to `launcher.properties` with an `@<name>` suffix. The launcher watches for a crashed game and restarts it (up to 5 times in 15 minutes), and can start profiles one after another.

The Load page (`LoadPage.kt`) shows every game started from the launcher: its share of the whole CPU, the busiest GPU engine and memory, plus an "All games" row with the totals when two or more are running. Each row has an eco mode toggle, and the "All games" row switches them all. CPU time comes from `ProcessHandle`; memory and GPU come from Windows counters (`Get-Counter`, `Get-Process javaw`), printed once a second by a single PowerShell process (`LoadMeter`) that lives while the page is open and exits on its own if the launcher goes away. Eco mode is also in the Profile menu, for the chosen profile or all running ones. The launcher only adds and removes the `aether-eco` file in the profile's game folder (`LauncherState.ECO_FLAG`); the client does the rest. A game chip in eco mode shows a green ring instead of the green dot. The file stays when the watchdog restarts a crashed game, and goes away when the game is closed or started again normally.

Before starting the game, `Game.trueFullscreen` marks its `javaw.exe` with the Windows compatibility flag `DISABLEDXMAXIMIZEDWINDOWEDMODE` (`HKCU\...\AppCompatFlags\Layers`, keeping any flags already set for that file). Without it Windows shows a fullscreen game through the desktop compositor, much like a borderless window; with it the game is either windowed or truly fullscreen.

The Worlds page enters a world with `-Daether.world=<folder>`: the client opens it from the main menu itself. The standard `--quickPlaySingleplayer` opened the world too early, and XaeroLib crashed the integrated server.

With "Minimize to tray" on (the default), the minimize button hides the window in the notification area; click the icon, choose Open, or start the launcher again to bring it back.

There are two kinds of buttons (`AetherButton`; in the client, `Draw.auroraButton` and `Draw.glassPlate`). The primary one is dark, with violet colors flowing around its edge (the accent, lilac and deep violet): the color at each point depends on its angle from the center, one full turn in six seconds. In the launcher a Skia shader draws the edge from the sky's clock (`LocalSky`), so it costs no extra frames and stops along with the sky when the window loses focus; in the client the edge is built from short gradient segments in real screen pixels (`gradientEdge`), and each corner takes the color of its middle. Every other button, text field and switched-off toggle is a rounded plate of dark glass (a dense dark base, a faint light fill, a sheen over the top half and an outline); on hover or focus it brightens and the outline gives way to a violet edge that fades toward the bottom right. Selected things (a section, a profile chip, a catalog category, a filter, the menu item under the pointer) and a switched-on toggle are a dark violet plate with the same edge and a soft glow (`selectedPlate`). There's no blue and no corner marks on controls; they looked cheap. The game's GUI renderer groups what's drawn into layers and sorts each layer by how things are drawn, so a hairline edge or a switch knob drawn in the same layer as the plate under it could end up beneath it (a primary button lost its bottom edge at some menu scales); `gradientEdge` and the switch knob start a layer of their own (`nextStratum`). The switch knob is a single colour. In the client the plate's fill is drawn in a single layer and the sheen follows the rounding row by row, because at fractional scales overlapping translucent pieces left squares in the corners. `Draw.eased` keeps the hover animation per element key. A menu (`MenuButton`) is a nearly opaque dark glass panel, and its button stays lit while it's open. List rows (`ListRow`), screenshot tiles and the console background are the same dark glass, and the version card in the sidebar is a selected plate. In the client, module cards, rows, chips, fields and dropdowns are drawn the same way; `Draw.selection` draws the selected plate, and anything floating over the page (open lists, menus, tooltips, toasts) uses `Draw.menuPanel`. In the client's Light theme (`Theme.light()`) the glass turns white: plates are white over the background with a dark outline instead of a light one, the selection is white with a hint of violet under the same edge, floating panels and the primary button are white with dark text, and the menu panel is nearly opaque and doesn't fade toward the right edge, since over the night sky it would otherwise turn greyish violet. The same theme reaches the rest: labels on the primary button take the theme's text color (dark on the white button), the game's own buttons (pause menu, options, other mods) get a dark label without a shadow (`WidgetStyle.label`), and HUD groups that have a background turn into white glass at least 85% opaque with dark text and warning colors a third darker (`ItemHud.draw`); a group without a background keeps white text with a shadow, which is what reads over the world. The main menu's wordmark sits on the night sky in every theme, so it stays white. A slider is a dark groove, the filled part goes from the accent violet to lilac, and the knob is a light rounded rectangle.

The window is opaque: a transparent Windows window copies every frame through the CPU, and with a living sky that caused stutters and jerky dragging. Windows 11 itself rounds the corners (`DwmSetWindowAttribute`, `DWMWA_WINDOW_CORNER_PREFERENCE`, through JNA); on Windows 10 they're square.

The sky updates on a timer 30 times a second, and only while the window has focus (`skyClock`): waiting for every frame with `withFrameNanos` made the window redraw constantly. The sky and mountain layers are pre-flattened into two window-sized images (`Night.flattened`), and a Skia shader draws the aurora between them in a single pass. The top of the page has a darkening gradient so labels don't blend into the aurora. Measured: about 20% of one core with focus, 1% without, 2% minimized.

Animations are time-based. When the window opens there's a splash of about 1.7 s: the mountain layers rise at different speeds, stars twinkle, the mark is drawn as an outline and filled in, the letters of AETHER come in one by one with a line filling underneath; then, while the splash fades, the sidebar and page settle into place one after the other (starting after the splash had gone left a moment of bare sky that looked like a stall). The clock starts after the window's first frames are actually shown, otherwise the beginning got lost while the window appeared. Page changes use `AnimatedContent`: the new page fades in and slides 14 units over 300 ms while the old one fades out in the first 100 ms; the section highlight slides to the new one in 280 ms. Catalog descriptions wrap onto more lines and the row grows to fit.

## Security

**minecraft2shell.** A TrueType font with hinting instructions in a server resource pack causes an out-of-bounds write in FreeType. 1.21.11 ships FreeType 2.13.2; Mojang's fixed build (`lwjgl-freetype 3.4.3-mojang-2.15.0`) only appears in the 26.3 metadata. While preparing the game, the launcher swaps the FreeType native jar for the fixed one (`Game.prepare`, the `SAFE_FREETYPE_*` constants). If the game wasn't started by the launcher and FreeType is older than 2.15, the mod loads fonts without hinting.

**The Protection module** is on by default, and each part can be switched off separately:

- sign and anvil text is prepared for the server with the vanilla language, so the server can't tell which mods you have from translation keys and key names (MC-265322);
- a server resource pack hosted on this computer or the home network isn't downloaded unless the server itself is local;
- particles, explosions and boss bars in packets are capped at sane limits;
- on a packet flood (25,000 per second three seconds in a row, 120,000 in one second, or 8,300 per second while memory is tight) the client disconnects before it runs out of memory.

**Profile import** only accepts links to `cdn.modrinth.com`, and checks jar files from the archive against Modrinth by sha1; unknown ones are installed disabled.

## Performance

`-Daether.bench=<seconds>` runs ZakoOpt's "Comparison" scene and writes `AETHER BENCH avg=… low5=…` to the log; without ZakoOpt the camera spins in the world from `-Daether.world`. Runs vary by about 15%, so comparisons use several runs in A, B, B, A order.

The multithreading mods C2ME and ScalableLux made no difference on this scene (271 FPS without them, 251 and 293 with them). VulkanMod doesn't work with ZakoOpt and ImmediatelyFast.

Starting the game until the first resource load finishes (measured with 53 mods, 236 including nested ones, through `--run` with `-Daether.jvm`) takes about 20 s: 6 s for Fabric to read the mods, about 9 s for the game to load classes and apply mixins, and the rest for mod initialization, the window and resources. Java's own class archive (`bin/server/classes.jsa`) saves about a second; jlink only includes it with `--generate-cds-archive`, so the launcher builds it on first start (`Launcher.makeClassArchive`, `java -Xshare:dump`). A dynamic archive of the game's classes (`-XX:+AutoCreateSharedArchive`) saves another 0.8 s or so, but the run that writes it takes about 70 s and repeats after every client update, so it isn't used. Of the mods, ViaFabricPlus has a noticeable cost (about 1.5 s); Damage Tint with OneConfig makes no difference to the time to the menu. There's no ModernFix for 1.21.11.

## Debugging in the dev client

`./gradlew runClient` starts the client with the game in `run/`. For automated checks, a temporary class with a `tick(Minecraft)` method called from `AetherClient` when a flag file exists in `run/` works well: it sends commands, takes frames with `Screenshot.grab` and closes the game. Launch arguments (`--quickPlaySingleplayer <world>`, window size) go into a `loom { runs { client { programArgs ... } } }` block in `build.gradle`. To keep the game from pausing without focus, set `pauseOnLostFocus:false` in `run/options.txt`; an unfocused window draws about 10 frames a second.

Animations are checked frame by frame: time is faked (`Util.timeSource` in the client, our own `nanoTime` in the launcher) and frames are captured at exact moments. Anything driven by `System.currentTimeMillis()` (the menu background, the globe, toasts, some effects) keeps moving on its own meanwhile. Launcher button highlights are smoothed per timer tick, not by time.

## Known limitations

- Enchantments the server writes as plain tooltip text don't get icons.
- Unknown enchantments get a generic "sparkle" icon.
- The anvil sends the server plain text, so a colored name only shows on servers that turn `&` codes into colors themselves.
- An item pasted from `/give` and written back may differ in how its name is stored internally.
