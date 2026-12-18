# Mushroom Factory

One keypress turns the ground around you into a working brown-mushroom farm: it plants, bone-meals, harvests, banks the loot in a nearby chest, restocks itself, and keeps your axe repaired with experience levels. You stand still; it does the loop.

## Features

- **One switch.** Press **B** (rebindable under Controls → Misc) or run `/mf toggle`. The action bar confirms on/off.
- **Planting.** Places brown mushrooms on dirt, coarse dirt, grass, podzol or mycelium, keeping three sites planted by default. Ordinary soil needs block light below 13; mycelium and podzol grow in any light.
- **Bone meal.** Right-clicks a planted brown mushroom through the vanilla item-use path, so huge-mushroom growth succeeds or fails exactly as it does by hand.
- **Harvesting.** Breaks `brown_mushroom_block` and `mushroom_stem` (the trunk goes with the cap) within radius using the real vanilla drop table with your axe as the tool, up to 6 blocks per pass. The axe takes its normal 1 durability per block.
- **Chest deposit.** Moves mushroom loot into the nearest chest in radius every 20 cycles, or as soon as your inventory holds 24 mushroom items.
- **Restock.** Pulls bone meal and brown mushrooms back out of that same chest when you run out.
- **Axe repair.** Spends 1 experience level to restore 25% of the axe's maximum durability, and only when more than 15% is already gone. No anvil, no mending book.
- **Per player, session-scoped.** Every player has their own farm, radius and switches. A failure in one player's farm disables that farm and logs it; the server keeps running.

## Requirements

| | |
|---|---|
| Minecraft | Java Edition **1.21.8 – 1.21.11** (one jar per version) |
| Loader | Fabric Loader **0.16.0+** |
| Dependency | [Fabric API](https://modrinth.com/mod/fabric-api) matching your game version |
| Java | **21+** to run the game (25 to build from source) |

Server and client install the same jar. The automation runs server-side; the keybind is client-side.

## Installation

1. Install Fabric Loader for your game version.
2. Put the matching Fabric API in your `mods/` folder.
3. Put the Mushroom Factory jar for that version in the same `mods/` folder (`mushroom-factory-1.1.2.jar` for 1.21.11, `mushroom-factory-1.1.2+1.21.x.jar` for 1.21.8 – 1.21.10).
4. Launch the game, then check **Options → Controls → Key Binds → Miscellaneous** and confirm **Mushroom Farm (on/off)** is bound to **B**. Rebind it if B is already taken.

For a server, drop the same jar and Fabric API into the server's `mods/` folder. The jar on the server provides the automation and `/mf`; the jar on a client provides the B keybind.

## How to use

Set up before you switch it on:

- Stand where you want the farm to work. The radius is measured from the block under your feet.
- Have a **chest within the radius** (6 blocks by default) for the harvest.
- Carry **brown mushrooms** and **bone meal**, or keep them in that chest so the farm can restock.
- Hold an **axe**, or keep one anywhere in your inventory.
- Have a few **experience levels** if you want automatic repair.

Then press **B**. The action bar reads `[Farm] ON`. Press it again, or run `/mf off`, to stop.

The farm acts once every 5 ticks (four times a second) and does one thing per pass, cheapest first: repair, harvest, bone-meal, plant, then deposit or restock. A pass that harvested does not also bone-meal, so the farm never competes with itself.

## Commands

| Command | Effect |
|---|---|
| `/mf toggle` | Same as the keybind |
| `/mf on` / `/mf off` | Switch the farm on or off explicitly |
| `/mf status` | Show radius, repair, deposit and plant target |
| `/mf radius <2-8>` | Set how far from you the farm looks (default 6) |
| `/mf repair on\|off` | Enable or disable experience-for-durability repair |
| `/mf deposit on\|off` | Enable or disable moving loot into the chest |
| `/mf help` | Short command reminder |

All commands act on the player who runs them. No operator permission is needed.

## Behaviour notes

- **Radius** re-centres on you every cycle. Standing still keeps the farm in one place; walking slowly moves it with you.
- **Harvest cap** is 6 blocks per pass, which is one huge-mushroom cap in a single sweep without a visible freeze.
- **Repair economics:** 1 level buys 25% of the axe's maximum durability. A diamond axe (1561 durability) regains 390 durability per level. With repair on and no levels left, the action bar says so instead of stalling silently.
- **Brown mushrooms only.** The farm plants and harvests brown mushrooms and `brown_mushroom_block`; it never plants red mushrooms and never touches your builds.
- **Deposits are mushroom items only.** Bone meal, axes, tools and everything else stay in your inventory.
- **Growth is vanilla.** Dirt, coarse dirt and grass need block light below 13, so a lit roofed room on ordinary soil grows nothing. Mycelium and podzol are the exception and grow mushrooms in any light.
- **Session-scoped.** The on/off switch and settings reset when the server restarts; the command is the source of truth. `/mf status` tells you the current state at any time.
- **Failures are contained.** If an action throws, that player's farm turns itself off, the server log gets the stack trace, and the action bar tells the player.

## Limitations

- The farm does not craft bone meal, mine stone, or produce mushrooms from nothing. It consumes what you stock.
- Red mushrooms are not planted. They may be stored if they end up in your inventory, but the farm will not grow them.
- There is no config file. Radius and the repair/deposit switches live in the session and are set with `/mf`.
- A double chest is two inventories; loot fills the half nearest to you first.
- The farm is designed for a standing player. It does not pathfind or follow you across terrain; it works from where you stand.

## FAQ

**Does it work on a server?**
Yes. The automation is server-side and runs for every player with the mod active. Install the jar on the server; clients need it only for the B keybind.

**Will it work in the Nether or on mycelium?**
Yes, if you can grow there by hand. Mycelium and podzol accept mushrooms in any light; dirt, coarse dirt and grass still need block light below 13.

**Why did my axe stop repairing?**
Repair only triggers when the axe has lost more than 15% of its durability and you have at least one experience level. Check `/mf status` to confirm repair is on, and check your level bar.

**Why is nothing being harvested?**
The farm only breaks `brown_mushroom_block`. Small planted mushrooms are grown with bone meal into huge mushrooms first, and that growth is a vanilla chance, not a guarantee.

**Why did the farm switch itself off?**
An action threw an exception. The stack trace is in the server log, and the player sees a message in the action bar. Run `/mf on` to restart it.

**Does it reset on restart?**
Yes. The switch and per-player settings are session state. Use `/mf radius` and the on/off commands again after a restart.
