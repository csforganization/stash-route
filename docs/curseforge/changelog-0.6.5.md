# StashRoute 0.6.5

Changes since 0.5.4 for Minecraft Java 26.2 / Fabric.

- Build a persistent preparation list from the inventory. Add items manually or import material totals from `.litematic` and single-palette structure `.nbt` files without Litematica.
- Bind a warehouse region to include its known stock in the missing-material HUD. The HUD also counts first-level shulker contents. Press **F7** to page through the list.
- With Quick Shulker 3.1.0-26.2 and server support, prepare materials from storage, optionally craft missing items, and pack and return the filled boxes. The task report separates confirmed results from shortages and execution failures.
- Batch eligible warehouse and portable shulker actions, including exact withdrawals. Optional Mod Menu 20.0.4 exposes fast transfer, batch limits, fast crafting and crafting surplus return. The default limit is 36 groups. Unsupported actions keep per-action confirmation. Batches are confirmed by server updates and cannot be undone by stopping.

Requires Java 25, Fabric Loader 0.19.5, Fabric API and [Baritone API for Fabric 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar). Install StashRoute on the client. Back up your existing JAR, `config/stashroute/` and `config/stashroute.json` if present before upgrading.
