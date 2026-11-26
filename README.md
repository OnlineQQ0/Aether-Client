# Aether Client (Fabric 1.21.11)

Client-side mod: fixes for vanilla desyncs plus a few PvP and convenience utilities.
Open the menu with **Right Shift** (rebindable in Controls → Aether Client).

| Launcher | Catalog |
|---|---|
| ![Launcher](docs/screenshots/launcher.png) | ![Catalog](docs/screenshots/catalog.png) |

| Client menu | Loading screen |
|---|---|
| ![Client menu](docs/screenshots/menu.png) | ![Loading screen](docs/screenshots/loading.png) |

## Build

```
gradlew build
```

The jar is `build/libs/aether-client-2.4.0.jar`. Requires Fabric Loader 0.17+ and Fabric API for 1.21.11.

## Modules

| Section | Module | What it does |
|---|---|---|
| Combat | **Hit Reg** | Shows your hit (red flash, sound, crit particles) the moment you land it instead of one ping later, and drops the server's duplicate copy. Works like BetterHitreg: your attack packet is unchanged, only the visual/audio feedback moves. Counts ghost hits (hits the server never confirmed). |
| Combat | **Arrow Fix** | Holds the bow release for the 1–3 ticks the server needs to reach the same charge as your client, so spam shots aren't dropped (<3 ticks = no arrow) and "full" shots really leave at full power. Same for crossbow loading. Optional: wait out the target's hurt cooldown so arrows don't bounce off. |
| Combat | **Totem Fix** | Sends the offhand swap the instant you press the key (vanilla waits for the next tick), verifies the offhand with the server, resyncs if the confirmation never comes, re-checks at low health and warns on screen while a totem is unconfirmed. |
| Player | **Slot Fix** | Sends the hotbar slot as soon as it changes, re-announces it after respawn/dimension change, optional resync after closing a container, and a manual resync key. |
| Player | **ClickPearl** | One bind (keyboard or mouse) throws a pearl. From the hotbar if there is one; otherwise it swaps a pearl from the inventory into the slot next to the selected one, throws, and puts everything back. |
| Player | **FastUse** | Add any number of rules: item (picked from your inventory incl. armor/offhand, or from all items) → action (use once, hold, rapid, move to hand, equip) → hand (main / offhand) → optional Shift while using → optional put everything back → bind. Example: totem → offhand + Shift + use + return. Rules can be disabled or deleted. |
| Render | **Trajectories** | Predicts the path of flying arrows, tridents, pearls, potions, XP bottles, snowballs, eggs and wind charges (and what you are holding): landing marker, time to land, projectile type, thrower, hit entity. Colors, gradient, width, line style, marker style, see-through, danger warning, label options. Physics mirror the vanilla tick code. Labels show the projectile's item icon. Optional local chat alerts ("Ender Pearl thrown by X → lands at x y z") per projectile type. |
| Misc | **Auto Input** | Timed left/right clicks (separate intervals, click or hold), held W/A/S/D, pause in menus, disabled for listed nicknames, HUD status. |
| Misc | **Menu Navigator** | Selects a trigger item (default compass), right-clicks it and clicks up to 5 slots in the opened menu with per-step delays, then closes it and switches back. Starts automatically when the item appears or on a bind; can stop on a given menu title. |

## Menu

- Sections, module cards (click = settings, right-click = toggle, star = favorite, bind label = set toggle key), search, filters.
- Configs: create, load, save, delete (with confirm), quick switcher in the status bar. Everything autosaves to the active config.
- English and Russian (follows the game language). Smooth Inter and Space Grotesk fonts, vector icons (Lucide) and anti-aliased corners rendered at the real pixel size.
- Themes: 4 base palettes, accent presets + custom color picker, opacity, corner radius, dim/blur/animations.
- The menu reopens on the page, module, filter and scroll position you left it on.

Binds: click a bind box, then press a key or a mouse button (not LMB). Backspace/Delete clears, Esc cancels, right-click a bind box clears it.

Files: `config/aether/client.json` (theme, menu state, active config) and `config/aether/configs/*.json`.

## Limits worth knowing

- No client mod can make the server accept a hit it rejected. Hit Reg changes *when you see* the hit, like BetterHitreg; Arrow Fix, Totem Fix and Slot Fix remove the client-side timing/desync causes.
- ClickPearl, FastUse, Auto Input and Menu Navigator click inventory slots without the inventory open and automate input. Many servers forbid that; use them only where allowed.

Third-party assets: Inter and Space Grotesk fonts (SIL OFL 1.1) and Lucide icons (ISC), licenses in `src/main/resources/licenses/`.
