# Installing Mushroom Factory

Mushroom Factory is a **Fabric** mod. You need three things: Fabric Loader, **Fabric API**, and the
Mushroom Factory jar that matches your Minecraft version. A Fabric mod will not run on Forge or NeoForge.

## 1. Which file do I need?

| Your Minecraft version | Download this Mushroom Factory jar | Install this Fabric API too |
|---|---|---|
| **1.21.11** | `mushroom-factory-1.1.2.jar` | [Fabric API 0.141.7+1.21.11](https://modrinth.com/mod/fabric-api/versions?g=1.21.11&l=fabric) |
| **1.21.10** | `mushroom-factory-1.1.2+1.21.10.jar` | [Fabric API 0.138.4+1.21.10](https://modrinth.com/mod/fabric-api/versions?g=1.21.10&l=fabric) |
| **1.21.9** | `mushroom-factory-1.1.2+1.21.9.jar` | [Fabric API 0.134.1+1.21.9](https://modrinth.com/mod/fabric-api/versions?g=1.21.9&l=fabric) |
| **1.21.8** | `mushroom-factory-1.1.2+1.21.8.jar` | [Fabric API 0.136.1+1.21.8](https://modrinth.com/mod/fabric-api/versions?g=1.21.8&l=fabric) |

- All four jars are on the [v1.1.2 release page](https://github.com/M3-mo2/mushroom-factory/releases/tag/v1.1.2).
- All four need **Fabric Loader 0.16.0 or newer** (any current loader is fine) and **Java 21**.
- Fabric API's page is <https://modrinth.com/mod/fabric-api>; pick the file that names your exact game version.
- **One jar per game version.** The plain jar is for 1.21.11; the `+1.21.x` jars are for that exact version.
  On any other version the game refuses to load it (it names the jar as incompatible).

## 2. How to install

### A. Official Minecraft Launcher + Fabric Installer (Windows, macOS, Linux)

1. Open <https://fabricmc.net/use/installer/> and download the Fabric Installer, then run it.
2. Choose **Client**, set **Minecraft Version** to your version (1.21.11, 1.21.10, 1.21.9 or 1.21.8), click **Install**.
3. Open the Minecraft Launcher. Next to **Play**, pick the new `fabric-loader-<version>` profile
   (e.g. `fabric-loader-0.16.0-1.21.11`), start it once, and close the game.
4. Open your mods folder (section 3) and drop in **both** jars: the Fabric API jar from the table and
   your Mushroom Factory jar.
5. Start the `fabric-loader-...` profile again. The mod is now loaded.

### B. Modrinth App, Prism Launcher or MultiMC (any OS)

1. Create a new instance with **Fabric**: Modrinth App → **+ Create instance** → game version 1.21.11, 1.21.10,
   1.21.9 or 1.21.8, loader **Fabric**. Prism / MultiMC → **Add instance** → same version → **Fabric**.
2. Select the instance and click **Open folder** (Modrinth App, Prism) or **Folder** (MultiMC), then open
   the `mods` folder inside it (create it if it is not there).
3. Put both jars in `mods/`: Fabric API for that game version, and the Mushroom Factory jar from the table.
4. Start the instance. If you prefer the launcher's mod browser, search **Fabric API** and install the
   version listed in the table.

### C. Fabric server

1. Get the Fabric server for your game version at <https://fabricmc.net/use/server/> (or run the installer
   with `java -jar fabric-installer.jar server`), then accept the EULA in `eula.txt`.
2. In the server folder, put **Fabric API** and the matching Mushroom Factory jar into `mods/`.
3. Start the server. The server runs the farm and the `/mf` commands.
4. For the **B** key, each player also installs the same jar and Fabric API on their own client. A client
   with the mod but a server without it still works in client-only mode; the action bar then says
   `[Mushroom Factory] client-side farm ON`.

## 3. Where is the mods folder?

| OS | Official Minecraft Launcher |
|---|---|
| Windows | `%APPDATA%\.minecraft\mods` (paste into the File Explorer address bar) |
| macOS | `~/Library/Application Support/minecraft/mods` (Finder → Go → Go to Folder) |
| Linux | `~/.minecraft/mods` |

- The folder is always lowercase `mods`, next to `saves` and `config`; create it if it does not exist.
- If you chose a custom game directory in the launcher, `mods` is inside that directory instead.
- Modrinth App, Prism and MultiMC keep one `mods` folder per instance: right-click the instance →
  **Open folder** → `mods`. Do not use the shared `.minecraft/mods` for those instances.
- On a server, `mods/` is in the server folder, next to the server jar.

## 4. Troubleshooting: match the error text

| What the game says | What it means | What to do |
|---|---|---|
| `Mod 'Mushroom Factory' ... requires version 0.20.1 or higher of mod 'Fabric Loader'` | You have an old jar (1.1.0 or earlier) that demanded a newer loader. | Install the **1.1.2** jar from the table in section 1 (`mushroom-factory-1.1.2.jar` or its `+1.21.x` variant), or update Fabric Loader to 0.20.1+ with the Fabric Installer. |
| `... requires version 0.16.0 or higher of mod 'Fabric Loader'` | Your Fabric Loader is older than 0.16.0. | Run the Fabric Installer for your game version again to update the loader. |
| `... requires any version of mod fabric-api, which is missing` | Fabric API is not in the `mods` folder (or is in the wrong folder). | Download **Fabric API for your exact game version** from the table in section 1 and put it in the same `mods` folder as the mod. |
| `Incompatible mods found`, with a line about a **`minecraft`** version range | You downloaded the jar built for a different game version (for example the plain jar on 1.21.8, or the `+1.21.8` jar on 1.21.11). | Delete that jar and use the table in section 1. |
| The mod does not appear in the mod list at all, and the game is running **Forge** | A Fabric mod cannot load on Forge. | Install Fabric (path A or B) and launch the `fabric-loader-...` profile, with Fabric API installed. |
| The mod is listed, but `/mf` is not a command | The mod is on your client only, or Fabric API is the wrong/older version for the game. | Make sure the server or single-player world runs the mod, and reinstall Fabric API for your game version. |
| Pressing **B** does nothing | Another mod uses B, or the keybind is unbound. | **Options → Controls → Key Binds → Miscellaneous** → set **Mushroom Farm (on/off)** to a free key. |

## 5. In the game

1. Stand where you want the farm: a chest within 6 blocks, brown mushrooms and bone meal in your
   inventory or the chest, an axe in your hand or inventory, and some experience levels for axe repair.
2. Press **B**. The action bar shows `[Farm] ON` (with radius, repair, deposit and plant target); press **B**
   again for `[Farm] OFF`. On a server without the mod, the action bar shows `[Mushroom Factory] client-side
   farm ON` and your client does the work itself.
3. Type `/mf help` for the command list. `/mf status` shows the current settings and `/mf radius 3` (2–8,
   default 6) changes how far the farm looks. `/mf toggle`, `/mf on` and `/mf off` do the same as the key.

**Planting needs darkness.** On ordinary ground (dirt, coarse dirt, grass) a brown mushroom only plants at
block light **below 13**. It plants at any light on **mycelium** or **podzol**. If nothing gets planted, shade
the ground (a roof, a torch-free room) or use mycelium or podzol; the action bar tells you when light is the
reason.
