<p align="center">
  <img src="docs/screenshots/banner.jpg" alt="Aether" width="100%">
</p>

<p align="center">
  A Minecraft 1.21.11 client on Fabric, with its own launcher.<br>
  Made for PvP and for long sessions on big servers.
</p>

<p align="center">
  <a href="https://github.com/OnlineQQ0/Aether-Client/releases/latest"><b>Download for Windows</b></a>
  &nbsp;·&nbsp; English and Russian
</p>

<p align="center">
  <img src="docs/screenshots/main-menu.jpg" alt="Main menu" width="49%">
  <img src="docs/screenshots/modules.jpg" alt="Client menu" width="49%">
</p>
<p align="center">
  <img src="docs/screenshots/arena.jpg" alt="Training arena" width="49%">
  <img src="docs/screenshots/launcher.jpg" alt="Launcher" width="49%">
</p>

It fixes the small desyncs that cost fights, keeps you on the server when you're away from the keyboard, and looks like one consistent thing from the launcher to the loading screens.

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
- Instant replay: the last minutes of play saved to mp4 with one key, encoded on the GPU, with the game's own sound and nothing else from the computer.
- Notifications at the edge of the screen instead of chat spam, with a choice per kind.
- Motion blur, a custom sky with a living aurora, item physics, a flexible cape, an item editor, a packet log.
- Three themes: Aether, Dark and Light.

**The launcher** installs the game, Fabric, the client and your mods, keeps several profiles side by side, browses Modrinth, measures what each running game costs, restarts a crashed game, and ships a patched Java and FreeType so known exploits don't reach you.

## Getting it

Download `AetherLauncherSetup` from the [latest release](https://github.com/OnlineQQ0/Aether-Client/releases/latest) and run it. It installs for your user only, needs no administrator rights, and doesn't touch an existing `.minecraft`. The launcher updates itself and the client from new releases; every update is signed and checked before it's installed. Windows SmartScreen may warn because the installer isn't signed yet.

## Building from source

```
gradlew build                  # the client mod
gradlew -p launcher jar        # the launcher
```

How the code is organized is described in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## License

This is not open-source software. The code is public so it can be read, but all rights are reserved: copying it, reusing it in other projects, redistributing it, or using it to train AI models is not allowed without permission. See [LICENSE](LICENSE).

Fonts (Inter, Space Grotesk; SIL OFL 1.1) and icons (Lucide; ISC) keep their own licenses, included in `src/main/resources/licenses/`.
