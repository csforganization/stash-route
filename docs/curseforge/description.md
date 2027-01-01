# StashRoute

Search your storage from one screen, queue what you want to put away or take out, and let Baritone walk you to the right container. StashRoute is a **client-side warehouse manager for Minecraft Java Edition 26.1, 26.1.1, 26.1.2, 26.2, 26.3, 26.4 and 26.4.1 on Fabric**. Use it in single-player or on multiplayer servers that allow client-side automation.

## Install

Use **Java 25**, Fabric Loader and the matching Fabric API. Put StashRoute and the required `baritone-api-fabric` JAR in the client’s `mods` folder. Choose one pair:

- **26.4 and 26.4.1:** `+mc26.4.jar` and [Baritone 1.21.0](https://github.com/MMZaini/baritone/releases/tag/v1.21.0), a **community port**. Use Fabric Loader 0.20.1 or later and [Fabric API 0.169.5+26.4.1](https://modrinth.com/mod/fabric-api/version/tqkeSlzt). For optional portable access, add [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4).
- **26.3:** `+mc26.3.jar` and [Baritone 1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0).
- **26.2:** `+mc26.2.jar` and [Baritone 1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0).
- **26.1, 26.1.1 and 26.1.2:** `+mc26.1.jar` and [Baritone 1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0).

## Start with one chest

1. Open a chest with room inside. Click **Storage rule**, choose **Blacklist**, leave it empty, and click **Save rule**. An empty blacklist accepts all items.
2. Close the chest, open your inventory, and choose **Warehouse**. Select one item from your inventory, clear your cursor, release Sneak, and click **Start transfers**.
3. Open **Warehouse** again to take the item back from the stock list. Press **F8** to stop an active task.

## Manage a warehouse

- **Give containers rules.** Use allowlists, blocklists, stack-size limits, or creative-tab categories to control automatic deposits into chests, barrels, and placed shulker boxes. You can withdraw any stored item. Double chests appear as one container.
- **Browse and refresh stock.** Search by item name, custom name, or registry ID. Sort the results, Shift-click or drag to select stacks, and review the queue before starting. Scan a warehouse to refresh its cached stock without moving items. Container outlines show stock status, and the crosshair HUD shows the rule and cached contents.
- **Group containers into regions.** Press **F9** to define a warehouse. Use batch classification to pick containers individually or select a three-dimensional area, then preview and apply the changes. Press **H** to preview the selection. Press **F10** once to cancel a draft, then release it and press again to undo the last batch.
- **Work from your main hand.** Deposit the held stack, withdraw a chosen amount of the same item into the held stack and then your inventory, or walk to a container and open it for manual use. Find checks the container’s current contents before handing you the menu. These three shortcuts are unbound by default. Set them in Minecraft’s **StashRoute** controls category or through **Set shortcuts** in the Mod Menu configuration screen.

## Packing and material preparation

Choose **Pack** or **Unpack** from the warehouse mode menu. Open **Prepare** in your inventory to make a shopping list. Build a list by hand or import material totals from `.litematic` or single-palette structure `.nbt` files. Enable auto-crafting to make missing items and intermediates from standard shaped and shapeless recipes, including those provided by mods. You can use these recipes before unlocking them unless the server enforces limited crafting. Empty buckets and bottles are collected as surplus.

Packing, unpacking and preparation work without Quick Shulker. If portable access is unavailable, your character places, uses and recovers shulker boxes, crafting tables and stonecutters. When floor space is tight, StashRoute can sneak to place blocks on chests and barrels. Leave two blocks of clearance, empty both hands and use an area where building, mining and normal block drops are allowed. Bring an unlocked pickaxe with at least two durability left for a stonecutter. Check the coordinates, inventory and cursor if recovery stops.

## Optional integrations

- **Just Enough Items (JEI)** can supply extra public crafting table recipes. You can also use auto-crafting without JEI. For 26.4 and 26.4.1, use [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) with [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0). These optional builds are marked beta.
- **Quick Shulker** opens boxes and workstations directly from your inventory when the server supports it. For Minecraft 26.2, use Quick Shulker 3.1.0-26.2. [Quick Shulker release](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2)
- **Xaero’s World Map, Xaero’s Minimap, and XaeroPlus** let you draw warehouse regions on the world map and see their outlines. [Tested Xaero versions](https://github.com/csforganization/stash-route/blob/v0.6.16/scripts/compat-bindings/fixtures.json)
- **Carpet TIS Addition** supports paired 54-slot barrels when `largeBarrel` is enabled. In multiplayer, the server needs Fabric Carpet and Carpet TIS Addition, and the client needs Fabric Carpet for rule sync. Install both mods for single-player. [Carpet TIS Addition](https://github.com/TISUnion/Carpet-TIS-Addition)
- **Just Enough Characters** adds pinyin search. **Mod Menu** also provides settings for transfer and crafting batches. [Just Enough Characters](https://modrinth.com/mod/justenoughcharacters) · [Mod Menu](https://modrinth.com/mod/modmenu)

The interface follows Minecraft’s language setting, with English and Simplified Chinese included. In Simplified Chinese, Mod Menu shows **聚合仓储**.

## Stock and server behavior

Stock is cached locally and can go out of date when players or hoppers move items. When unpacking a shulker box, StashRoute checks eligible containers for space and leaves excess items in the box. Reopening or rescanning a container refreshes its stock. Baritone walks into normal interaction range, and StashRoute checks the server’s menu and confirmation packets. Pressing **F8** stops further actions. Clicks already sent can still take effect. Use ordinary container menus on multiplayer servers that allow automation.

[Source, screenshots, and full guide](https://github.com/csforganization/stash-route#readme) · [GitHub releases](https://github.com/csforganization/stash-route/releases) · [Report an issue](https://github.com/csforganization/stash-route/issues) · MIT license
