# StashRoute 0.6.8

Changes since 0.6.7 for Minecraft Java 26.2 / Fabric.

- **Optional Carpet TIS Addition integration:** when its `largeBarrel` rule is enabled, oppositely facing adjacent barrels are treated as one 54-slot container. QA tested Fabric Carpet 26.2+v260616 and Carpet TIS Addition 1.83.1 for MC 26.2. The client observes Carpet's rule sync; it does not issue commands or alter server settings. In multiplayer, the server needs Fabric Carpet and Carpet TIS Addition with the rule enabled, and the client needs Fabric Carpet to receive the rule. In single-player, install both mods. This is optional; StashRoute does not require either mod.
- **3D batch classification:** select a loaded-container area using two corners, preview the result, apply or undo; double chests and supported large barrels count once. Unloaded chunks are not forced to load.
- **Preparation workstations:** automatic preparation can use eligible crafting-table or stonecutter recipes. It prefers a workstation already in the inventory and may fetch one from scanned warehouse stock only when the selected recipe needs it; the workstation remains with the player. Recipe and inventory checks may leave unsupported/server-specific processing for manual handling.
- **Warehouse and interaction refinements:** improve cache queries and repeated inventory previews, preserve batch-selection behavior across screen transitions, and make preference saving/recovery safer while preserving unrelated settings.
- Existing confirmation and recovery limits remain: actions are not atomic, server confirmation governs reported transfers, and stopping cannot undo clicks already sent.

**QA note:** CTA large-barrel, batch-selection and preparation gameplay assertions passed in isolated probes. The complete Gradle game-test tasks still exited nonzero after assertions because the client shutdown watchdog returned 248 and the gamescope launcher returned 139. These are not full smoke-task passes.

Requires Java 25, Fabric Loader 0.19.5 or newer, Fabric API and [Baritone API for Fabric 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar) on the client. Portable packing, unpacking and automatic preparation also require [Quick Shulker 3.1.0-26.2](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2) with server support for portable opening. Carpet integrations are optional and are not bundled.
