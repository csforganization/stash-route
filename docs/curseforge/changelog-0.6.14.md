## StashRoute 0.6.14

**Automatic crafting can plan lecterns from logs and books.** The planner checks which wood types you can supply before trying combinations. It also checks JEI for crafting table recipes when the game only lists a stonecutting recipe. If the search reaches its limit, the report now tells you. Server recipe restrictions still apply.

**Transfers can start straight after closing a chest minecart.** You no longer need to open another container by hand. Repeated copies of the same inventory update during opening no longer interrupt the queue. Unexpected slot changes still stop the task.

- Moving items before saving the first storage rule no longer records the old stock. Reopen or scan the container if its count is pending.
- Material preparation prefers empty shulker boxes that can be returned under your storage rules. Coordinates help distinguish warehouses with the same name.
- Unpacking rechecks space in eligible containers and leaves excess items in the box. Keep the box and staging slots unlocked in Inventory Profiles Next.
- Holding **F10** cancels a draft once. Release and press again to undo the previous batch. Undo also works for recovered double barrels.

### Installation

Close the game, replace the old StashRoute JAR and keep your warehouse settings. Use Java 25, Fabric Loader, the matching Fabric API and the **Baritone Fabric API** build for your game.

- **26.1, 26.1.1 and 26.1.2** use `+mc26.1.jar` with [Baritone 1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0).
- **26.2** uses `+mc26.2.jar` with [Baritone 1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0).
- **26.3** uses `+mc26.3.jar` with [Baritone 1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0).
- **26.4 and 26.4.1** use `+mc26.4.jar` with the [Baritone 1.21.0 community port](https://github.com/MMZaini/baritone/releases/tag/v1.21.0).

For 26.4 and 26.4.1, we tested material preparation with [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4). Multiplayer servers must support portable opening. For extra crafting recipes, the tested optional builds are [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) and [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0). Both are marked beta.
