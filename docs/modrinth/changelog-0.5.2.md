# StashRoute 0.5.2 — first CurseForge release

Initial public release for Minecraft 26.2 / Fabric. Requires Fabric API 0.161.0+26.2 and Baritone 1.19.0.

**Container classification**
- Classify chests, trapped chests, barrels and any placed shulker box colour with whitelist, blacklist, max stack size or creative-tab rules.
- Double chests merge into a single 54-slot entry and share one outline.
- Outline and crystal faces by state (untracked, empty, stocked, full, current target), occluded by solid blocks.
- HUD shows the rule and merged stock of the container under the crosshair.

**Warehouse**
- Rectangular warehouse regions via the F9 editor or the Xaero world map; overlapping regions selectable from the panel.
- Local stock cache with search, sorting and paging; shift-click and drag multi-select.
- Transfer queue with editable amounts; the queue only plans, it never moves items on its own.
- Region stock scanning of un-scanned or all containers, reading each menu once.
- Batch classification with sneak + right-click selection, H preview, apply and undo; **F10** exits selection mode.

**Automation**
- Baritone-driven travel: `goto X Z` for unloaded targets, then `GoalGetToBlock`, with up to three fallback positions.
- Confirmed transfers only: the container is verified within reach and in view, the normal main-hand interaction is sent, and transfers happen only after the real menu arrives.
- Shulker pack / unpack modes when Quick Shulker 3.1.0 is installed and supported by the server.

**Integration and data**
- Optional Xaero's World Map 1.47.2, Xaero's Minimap 26.6.2 and XaeroPlus 2.37.2 support.
- Per-server / per-save settings and caches under `config/stashroute/`, isolated by address and dimension.
- Legacy 0.4.0 **J** binding migrates to **F10**; all other custom key binds are preserved.
