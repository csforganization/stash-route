# StashRoute

StashRoute is a **client-side warehouse manager** for Minecraft Java Edition **26.2 / Fabric**. Classify your chests, barrels and placed shulker boxes, keep a local catalogue of what is stored where, then queue deposits and withdrawals and let Baritone walk you to the right container. For ordinary transfers, only the player running StashRoute needs the mod and its dependencies.

**Baritone 1.19.0 is a hard dependency.** Fabric refuses to start StashRoute without it. Baritone is not distributed on Modrinth — download `baritone-api-fabric-1.19.0.jar` from its [GitHub release](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar) and put it in your `mods` folder.

## Requirements

| | |
| --- | --- |
| Minecraft Java Edition | **26.2** — not 26.1, 26.3 or any other version |
| Java | **25** |
| Fabric Loader | **0.19.5** or newer |
| Fabric API | **0.161.0+26.2** or newer |
| Baritone | **[API for Fabric 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar)** — required, GitHub download |
| Just Enough Characters | **4.6.9** — optional, adds pinyin search; StashRoute starts fine without it |
| Side | Client only — do not install on a server |

## Features

**Container classification** — Chests (including trapped and double chests), barrels and placed shulker boxes of any colour are classified with a whitelist, a blacklist, a maximum stack size (64 / 16 / 1) or a creative-tab category. Classification only constrains automatic deposits; withdrawals are never filtered. Double chests merge into one 54-slot catalogue entry and share a single outline.

**Optional Carpet TIS Addition integration** — When its `largeBarrel` rule is enabled, oppositely facing adjacent barrels are treated as one 54-slot container. QA tested this with [Fabric Carpet 26.2+v260616](https://modrinth.com/mod/carpet) and [Carpet TIS Addition 1.83.1 for MC 26.2](https://github.com/TISUnion/Carpet-TIS-Addition/releases/tag/v1.83.1). Multiplayer servers need Fabric Carpet and Carpet TIS Addition with the rule enabled; the client needs Fabric Carpet to receive the rule sync. In single-player, install both mods. StashRoute only observes the rule; it does not change server settings. This integration is optional and is not bundled.

**Outlines and HUD** — Classified containers that are loaded show a soft outline and crystal faces on surfaces facing the camera, coloured by state: unscanned, empty, has stock, completely full, and a warm gold for the container currently targeted. Hovering a container shows its rule and merged stock in the HUD.

**Warehouse regions** — Press **F9** to create, edit or delete rectangular regions (X/Z inclusive, any height), or draw one directly on the Xaero world map. Inside a region, use that warehouse. Outside all regions, use loaded classified containers that belong to no region.

**Warehouse panel and catalogue** — Browse the local stock cache. Every space-separated search term must match, and each term is tested against the item name, custom name and registry ID; with Just Enough Characters installed, pinyin such as `zuanshi` also finds 钻石. Sort by original order, amount, name, mod group or creative-tab order. Shift-click or drag to select whole stacks, then build a transfer queue on the right. Editing the queue only changes the plan; it never moves items by itself.

**Region stock scanning** — From the warehouse panel, scan unscanned containers or rescan everything. StashRoute walks to each container, opens it normally and reads the menu once per double chest. It never clicks slots, and containers it cannot open keep their previous cache.

**Batch classification** — Choose **Pick containers** to toggle individual loaded containers with sneak + right-click, or **Select area** to mark two opposite corners and select loaded containers within the 3D bounds. The HUD shows the corners and selection count; a third click starts a new area. Double chests and supported large barrels count once. Press **H** to preview the changes before applying them. By default, applying the batch removes existing classifications and their caches. Choose overwrite mode to replace rules instead. **F10** cancels selection or undoes the last applied batch.

**Shulker packing** — With [Quick Shulker 3.1.0-26.2](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2) installed and supported by the server, switch the warehouse panel between normal transfer, pack into shulkers and unpack from shulkers. Quick Shulker is GitHub-distributed, not on Modrinth.

**Preparation list** — Install [Quick Shulker 3.1.0-26.2](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2) to open Preparation from the inventory. Without it, the Prepare button is disabled but ordinary warehouse transfers and the read-only HUD for an existing list still work. Add items manually or import material totals from `.litematic` or single-palette structure `.nbt` files. Inventory Profiles Next, projection mods and Mod Menu are not required. Bind a warehouse region to include its known stock in the missing-material HUD. Press **F7** to change pages. Starting automatic preparation also requires a server that supports Quick Shulker portable opening. When stock is short, preparation can craft eligible crafting-table recipes or use a stonecutter. It prefers a workstation already in the inventory and can take one from scanned warehouse stock only when the chosen recipe needs it; the workstation stays with the player. Unsupported or server-specific processing may require manual handling.

**Fast transfers and crafting** — Eligible actions can be sent in batches and are counted only after server confirmation. Use optional Mod Menu 20.0.4 to adjust batching or switch back to per-action confirmation. Stopping cannot undo clicks already sent.

**Baritone navigation** — StashRoute only supplies the destination; Baritone does all pathfinding and movement. Unloaded targets use a plain `goto X Z` first, then a `GoalGetToBlock` once the chunk is loaded, with up to three fallback standing positions. Baritone's dig and place settings are disabled temporarily and restored afterwards. **F8** stops the current transfer.

**Interface language** — The panel, region editor, amount and batch classification screens read their text from Minecraft's language setting. `en_us` and `zh_cn` are both complete, so an English client no longer shows mixed-language labels.

**Optional Xaero integration** — Verified with Xaero's World Map 1.47.2, Xaero's Minimap 26.6.2 and XaeroPlus 2.37.2. All three are separate downloads and are not bundled.

## Installation

1. Install a **26.2 Fabric** instance with Java 25, Fabric Loader and Fabric API.
2. Put `baritone-api-fabric-1.19.0.jar` in your `mods` folder.
3. Put `stashroute-0.6.8.jar` in `mods` when it is released. Until the release is public, use only a published GitHub Release asset. Do **not** install the `-sources.jar`.
4. Optional: add Xaero's World Map / Minimap / XaeroPlus and Quick Shulker for the integrations listed above.
5. Launch. Before upgrading, disable the old StashRoute jar and back up `config/stashroute.json` and `config/stashroute/`; the new version reads old settings and caches, but old versions do not understand rules written by newer ones.

## Good to know

- StashRoute is a client-side mod. The cache is not a live server index: other players, hoppers and chunk unloading all make it drift, and reopening or rescanning a container refreshes it.
- It only uses normal block interaction and the real menus the server sends. It does not open containers remotely, force-load chunks or decide what the server has.
- Vanilla "open container" messages carry no block coordinates, so StashRoute cannot tell when a server plugin swaps in a same-shaped menu. Do not enable automatic transfers on such containers.
- The mod is intended for single-player, or for multiplayer servers that explicitly allow client-side automation and do not run anti-cheat. It does not try to hide from or bypass anti-cheat.
- After an interruption, check the open menu, your cursor and the transit slot before queuing the remaining amount. For a preparation task, see **Inventory → Prepare → Last report**.

## Links

- Source code and issue tracker: https://github.com/csforganization/stash-route
- GitHub releases: https://github.com/csforganization/stash-route/releases
- Baritone: https://github.com/cabaletta/baritone

## License

MIT. See the LICENSE file in the source repository.
