# Aether Client: developer notes

A mod for Fabric 1.21.11 and its own launcher. This covers how the project is put together, how to build it, how to test it and the known rough edges.

## What's here

- **Mod** (repository root): Fabric 1.21.11, Mojang mappings, Loom, Java 21, MixinExtras. Version 2.4.0, jar: `build/libs/aether-client-2.4.0.jar`.
- **Launcher** (`launcher/`): Java Swing with its own launch engine. The packaged app is `launcher/dist/Aether Launcher/Aether Launcher.exe`, version 2.12.0. The mod is bundled in the launcher jar as `/client/aether-client-1.21.11.jar`.
- **Launcher home folder**: `~/AetherLauncher` (the game in `versions/1.21.11`, settings in `launcher.properties`, JFR recordings in `profiles`).
- Signing in to Microsoft goes through the In-Game Account Switcher mod (IAS); the launcher itself never stores passwords or tokens.

## Building

```bash
./gradlew build -q
```

```bash
./gradlew -p launcher jar -q
```

Packaging (from the `launcher` folder, jpackage from JDK 21):

```bash
rm -rf dist && jpackage --type app-image --name "Aether Launcher" --input build/libs --main-jar aether-launcher.jar --main-class dev.aether.launcher.Launcher --icon icon.ico --dest dist --runtime-image build/runtime --java-options "-Dfile.encoding=UTF-8" --app-version X.Y.Z
```

Before `rm -rf launcher/dist`, close any launcher or game started from that folder, otherwise the delete only gets halfway; in that case build into `dist-new` and copy the jar over once the file is free. A normal rebuild doesn't need a whole new `dist`: replacing `app/aether-launcher.jar` and `.cfg` is enough, and the exe and shortcuts keep working.

The installer (after packaging):

```bash
python launcher/installer/build_installer.py X.Y.Z
```

It produces `launcher/dist/AetherLauncherSetup-X.Y.Z.exe`: the app archive and two scripts (`launcher/installer/install.ps1`, `uninstall.ps1`) wrapped with IExpress, which ships with Windows. It installs for the current user into `%LOCALAPPDATA%\Programs\Aether Launcher`, adds shortcuts and an entry in Installed apps, and leaves the game folder alone. IExpress can't handle paths with spaces, so the build happens in a temp folder, `~/.aether-installer-build`. Self-test: setting `AETHER_SETUP_TEST=<folder>` installs there without shortcuts or registry entries. The file isn't signed, so Windows shows a SmartScreen warning.

`launcher/build/runtime` is built with `jlink --module-path <jdk>/jmods --add-modules ALL-MODULE-PATH --strip-debug --no-header-files --no-man-pages` from JDK 21 (currently 21.0.10) and copied into `launcher/dist/Aether Launcher/runtime`. Update it when Java 21 gets fixes.

Checking a launch (from `launcher/dist/Aether Launcher`):

```bash
./runtime/bin/java.exe -Dstdout.encoding=UTF-8 -jar app/aether-launcher.jar --run <nick>
```

Wait for `pid N`, `Sound engine started` and `GAME IS UP` in the output, then end that exact PID.

Launcher service flags: `--prepare`, `--analyze file.jfr`, `--shot file [mods|catalog|packs|console|settings|crashtest|<project id>]`, `--new-profile <name> [light]`, `--export`, `--import`, and `-Daether.profile=<name>` together with `--run`.

## Technical notes

- In 1.21.11 `ResourceLocation` is called `Identifier`, and a `Style` font is set with `FontDescription.Resource`.
- Game sources: the sources jar is in `.gradle/loom-cache/minecraftMaven/net/minecraft/minecraft-merged-*/.../*-sources.jar`. Vanilla resources: `~/.gradle/caches/fabric-loom/1.21.11/minecraft-client.jar`.
- Launcher window corners: the window is painted to an image and clipped with an anti-aliased mask (`Root.paintComponent`); a hard clip left white dots in the corners.
- Start menu shortcut (`launcher/build/mk_shortcut.ps1`): without it Windows search only finds the launcher by its full name.
- An unfocused test game window draws about 10 frames a second, so frame-by-frame captures timed by ticks repeat.
- A new module is wired up in three places: `module/ModuleManager.java`, `aether.mixins.json`, `assets/aether/lang/ru_ru.json` (watch for duplicate keys).
- The `ModuleManager.CLIENT_WORLD` module pins the time to noon; switch it off when testing the sky. `GuiGraphics.setTooltipForNextFrame` doesn't draw from the HUD; to check item tooltips, take the lines from `stack.getTooltipLines(...)` and draw them with `drawString`.

