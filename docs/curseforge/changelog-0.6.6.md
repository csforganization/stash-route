# StashRoute 0.6.6

Changes since 0.5.4 for Minecraft Java 26.2 / Fabric.

- Build a persistent preparation checklist from the inventory. Add items manually or import material totals from `.litematic` and single-palette structure `.nbt` files without Litematica. Bind a warehouse region to show missing-material HUD counts, including first-level shulker contents.
- Quick Shulker 3.1.0-26.2 is required to open Preparation. Without it, the entry is disabled; ordinary warehouse transfers and the read-only HUD for an existing checklist remain available. Automatic preparation also needs server-side portable-opening support. Inventory Profiles Next, projection mods and Mod Menu are not required.
- Eligible warehouse and portable-shulker actions can be batched, including exact withdrawals. Server updates confirm batches; stopping cannot undo clicks already sent. Optional Mod Menu 20.0.4 exposes fast transfer, batch limits, fast crafting and crafting-surplus return. The default batch limit is 36 groups.
- Automatic crafting batches ingredient placement and eligible result collection, then packs staged output together. A tested 300-plank preparation used 35 workbench clicks, one workbench opening and one shulker opening. Unsafe layouts retain the confirmed per-action route. Unused confirmed crafting output is returned as surplus.
- Reduce repeated work in warehouse target selection, region scan ordering, unpack preflight and batch-classification previews.

Requires Java 25, Fabric Loader 0.19.5, Fabric API and [Baritone API for Fabric 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar). Install StashRoute on the client. Back up your existing JAR, `config/stashroute/` and `config/stashroute.json` if present before upgrading.
