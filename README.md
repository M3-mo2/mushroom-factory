> **Installing?** Step-by-step instructions for the official launcher, Modrinth App, Prism, MultiMC and servers, plus fixes for every startup error: **[docs/INSTALL.md](docs/INSTALL.md)**

# Mushroom Factory

A Fabric mod for **Minecraft Java 1.21.8 – 1.21.11** that turns one keypress into a working brown-mushroom farm:
plant → bone-meal → harvest → chest → repaired axe, on a loop, while you stand still.

## What it actually does

While the farm is **on**, four times a second (once every 5 ticks) it checks the ground around you and does
**one** of these, cheapest first:

1. **Repairs the axe** — if the axe in your hand (or anywhere in your inventory) has lost more than 15% of its
   durability and you have at least one experience level, it spends **1 level** and restores **25%** of the axe's
   maximum durability. No anvil, no mending book.
2. **Harvests** — every `brown_mushroom_block` inside the radius (up to 12 blocks per pass) is broken with the axe
   in mind: the mod asks the game for the real drop table of that block with your axe as the tool, then puts the
   drops straight into your inventory. The axe takes 1 durability per block.
3. **Bone-meals one mushroom** — finds a planted `brown_mushroom` and right-clicks it with bone meal exactly the way
   a player would, so the vanilla huge-mushroom growth runs (and fails) exactly as it does in the game.
4. **Plants one mushroom** — if fewer than `targetPlants` (default 3) mushrooms are planted, finds air above
   dirt/coarse dirt/grass/podzol/mycelium with block light below 13 and places a brown mushroom.
5. **Stores the loot** — every 20 cycles, or when the mushroom count in your inventory reaches 24, it moves
   mushroom blocks and mushrooms into the nearest chest within the radius.
6. **Restocks** — when you run out of bone meal or mushrooms, it pulls more out of that same chest.

Every action goes through the vanilla item-use path or the vanilla drop table, so the farm obeys the same rules a
player does: light levels, growth chances, tool damage, stack sizes.

## Requirements