## Git

- `.gitignore` keeps out builds (`build/`, `launcher/dist/`), the Gradle cache, the test game in `run/`, local notes and tools. Before committing, check that `git status` isn't picking up anything big.
- One commit per finished piece of work, once both the mod and the launcher build.
- Risky work (multithreading, a second game version) goes on a separate branch.

## Testing mod features in game

1. Keep a copy of `run/options.txt` (it isn't in git).
2. Create `src/main/java/dev/aether/XxxSelfTest.java` with `static void tick(Minecraft)`: on a tick counter it sends commands (`mc.player.connection.sendCommand(...)`), takes frames with `Screenshot.grab(mc.gameDirectory, "name.png", mc.getMainRenderTarget(), 1, c -> {})`, and calls `mc.stop()` at the end.
3. In `AetherClient.java`, after the `ConfigManager.tick();` line, call the test when the flag file `run/xxxtest.flag` exists.
4. Append `loom { runs { client { programArgs "--quickPlaySingleplayer", "<world folder>", "--width", "1280", "--height", "720" } } }` to the end of `build.gradle`.
5. To test the pack, set `resourcePacks:["vanilla","fabric","aether:aether_pvp"]` in `run/options.txt`, plus `pauseOnLostFocus:false` so the game doesn't pause without focus.
6. `./gradlew runClient -q`; the frames land in `run/screenshots`.
7. Undo: `git checkout -- build.gradle src/main/java/dev/aether/AetherClient.java`, restore `run/options.txt`, delete the test class and the flag.

Test resource packs go in `run/resourcepacks`; for 1.21.11 `pack.mcmeta` must have `min_format` and `max_format`. Sign text in 1.21.11 commands is written in SNBT, not as JSON strings.

## Looking at animations frame by frame

The clock is stopped and moved to exact moments, a frame is saved at each, and the frames are put together into a sheet with the number of pixels that changed between neighbors. The capture code is temporary, like the self-tests, and is reverted after checking.

- Launcher: a Swing capture class goes into the launcher package; `Fade.progress`, `Fade.paintComponent`, `Pill.moveTo` and `Pill.step` use its time instead of `System.nanoTime()`; next to `--shot` there's a `--frames <folder> <tab> <times>` flag that starts capturing the `l.go(new Nav(tab, null, null))` transition after 1.5 s. Checked result on Play → Mods: changes start within the first 15 ms, the old page is gone by 60 ms, the new one is in place by 180 ms, and nothing changes after 280 ms.
- Client: a capture class and a mixin on `GameRenderer.render` (in `aether.mixins.json`), started from `END_CLIENT_TICK` by the `run/framestest.flag` file, frames in `run/frames/<name>`. It swaps `Util.timeSource`, so everything driven by `Util.getMillis()` freezes (screens, ticks, `DeltaTracker`). Opening `AetherScreen`: the panel settles by 240 ms. Still on real time (`System.currentTimeMillis()`): `MenuBackground`, `EarthGlobe`, opening `AetherTitleScreen`, toasts and the effects in `modules/` (DamageNumbers, KillEffect, Screenshots), which keep moving on their own in the frames. Don't start a capture while a world is loading: the frozen clock stops `waitForServer`.
- Launcher button highlights (`Ui.Btn`, `Ui.Toggle`) are smoothed by a fraction per timer tick, not by time: frames can't freeze them, and the speed differs between machines.

## The mod: features and where they live

The code is in `src/main/java/dev/aether`.

| Feature | Files |
|---|---|
| Recoloring vanilla armor to match the pack | `util/ArmorRecolor`, `mixin/TextureContentsMixin` |
| Motion Blur (strength 1–10, modes "Always" and "While the camera moves"; a single `motion_blur.json` effect, the share of the old frame is worked out every frame from its duration, so the trail doesn't depend on FPS; our own parameter buffer is swapped in through `PostPassAccessor`, because the game makes the buffer read-only) | `modules/MotionBlur`, `mixin/PostChainAccessor`, `mixin/PostPassAccessor`, `assets/aether/post_effect/motion_blur.json`, `shaders/post/motion_blur.fsh`, `mixin/GameRendererMixin` |
| Clean screen: effect icons, our own particles, blindness and darkness (the last is off by default) | `modules/CleanScreen`, mixins for `Gui`, `LivingEntity`, `MobEffectFogEnvironment`, `LevelRenderer`, `LightTexture` |
| Effect timers in ItemHud (style, bar, warning) | `modules/ItemHud` |
| Custom fog | `modules/CustomFog`, `mixin/FogRendererMixin` |
| Loot highlight (size, beam) | `modules/LootHighlight`, `util/LootScale`, `mixin/ItemEntityRenderStateMixin`, `mixin/ItemEntityRendererMixin` |
| Item physics (a smooth 7-tick landing: the `LANDINGS` map in the mixin remembers the moment of contact; 3D items turn around their center) | `modules/ItemPhysics`, the same `ItemEntityRendererMixin` |
| Item editor (the I key), see the section below | `modules/ItemEditor`, `ui/ItemEditorScreen`, `util/ColorText`, `util/ItemCollection`, `util/AnvilColors`, `mixin/AnvilScreenAccessor` |
| Custom sky (Milky Way, nebulae, aurora, cirrus clouds, halos) | `modules/CustomSky`, `util/SkyDome`, `mixin/SkyRendererMixin`, `assets/aether/textures/sky` |
| Enchantment icons in item tooltips | `modules/EnchantIcons`, `mixin/ItemEnchantmentsMixin`, the `assets/aether/font/ench.json` font and `textures/font/ench.png` |
| Effect icons in potion, arrow and stew tooltips (the `potions` setting of the same module; the effect sprite comes from the `gui` atlas, so the picture follows the resource pack) | `modules/EnchantIcons.decorateEffect`, `mixin/PotionContentsMixin` |
| Held item view: offset and size per hand, swing speed (only on your own screen, through `LivingEntity.getCurrentSwingDuration` for yourself), a lower shield, hands without bobbing | `modules/ViewModel`, `mixin/ItemInHandRendererMixin`, changes in `LivingEntityMixin` and `GameRendererMixin` |
| Server TPS and a ping graph in the HUD (the `tps` element). TPS is counted from the time packet; "server not responding for N s" shows after three time packets when the pause is longer than 2.5 s, hides after 30 s of silence, and resets when a proxy moves you between servers (`handleRespawn`). The ping graph: 12 bars, 2 pixels each (`ItemHud.PingLine`, heights from `ServerLag.pingHeights`), older ones paler, off with the "Ping graph" setting; hidden in single player. The HUD font has no ▁…█ characters, so the bars are drawn as rectangles | `util/ServerLag`, `ClientPacketListenerMixin.handleSetTime`, `modules/ItemHud` |
| Your own cape (Aether, Night, Obsidian or `config/aether/cape.png`), visible only to you; elytra use the cape picture. Capes are 1024×512 (the game stretches the picture by its proportions, any multiple of 64×32 works): night, aurora, mountains, the logo | `modules/Cosmetics`, `mixin/AbstractClientPlayerMixin`, `assets/aether/textures/cape` |
| Flexible cape (the "Flexible cape" and "Flutter" settings in Cosmetics; for every player while the module is on): `CapeLayer.submit` is replaced with our own drawing of 16 strips, the angles come from `capeLean`/`capeFlap`, and the wave runs along `ageInTicks`. The artwork is on the side facing away from the back (u 1–11), the lining faces the back (u 12–22). With a chestplate the cape is pushed out as in vanilla; leggings without a chestplate push it 0.6 pixels | `util/FlexCape`, `mixin/CapeLayerMixin` |
| Discord status: our own connection, no libraries (the `\\.\pipe\discord-ipc-0..9` named pipe, "op, length, JSON" frames, a handshake and `SET_ACTIVITY`). The module gets ticks on its own through `ClientTickEvents`, because client modules only tick inside a world. Menu, single player, a server named after the server list entry or its address (the address can be hidden), a timer. Events go to the game log (`Discord status: …`) and to `launcher.log` (`Discord: …`). The status picture, `branding/discord-logo.png`, is uploaded in Developer Portal → Rich Presence → Art Assets as `logo` | `modules/DiscordStatus`, `DiscordIpc` (which also holds `APP_ID`) |
| Protection, see Security | `modules/Protection`, `util/ClientGuard` |
| The Packets page in the menu: an in-memory log (4000 packets, with chat and commands kept separately, 600; incoming in `channelRead0`, outgoing in `sendPacket`, only the client's connection), rate per second, pause, export to `logs/aether-packets-<time>.txt`, filters, hiding frequent packets, search. Only commands and chat messages can be sent | `util/PacketLog`, `mixin/ConnectionMixin`, `ui/AetherScreen` |
| Our own loading screens | `ui/LoadingArt` and mixins, see below |

For farms there's the `AutoInput` module ("Auto Input": timed clicks and held keys, switched off for listed nicks). Per-server setting profiles: the configs tab, the "For this server" button (`ConfigManager.serverConfigs`).

HUD: according to a profiler recording it takes under 1% of samples; `Friends.isFriend` doesn't create strings on every call, and the `ItemHud` layout is worked out once a tick.

### Main menu and loading

- `ui/AetherTitleScreen`, `modules/TitleMenu`: the Quick Join panel (server shortcuts, 150 units wide, glass like the buttons). When there isn't enough room on the left, the button column moves right and the panel narrows. In the attribute editor the text is the same size as in the client menu (0.86), and the title uses `Draw.title`.
- Loading screens (`ui/LoadingArt`): `LoadingOverlayMixin` replaces Mojang's screen at startup and on resource reloads: a night sky made of plain shapes (a gradient, two aurora bands, twinkling stars), the "Λ AETHER" picture `textures/gui/loading_logo.png` (drawn by `branding/make_loading_logo.py` with Space Grotesk from the assets) and a 1-pixel progress line from `accent` to `accent-2`. While loading, the mod's resources aren't ready yet, so the picture is registered in `registerTextures` as our own `LoadingArt.LogoTexture` and read straight from the jar, the way the game reads the Mojang logo; there are no fonts on this screen. Fade-in and fade-out timings are vanilla. `LevelLoadingScreenMixin` (joining a world): no chunk map, a caption in the client's font and the same line; portal backgrounds stay vanilla. `ConnectScreenMixin` (connecting to a server): a caption and the gliding segment `LoadingArt.waiting`.

### Built-in resource pack

`aether:aether_pvp` (`src/main/resources/resourcepacks/aether_pvp`, format 75), the "Obsidian" style:

- 16×16 icons: six swords, a pearl, a golden apple, a totem, three potions, eight armor pieces. Unsmoothed 16×16 pixel art, no black outline (the edge is a darker shade of the material), grain, no gold or gems, small highlights.
- 3D models (`assets/minecraft/models/item`, 40 in total): five swords, the totem, the pearl, the golden apple, the mace, and axes, pickaxes, shovels and hoes in all seven materials. Tools are built from the vanilla textures, the rest from the pack's own.
- The netherite "Eclipse" sword is flat: the 64×64 "red and black" texture from the original pack, held as in the original, with the position only in the model's `display`: first person `[50,-87,85]`, offset `[1,2,0]`, scale `[1.1,1.1,1]` (left hand `[50,87,-85]`), third person as in vanilla.
- 40 18×18 effect icons (`assets/minecraft/textures/mob_effect`).

### Item editor

Layout: sections on the left, the section's content in the middle, the item with a live tooltip on the right.

- Edits go to a copy of the item, `work`; `original` keeps the starting one. Every click edit goes through `edit(...)`, which puts a copy on the undo stack. Text fields record an undo step once, when you enter the field.
- An input field is made with `box(id, current value, ..., setter)`: while unfocused it shows the value from the item, so undo and paste update every field by themselves.
- Pick lists (enchantments, attributes, effects) open with `open(title, list supplier)`.
- Sections: `general`, `enchants`, `attributes`, `potions`, `look`, `data`, `collection`, "Special" (armor trims, fireworks and stars, banner and shield patterns, books, shulker box and bundle contents) and "Behavior" (equip slot, gliding, saving like a totem, fire resistance, cooldown, mining speed, anvil cost, model number, "can break / can place on"). A new section needs a value in `Section`, a method, a branch in `drawSection` and an `aether.ui.ed.section_<name>` key in `ru_ru.json`.
- In "Data" any value can be edited as text, the way `/give` takes it (`setRaw`, `raw`, `restore`).
- Applying: creative mode only, with a creative inventory packet (`handleCreativeModeItemAdd`). In survival the editor shows the data and copies a `/give` command.
- The screen takes a slot number in the inventory window (`36 + hotbar`, 45, 5–8); above the item are six slot buttons (main hand, off hand, armor).
- Attributes: the "= exact" mode only lives in the screen (the `exact` set); the item gets a normal modifier worked out from the player's base value. Percentages are shown multiplied by 100.
- Colored text: `util/ColorText` (`&c`, `&l`, `&#rrggbb` codes, per-letter gradients), both ways.
- Collection: `config/aether/items.json`, items stored as the same text `/give` accepts (`util/ItemCollection`); folders, search, ready-made sets, copying properties with a middle click.
- Anvil (`util/AnvilColors`): a strip of colors above the window writes codes into the name, and a preview of the name sits to the right of the field. The anvil sends the server plain text, so the color only shows where the server turns `&` codes into colors itself.

Not done yet: picking an item from the main inventory, spawn eggs, signs, heads with a ready skin from a link, renaming and deleting collection folders. An item pasted from `/give` and written back may store its name differently while looking the same.

## The launcher

The code is in `launcher/src/main/java/dev/aether/launcher`: `Launcher` (the window and the Play, Mods, Catalog, Resource packs, Shaders, Worlds, Screenshots, Console and Settings tabs; navigation with the mouse side buttons), `Game` (preparing and launching), `Installer` (mods, dependencies, updates with a backup in `aether-backup/<date>`), `Modrinth`, `Images`, `Profile` (JFR analysis), `Prism` (reading lists only), `ProfileFile`, `Ui`.

- The watchdog restarts a profile's crashed game (the `guard@profile` flag, up to 5 times in 15 minutes; closing with the button or from the game doesn't count as a crash), profile autostart (`autostart@profile`), profiles to and from a file (`ProfileFile`: mods as Modrinth links checked by sha1, everything else as files, worlds not included), renaming profiles, a single launcher instance (port 45781 on localhost; a second copy brings the first one's window to the front). Picking a mod version: the Mods tab, `ModsPage.showVersions`, `Modrinth.versions`.
- Discord status: `discordLoop` shows "Aether Launcher" and the profile while no game is running; the toggle is in Settings.
- GLASS buttons sit on a dark underlay so they don't melt into the background.
- Animations: page changes (`Launcher.Fade`: snapshots of the old and new page in `TYPE_INT_ARGB_PRE`, whole-pixel offsets, 300 ms; the old page fades in the first third with `Ease.out(p*3)`, the new one fades in with `Ease.out(p)` and slides 14 pixels; time counts from the first frame shown), the selected tab highlight slides over 280 ms (`Launcher.Pill`, drawn in `Root`), buttons darken when pressed, and the window fades in at startup (`setOpacity`, 320 ms, only on a normal start without flags). A transition frame takes under 1 ms to draw, and frames come every 15.6 ms (the Windows timer step).
- The "Desktop shortcut" button in Settings only works from the installed exe.

### Profiles

A profile is its own game folder. The main one is `AetherLauncher/versions/1.21.11`, the others are `AetherLauncher/instances/<name>`. Libraries and assets are shared. `Installer.profile` (an empty string means the main one) decides which folder every tab works with.

- Per-profile settings go into `launcher.properties` with a suffix: `nick@<name>`, `memory@<name>`, `winW@`, `winH@`, `fullscreen@`. Everything else is shared.
- "New: copy" copies mods, configs, packs, shaders, `options.txt` and the server list (worlds aren't copied). "New: light" takes only the client and the mods from `Installer.PERFORMANCE`, and sets render distance 2, a 15 FPS cap, sound at 0, 1536 MB of memory and an 854×480 window.
- Running games are kept in `Launcher.runs` (profile → process). "Start all" starts the profiles one by one with an 8-second pause. "Remove profile" moves the folder to `AetherLauncher/instances-removed`.
- The Worlds tab: joining a world directly with `-Daether.world=<folder>` (`util/QuickWorld`; the client opens the world from the main menu). The standard `--quickPlaySingleplayer` started the world too early, and XaeroLib crashed the integrated server with `IllegalStateException: Registry is not frozen yet!`.

## Measuring FPS

- `util/Bench`: `-Daether.bench=<seconds>` starts ZakoOpt's "Comparison" scene from the main menu (through reflection: `zako.opt.bench.Bench.compare(Screen)`, views switched by the private `CompareScreen.move(int)`), reads `Bench.recentFps()` once a second, writes an `AETHER BENCH avg=… low5=…` line to the log, then closes the game. Without ZakoOpt it spins the camera in the world from `-Daether.world`. Service run: `java -Daether.profile=<profile> -Daether.bench=60 -cp "launcher/build/libs/*" dev.aether.launcher.Launcher --run <nick>`; the launcher waits for the game to end and prints the result line.
- Runs vary by about 15%, and a window started in the background sometimes sits at exactly 30 FPS (the system throttles background windows). Compare at least two runs each, in A, B, B, A order.
- Multithreading and engine swaps were tested but not adopted. Compatibility with ZakoOpt (which sits on Sodium and needs ImmediatelyFast) is a must, which rules out VulkanMod. C2ME and ScalableLux (both alpha) were measured on the "Comparison" scene: 271 FPS on average without them, 251 and 293 in two runs with them, about 20 for the worst 5% either way — no difference.

## Security

- **minecraft2shell** (22.11.2026, https://github.com/bikini/minecraft2shell): a TrueType font with hinting instructions in a server resource pack causes an out-of-bounds write in FreeType and code execution. Every version with FreeType is affected (1.20.5+). 1.21.11 shipped with `lwjgl-freetype:3.3.3` = FreeType 2.13.2; Mojang didn't fix the 1.21.11 version metadata, only 26.3 (`3.4.3-mojang-2.15.0`). The launcher takes libraries from the version metadata, so it swaps the native jar itself: in `Game.prepare`, `org.lwjgl:lwjgl-freetype:*:natives-windows` without `-mojang-` is replaced with `lwjgl-freetype-3.4.3-mojang-2.15.0-natives-windows.jar` from libraries.minecraft.net (the `SAFE_FREETYPE_*` constants). The jar layout is the same, and LWJGL 3.3.3 unpacks the new `freetype.dll` into `natives/1.21.11`. Checked: the game starts, `freetype.dll` is 2.15.0, and the menu fonts (TTF) render.
- **The Protection module** (`modules/Protection`, `util/ClientGuard`) is on by default, and each protection can be switched off separately:
  - mods don't leak through signs and anvils (MC-265322): while the text is prepared for the server, `Language` is swapped for "vanilla keys only" (`ClientGuard.asVanilla`, the key set from the vanilla pack's `lang/en_us.json`), and mod key names are sent raw (`KeybindContentsMixin`). Vanilla keys and key names resolve as for a normal player, so the protection itself doesn't give the client away. Mixins: `AbstractSignEditScreenMixin`, `AnvilScreenMixin`;
  - a server resource pack hosted on this computer or the home network is refused (otherwise the server could probe local services), unless the server itself is local (`ClientCommonPacketListenerImplMixin`);
  - at most 1000 particles per packet, explosion knockback capped at 10, at most 2000 exploded blocks, at most 32 boss bars (`ClientPacketListenerMixin`, `BossHealthOverlayMixin`);
  - packet floods: incoming packets are counted on the network thread (`ConnectionMixin`); at 25,000/s three seconds in a row, 120,000 in one second, or 8,300/s with memory above 92%, the client disconnects and explains why;
  - fonts without hinting when the game runs with FreeType older than 2.15: `TrueTypeGlyphProviderMixin` and `NativeImageFontMixin`; the flag is needed in both places, otherwise it crashes with "Glyph bitmap of size 16x26 does not match image of size 17x26".
- **Importing a profile from a file** (`ProfileFile.importFrom`): mod links are only accepted from `https://cdn.modrinth.com/`, jar files inside the archive are checked against Modrinth by sha1 (`Modrinth.links`), unknown ones are installed disabled (`.jar.disabled`), and the status line says how many.

## Tested and untested

Tested: the mod builds; effect icons in the inventory and the HUD; the sky in rain, after sunset and at night; changing the star count on the fly (`SkyRendererMixin` rebuilds `starBuffer`); the game starts from the packaged launcher with all mods; enchantment and effect icons in tooltips; loading screens frame by frame (a resource reload in a world, joining a world).

Not tested:

- Enchantment icons together with the Enchantment Descriptions mod (`enchdesc`). Going by the code there's no conflict: enchdesc inserts its description with `@Inject` after `Consumer.accept` in `ItemEnchantments.addToTooltip`, while our `WrapOperation` only changes the result of `getFullname`. In the test environment enchdesc shows no descriptions at all, so the pair can only be checked in the real game.
- The ping graph and "server not responding" were checked with fake values, not on a real server.
- Server shortcuts: walking through a server menu hasn't been tested; if a route doesn't work, look at `modules/ServerShortcuts.onTick` and the `Shortcut ...: step` lines in `logs/latest.log`.
- The item editor on a real server, and colored names through the anvil.
- The server connection screen was only checked by loading the class (the mixin applies).
- The Packets page was checked with a self-test in a single-player world (the log shows `chat_command`, `chat`, and the `system_chat` reply, and the "Chat" filter keeps only those); not checked on a real server.

## Known rough edges

- Server enchantments written as plain text in the item tooltip don't get icons: icons only go on real enchantments.
- There are no custom icons for unknown enchantments; they get a generic "sparkle".
