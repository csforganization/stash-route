# StashRoute 0.6.9

For Minecraft Java Edition 26.2 on Fabric. Changes since 0.6.8.

## What's new

- **Three main-hand shortcuts.** Deposit the entire stack in your main hand, enter an amount to withdraw matching items, or walk to and open a container that holds the same item. Withdrawal fills the held stack first, then puts the rest in available inventory slots. Find uses the current warehouse cache to choose a container and checks its live contents before leaving it open. All three shortcuts are unbound by default.
- **In-game shortcut editor.** Edit all eight StashRoute bindings in Mod Menu under **StashRoute settings → Set shortcuts**, or use the **StashRoute** category in Minecraft's controls. Legacy batch-cancel key migration is recorded, and the editor reports when Minecraft fails to save a binding.
- **Simplified Chinese localization.** Mod Menu now shows **聚合仓储** and a Chinese description in Simplified Chinese. Settings titles, the controls category, and task notifications also follow the game language.
- **Safer warehouse saves.** StashRoute checks that a new cache file can be read within the NBT size limit before replacing the previous file.

## Requirements

Install Java 25, Fabric Loader 0.19.5 or newer, Fabric API, and [Baritone API for Fabric 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar) on the client. Portable packing, unpacking, and automatic preparation require [Quick Shulker](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2) and server support for portable opening. Quick Shulker 3.1.0-26.2 is the tested baseline.

## Verification

All 263 JVM tests passed. The release JAR passed the ordinary warehouse and held-item shortcut smoke tests, including key restoration after restart. The Minecraft processes exited successfully. On the test machine, gamescope returned 139 after the JVMs exited.