| | |
|---|---|
| Minecraft | Java Edition **1.21.8, 1.21.9, 1.21.10 or 1.21.11** — one jar per version |
| Loader | Fabric Loader **0.16.0+** |
| Dependency | [Fabric API](https://modrinth.com/mod/fabric-api) matching your game version (0.141.7+1.21.11 for 1.21.11) |
| Java | 21+ to run the game, 25 to build (Gradle/Loom) |

Server and client install the same jar. The automation is server-side; the key is client-side.

## Install

1. Install Fabric Loader for your game version and put the matching `fabric-api` in `mods/`.
2. Drop the jar for that version into `mods/`: `mushroom-factory-1.1.2.jar` (1.21.11) or
   `mushroom-factory-1.1.2+<version>.jar` (1.21.8 – 1.21.10). The full table is in
   [docs/INSTALL.md](docs/INSTALL.md).
3. Launch, open **Options → Controls → Key Binds → Miscellaneous** and confirm **Mushroom Farm (on/off)**
   is bound to **B** (rebind it if B is taken).

## Use

Stand where you want the farm, with:

- a **chest within the radius** (default 6 blocks) for the loot,
- **brown mushrooms** and **bone meal** in your inventory or in that chest,
- an **axe** in your hand or inventory,
- **experience levels** if you want the axe repaired.

Press **B**. The action bar says `[Farm] ON`. Press again to stop.

### Commands

| Command | Effect |
|---|---|
| `/mf toggle` | same as the key |
| `/mf on` / `/mf off` | explicit |
| `/mf status` | shows radius, repair, deposit and plant target |
| `/mf radius <2-8>` | how far from you the farm looks (default 6) |
| `/mf repair on\|off` | experience-for-durability |
| `/mf deposit on\|off` | move loot into the chest |
| `/mf help` | short reminder |

## On a server that does not have the mod

The key checks what the server offers before it does anything, and there are two modes:

- **The server has the mod** - the key sends `/mf toggle` and the server runs the farm. Exact, cheap, repairs axes.
- **The server has no mod** (vanilla, Realms, Aternos, any plugin server) - the client runs the farm itself. It
  turns your camera toward the block, swings, and right-clicks, so the server only ever sees a player looking at
  blocks and hitting them. Nothing custom is sent.

Client-only mode has the limits of a human body and a vanilla client:

- **Reach is the vanilla 4.5 blocks**, so stand in the farm; it walks up to two and a half blocks to reach a chest
  or an anvil, straight line only.
- It will not act while a screen is open, and it never touches the slot you are holding.
- **Axe repair uses a real anvil** with a level and a material, because an anvil cannot be faked from the client.
- Anti-cheat that watches rotation speed or click timing can react to it. Vanilla, Realms and Aternos will not.

## Behaviour worth knowing

- **Radius** is measured from the block you are standing on, and it re-centres every cycle: walking slowly moves
  the farm with you, standing still keeps it put.
- **Harvest limit** of 6 blocks per pass keeps a huge-mushroom cap from freezing the server tick, and the
  mushroom trunk is broken with its cap - a leftover trunk would block that column forever.
- **Repair economics**: 1 level for 25% of the axe. A diamond axe (1561 durability) is 390 durability per level.
  With `repair on` and no levels it says so in the action bar instead of silently stalling.
- **It only ever breaks `brown_mushroom_block`** — not red mushrooms, not your builds.
- **It only deposits brown mushroom loot.** Bone meal, red mushrooms, axes and everything else stay in your
  inventory, and the slot you are holding is never touched.
- **The farm is per player** and session-scoped: the switch resets when the server restarts. The command is the
  source of truth.
- If any single action throws, that player's farm turns itself off and logs the stack trace rather than
  interrupting the server tick.

## Verified, not assumed

The repo ships **ten** game tests of its own (server tests plus a real client keybind test) that run on CI the same
way they run in a real game (`./gradlew runGametest`, `./gradlew runClientGameTest`), and they pass on **every**
supported version — 1.21.8, 1.21.9, 1.21.10 and 1.21.11:

| Test | What it proves |
|---|---|
| `plants_brown_mushrooms_on_dark_ground` | with mushrooms in the inventory and a dark 9x9 dirt room, the worker places a mushroom |
| `repairs_the_axe_with_experience` | a nearly-broken diamond axe regains durability and the player loses one level |
| `harvests_the_trunk_with_the_cap` | a mushroom trunk is broken with its cap, so the planting column stays usable |
| `puts_loot_into_the_nearest_chest` | 32 mushroom blocks leave the inventory and land in the chest |
| `the_toggle_command_the_key_sends_flips_the_farm` | the exact string the keybind sends runs through the real dispatcher and toggles |
| `the_radius_command_clamps_and_applies` | `/mf radius 5` applies, `/mf radius 40` is rejected and changes nothing |
| *(vanilla)* | the gametest harness itself |

There is also a **client game test** (`./gradlew runClientGameTest`, headless under xvfb in CI) that boots a real
client with an integrated server, presses the physical **B** key through the game's input system and asserts the
farm flips on the server - twice - then switches the client bot on and asserts a mushroom block two blocks away is
broken with no server-side code doing it.

The mod also boots on a dedicated server (`gradle runServer`) and answers `/mf help` over RCON.

## Build from source

```bash
# JDK 25 for Gradle/Loom, JDK 21 toolchain for the mod itself
export JAVA_HOME=/path/to/jdk-25
gradle build
# -> build/libs/mushroom-factory-1.1.2.jar
```

Versions live in `gradle.properties` (`minecraft_version`, `yarn_mappings`, `loader_version`, `fabric_version`).

To move to a newer 1.21.x, bump those four values to the Fabric versions for that game version and rebuild.

## Known limits

- Brown mushrooms only, by design of the request. Red mushrooms are recognised for storage but never planted.
- The farm does not craft bone meal or mine anything; it consumes what you give it.
- Mushroom growth is vanilla: on dirt/stone it needs block light below 13, so a lit roofed room will not work.
- A double chest is two inventories; loot fills the half nearest to you first.
