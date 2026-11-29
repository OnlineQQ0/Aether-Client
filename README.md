# Aether Client

A Minecraft 1.21.11 client built on Fabric, with its own launcher. It's made for PvP and for long sessions on big servers: it fixes the small desyncs that cost fights, keeps you on the server when you're away from the keyboard, and looks like one consistent thing from the launcher to the loading screens.

| Launcher | Catalog |
|---|---|
| ![Launcher](docs/screenshots/launcher.png) | ![Catalog](docs/screenshots/catalog.png) |

| Client menu | Loading screen |
|---|---|
| ![Client menu](docs/screenshots/menu.png) | ![Loading screen](docs/screenshots/loading.png) |

## What's inside

**For fights**
- Hit, arrow, totem and hotbar slot fixes that remove client-side timing problems (they change what you see and when, never what the server accepts).
- Trajectories for arrows, pearls, potions and wind charges, effect timers, item counters and a ping graph in a HUD you arrange by dragging.
- A training arena: an offline world with bots that move, aim, strafe, heal and use crystals, maces and pearls like players, with tier-test kits and adjustable difficulty.

**For long sessions**
- Server shortcuts: walk through a lobby menu once, and the client can do it again for you.
- Auto reconnect that keeps trying after kicks, restarts and crashes, gets you back into your game mode, and stops for a ban.
- Auto login for servers with `/login`, with the password encrypted for your computer and kept out of the chat history.
- Eco mode from the launcher: a game left running draws almost nothing and barely touches the GPU.

**For everything else**
- Instant replay: the last minutes of play saved to mp4 with one key, encoded on the GPU.
- Notifications at the edge of the screen instead of chat spam, with a choice per kind.
- Motion blur, a custom sky with a living aurora, item physics, a flexible cape, an item editor, a packet log.
- Three themes: Aether, Dark and Light.

**The launcher** installs the game, Fabric, the client and your mods, keeps several profiles side by side, browses Modrinth, measures what each running game costs, restarts a crashed game, and ships a patched Java and FreeType so known exploits don't reach you.

## Getting it

Download the installer from the Releases page and run it. It installs for your user only, needs no administrator rights, and doesn't touch an existing `.minecraft`. Windows SmartScreen may warn because the installer isn't signed yet.

## Building from source

```
gradlew build                  # the client mod
gradlew -p launcher jar        # the launcher
```

How the code is organized is described in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## License

This is not open-source software. The code is public so it can be read, but all rights are reserved: copying it, reusing it in other projects, redistributing it, or using it to train AI models is not allowed without permission. See [LICENSE](LICENSE).

Fonts (Inter, Space Grotesk; SIL OFL 1.1) and icons (Lucide; ISC) keep their own licenses, included in `src/main/resources/licenses/`.
