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
  <img src="docs/screenshots/item-editor.jpg" alt="Item editor" width="49%">
  <img src="docs/screenshots/launcher.jpg" alt="Launcher" width="49%">
</p>

It fixes the small desyncs that cost fights, keeps the player on the server when nobody is at the keyboard, and looks like one consistent thing from the launcher to the loading screens.

## What's inside

**For fights**
- Hit, arrow, totem and hotbar slot fixes that remove client-side timing problems (they change what is seen and when, never what the server accepts).
- Trajectories for arrows, pearls, potions and wind charges, effect timers, item counters and a ping graph in a HUD arranged by dragging.
- Kits: save what is worn and carried, show at a glance what's missing, and put things back in their slots.
- A clip of every death, saved by itself.

**For long sessions**
- Server shortcuts: walk through a lobby menu once, and the client can do it again by itself.
- Auto reconnect that keeps trying after kicks, restarts and crashes, gets back into the game mode, and stops for a ban.
- Auto login for servers with `/login`, with the password encrypted for this computer only and kept out of the chat history.
- Eco mode from the launcher: a game left running draws almost nothing and barely touches the GPU.
- A report of the night: time on the server, kicks, deaths and who dealt them, private messages, crashes. The same in Telegram through a personal bot, with status, a picture, eco mode and Stop from the phone.
- The bot also tells when somebody comes near, takes the player off the server for a while and back again (never out of a fight), and moves them to another game mode.
- Server events: countdowns to airdrops, and a mark over the place while the event lasts, recalculated for the Nether.

**For chests and trade**
- Chest memory: finds any item in the chests opened before, and lights the nearest ones through walls.
- Prices on auctions and in shops: the price per item, the cheapest lot, and what the thing usually goes for.
- What's inside a shulker box as a grid in its tooltip.

**For everything else**
- Instant replay: the last minutes of play saved to mp4 with one key, encoded on the GPU, with the game's own sound and nothing else from the computer. The launcher's gallery shows the clips and trims them without re-encoding.
- Notifications at the edge of the screen instead of chat spam, with a choice per kind and four sets of quiet sounds.
- A chat that remembers thousands of messages and searches them, and a volume slider for every single sound.
- A main menu that is alive: a lake under northern lights, a flight above the clouds or a valley going through its day, with the player sitting, waving or fishing in front of it. It goes easy on weak computers.
- The skin of any licensed account by its nick, for the player alone and on servers with `/skin`.
- A hotbar, health and food that glide instead of jumping, in the client's own look.
- The inventory, chests and workstations in the same look, with menus drawn by servers left alone, and item tooltips as cards with a large picture and armour shown on the player's character.
- A chat with the heads of the writers, one plate under it and messages that glide in, and a death screen that says who, with what and where.
- The world in other colors: four color presets, from cinema to as bright as a trailer, and custom colors for water, foliage, end crystals and the enchantment glint.
- A sky with falling stars, a rainbow after rain, and softer rain and snow.
- Totems and explosions as a short flash instead of a cloud of particles, thin tails behind pearls and arrows, and a block outline that glides and fills up while mining.
- A soft arc behind the blade, fireflies, falling leaves and dust around the player, and a cape that moves like cloth.
- Motion blur, a custom sky with a living aurora, item physics, an item editor, a packet log.
- Three themes: Aether, Dark and Light.

**The launcher** installs the game, Fabric, the client and other mods, keeps several profiles side by side, browses Modrinth, measures what each running game costs and which mods eat the frame rate, and restarts a crashed one. It finds the mod that breaks the game by switching them off half by half, carries settings from one profile to the others, moves everything to another computer as one file, frees disk space, and crops, blurs and marks screenshots. It ships a patched Java and FreeType so known exploits don't reach the player.

## Getting it

Download `AetherLauncherSetup` from the [latest release](https://github.com/OnlineQQ0/Aether-Client/releases/latest) and run it. It installs for the current user only, needs no administrator rights, and doesn't touch an existing `.minecraft`. The launcher updates itself and the client from new releases; every update is signed and checked before it's installed. Windows SmartScreen may warn because the installer isn't signed yet.

## Building from source

```
gradlew build                  # the client mod
gradlew -p launcher jar        # the launcher
```

How the code is organized is described in [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## License

This is not open-source software. The code is public so it can be read, but all rights are reserved: copying it, reusing it in other projects, redistributing it, or using it to train AI models is not allowed without permission. See [LICENSE](LICENSE).

Fonts (Inter, Space Grotesk; SIL OFL 1.1) and icons (Lucide; ISC) keep their own licenses, included in `src/main/resources/licenses/`.
