# StashRoute 0.6.7

Changes since 0.6.6 for Minecraft Java 26.2 / Fabric.

- Packing and unpacking now prefer native quick-move when the resulting slots and quantities can be verified. When an exact quantity or protected slot prevents quick-move, compatible clicks are sent together rather than waiting between stacks.
- Portable crafting can collect several stacks with fewer workbench actions. If native quick-move would write into a protected slot, results are collected in a bounded wave and deposited only into designated staging slots. In the 300-plank test, workbench clicks fell from 35 to 16.
- Eligible items are not filtered by mod namespace. Unpredictable custom menus and item behavior retain per-action confirmation. Server confirmation still determines what counts as transferred, and stopping cannot undo actions already sent.

Requires Java 25, Fabric Loader 0.19.5 or newer, Fabric API and [Baritone API for Fabric 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar) on the client. Portable packing, unpacking and preparation also require [Quick Shulker 3.1.0-26.2](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2) with server support for portable opening. Replace the old StashRoute JAR rather than installing both versions.
