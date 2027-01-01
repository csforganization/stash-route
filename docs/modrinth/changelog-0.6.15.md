## StashRoute 0.6.15

**Auto-craft before unlocking recipes.** Open Material Preparation, add your items and enable Auto crafting. Standard shaped and shapeless crafting table recipes work without a recipe book entry when the server allows manual crafting. JEI is optional.

- Preparation checks alternative recipes for every requested item and its intermediates, even on long lists. It can use a different recipe if your known one needs materials you lack.
- When the server does not sync a recipe family, StashRoute can read standard recipes of that type bundled with the game and installed mods. It checks Fabric load conditions against the current client. JEI can contribute additional public crafting table recipes.
- Recipes such as cake and honey blocks now return empty buckets and glass bottles to the staging slots. The surplus setting controls whether those containers go back into storage. A new recipe preview for an empty bottle no longer interrupts collection.
- In a Minecraft 26.2 multiplayer test, a single list returned a billiards cue, a billiards table, a book and five oak slabs. All four recipes were locked at the start. The guest returned all eight items both with and without JEI.

Servers can enforce limited crafting or change recipes with data packs. The report now identifies the limited crafting rule. If two recipes use identical inputs for different outputs, the server decides which item can be crafted. StashRoute checks the actual result before collecting it. Furnaces, machines and special recipes with dynamic outputs are outside the crafting table workflow.

### Installation

Close the game, replace the old StashRoute JAR and keep your warehouse settings. Use Java 25, Fabric Loader, the matching Fabric API and the **Baritone Fabric API** build for your game.

- **26.1, 26.1.1 and 26.1.2** use `+mc26.1.jar` with [Baritone 1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0).
- **26.2** uses `+mc26.2.jar` with [Baritone 1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0).
- **26.3** uses `+mc26.3.jar` with [Baritone 1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0).
- **26.4 and 26.4.1** use `+mc26.4.jar` with the [Baritone 1.21.0 community port](https://github.com/MMZaini/baritone/releases/tag/v1.21.0).

For 26.4 and 26.4.1, we tested material preparation with [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4). Multiplayer servers must support portable boxes and workbenches. For extra crafting recipes, the tested optional builds are [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) and [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0). Both are marked beta.
