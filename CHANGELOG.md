# Changelog

All notable changes to Mushroom Factory are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.1.2] - 2026-12-18

One mod release for every supported game version: 1.21.8, 1.21.9, 1.21.10 and 1.21.11.

### Added

- Variants for Minecraft **1.21.9** and **1.21.10**, next to 1.21.8 and 1.21.11. Each jar is built and tested on CI
  (server game tests, client keybind test) and carries the same 1.1.1 behaviour fixes.
- `docs/INSTALL.md` — multi-launcher install guide with a version -> jar -> Fabric API table and a table that maps the
  exact Fabric error text to its fix.
- `tools/check-release.sh` — validates every jar asset on a release through the GitHub API (fabric.mod.json parses,
  id, dependency ranges, required classes, asset name matches the jar version) and prints each sha256.

### Changed

- The release workflow attaches only the mod jar; the `-sources` jar stays a build artifact instead of a download on
  the release page.

### Fixed

- The release workflow can attach its jar again: the workflow now declares `permissions: contents: write`, so a tag
  build no longer ends with `Resource not accessible by integration` (the tests passed, the upload failed).

## [1.1.1] - 2026-12-18

### Fixed

- A cycle that could not plant never tried bone meal, so on sunlit ordinary ground the farm harvested forever and
  never grew anything. Growth work now happens in the same cycle as a failed plant.
- The farm says why it cannot plant instead of doing nothing quietly: ordinary ground needs light below 13, so it
  names mycelium, podzol or shade as the fix.
- The minimum Fabric Loader is 0.16.0 instead of 0.20.1: nothing in the mod needs a newer loader, and the higher
  floor refused players who were already running fine.

### Added

- Three game tests: planting on mycelium in full daylight, refusing to consume a mushroom on sunlit ground, and
  bone meal still being used when planting is impossible.

## [1.1.0] - 2026-12-17

### Added

- **Client-only mode.** On a server without the mod the key no longer needs the server: the client turns the camera,
  swings and right-clicks through the ordinary interaction path, so a vanilla or plugin server sees only normal
  player actions.
- Client mode deposits loot into a nearby chest and repairs an axe at a real anvil, walking up to two and a half
  blocks in a straight line.
- Two game tests for the command surface (`/mf toggle` through the real dispatcher, `/mf radius` bounds) and one
  client game test that presses the physical B key and then proves the client-only path breaks a block.

### Changed

- The supported version range is pinned to `>=1.21.11 <1.22-` in `fabric.mod.json`.

## [1.0.1] - 2026-12-17

### Fixed

- Harvest the mushroom trunk together with the cap: a left-behind trunk blocked its planting column for good.
- Every block edit is checked against `canEntityModifyAt`, so spawn protection and claim mods hold.
- Bone meal is only spent where a huge mushroom has room to grow instead of being burned under a low ceiling.
- The farm keeps `targetPlants` planted; the target was unreachable before.
- Inventory inserts stay in the 36 main slots, never armour, offhand, body or saddle.
- Deposits move brown mushroom loot only and never the stack in your hand.
- Chests get a reach check, a blocked check, and a double chest is one inventory.
- The chest position is cached instead of being swept twice a cycle; harvest is 6 blocks per pass; radius is capped at 8.
- The axe is re-resolved per block, so a broken axe cannot harvest the rest of a batch for free.
- Per-player farm state is dropped on disconnect.

## [1.0.0] - 2026-12-17

First public release, for Minecraft Java 1.21.11 with Fabric.

### Added

- Server-side mushroom farm toggled by a single keypress (default **B**, rebindable under Controls → Misc) or by `/mf toggle`, `/mf on` and `/mf off`.
- `/mf` command tree: `toggle`, `on`, `off`, `status`, `radius <2-16>`, `repair on|off`, `deposit on|off`, `help`.
- Brown mushroom planting on dirt, coarse dirt, grass, podzol and mycelium, keeping 3 sites planted by default.
- Bone meal growth through the vanilla item-use path, so huge-mushroom growth runs on real vanilla chances.
- Harvesting of `brown_mushroom_block` within radius using the vanilla drop table with the held axe as the tool, capped at 12 blocks per pass at 1 axe durability per block.
- Automatic chest deposit of mushroom loot into the nearest chest in radius, every 20 cycles or at 24 mushroom items.
- Automatic restock of bone meal and brown mushrooms from that same chest when the inventory runs out.
- Automatic axe repair: 1 experience level for 25% of the axe's maximum durability, only when more than 15% is already lost.
- Per-player farm state with a configurable radius (default 6) and session-scoped on/off switch.
- Failure containment: any exception disables that player's farm, logs the stack trace and notifies the player in the action bar.
- Mod metadata for Fabric: id `mushroomfactory`, version 1.0.0, MIT licence, requires Loader 0.20.1+, Minecraft 1.21.11+ and Java 21+.

### Behaviour

- The worker runs once every 5 ticks (four times a second) and performs one action per cycle, cheapest first: repair, harvest, bone-meal, plant, then deposit or restock.
- A cycle that harvested does not also bone-meal, so growth and harvesting never conflict.
- The radius re-centres on the player's block position every cycle; standing still keeps the farm fixed, walking moves it.
- Planting requires block light below 13 on dirt, coarse dirt and grass, matching vanilla; mycelium and podzol grow mushrooms in any light.
- Only `brown_mushroom_block` is broken; red mushrooms are never planted and player builds are never touched.
- Only mushroom items are deposited; bone meal, axes and other inventory contents stay with the player.
- The on/off switch and settings are session state and reset on server restart.

### Tested

- `plantsBrownMushroomsOnMycelium`: with mushrooms in the inventory and a walled 9x9 mycelium room, the worker places a mushroom.
- `repairsTheAxeWithExperience`: a nearly broken diamond axe regains durability and the player loses one experience level.
- `putsLootIntoTheNearestChest`: 32 mushroom blocks leave the inventory and land in the chest.
- Dedicated server boot on 1.21.11 with `/mf help` answered over RCON.
- All in-game game tests pass on Minecraft 1.21.11 (`./gradlew runGametest`).
