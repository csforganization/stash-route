## StashRoute 0.6.16

**Pack, unpack and prepare materials without Quick Shulker.** Choose Pack or Unpack in the warehouse, or open Prepare in your inventory. StashRoute uses portable menus when the connection supports them. Otherwise it places the required block, uses the normal menu, mines the block and picks it up.

- StashRoute tries clear ground first. If space is tight, it can sneak to place a block on a chest, barrel or another suitable surface. It releases sneak before opening the menu.
- Preparation uses a crafting table or stonecutter from your inventory first and can fetch one from warehouse stock. A fetched station stays in your inventory. Stonecutters require an unlocked pickaxe with at least two durability left. If you have no pickaxe, preparation looks for a usable crafting table recipe.
- Recovery checks the server’s block and inventory updates and the contents of all 27 box slots. StashRoute can take a short step to collect a rolling drop. If it loses confirmation, check the coordinates, your inventory and the cursor before retrying.
- Standard shaped and shapeless crafting table recipes still work before you unlock them when the server allows manual crafting. JEI remains optional.

Empty both hands and the cursor. Leave at least one free inventory slot for packing or unpacking and two for preparation. Use ordinary workstations and vanilla shulker boxes. Dyed and renamed boxes are supported. Leave two blocks of clear height nearby and work where placing, mining and normal item drops are allowed. Avoid servers that clear or change block drops when using this mode.

### Installation

Close the game, replace the old StashRoute JAR and keep your warehouse settings. Use Java 25, Fabric Loader, the matching Fabric API and the **Baritone Fabric API** build for your game.

- **26.1, 26.1.1 and 26.1.2** use `+mc26.1.jar` with [Baritone 1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0).
- **26.2** uses `+mc26.2.jar` with [Baritone 1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0).
- **26.3** uses `+mc26.3.jar` with [Baritone 1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0).
- **26.4 and 26.4.1** use `+mc26.4.jar` with the [Baritone 1.21.0 community port](https://github.com/MMZaini/baritone/releases/tag/v1.21.0).

For 26.4 and 26.4.1, portable access is optional through [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4). Only portable access requires server support. For extra crafting recipes, the tested optional builds are [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) and [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0). Both are marked beta.
