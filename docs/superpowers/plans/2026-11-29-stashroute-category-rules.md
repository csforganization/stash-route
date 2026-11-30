# Category rules for 26.2

> **For agentic workers:** implement after a failing regression; run the isolated client and review the integrated changes.

**Goal:** Make vanilla and loaded mod categories selectable as automatic deposit rules.

**Architecture:** Read vanilla's rebuilt creative-tab display into a per-use immutable catalog. Persist stable category IDs using `Rule` and resolve against the catalog only during deposits.

**Tech Stack:** Minecraft 26.2 / Java 25 / Fabric; existing NBT codec, JUnit, isolated Fabric client QA.

**Spec:** `docs/superpowers/specs/2026-11-29-stashroute-warehouse-polish-design.md`.

## Constraints and review focus

- Exact 26.2, no new mandatory dependency. No item is admitted by a missing category. Never change inventory contents when configuring a rule.
- Old modes remain readable. Cache aggregation and withdrawals ignore deposit restrictions. Extra checks cover multiple choices (OR), unavailable restored choices, and component-bearing stacks.

## Match and persist

- [ ] Add tests in `src/test/java/dev/stashroute/transfer/TransferInventoryTest.java` and `src/test/java/dev/stashroute/storage/WarehouseStoreTest.java`: multi-category deposits, fail-closed on missing definitions, unrestricted withdrawal, and round-trip stable IDs without rewriting old modes.
- [ ] Add `Rule.Mode.CATEGORY` and `Rule.accepts(ItemStack, Rule.CategoryMembership)`. Pass the same active category snapshot through `TransferController.Access.categoryMembership()` when ranking, validating, or reusing a real menu.

## Catalog and picker

- [ ] In `src/main/java/dev/stashroute/client/CreativeCategoryCatalog.java`, index built-in and mod category entries from vanilla's current tabs and registered item namespace fallbacks; exclude search/hotbar/inventory. Use actual display tab names, item IDs and an optional icon.
- [ ] Let `ClassificationScreen` filter and toggle these choices, optionally remove a missing saved category, and require at least one before saving. Preserve item-picker drafts, inspection tooltip, and all real menu guards.
- [ ] Run JUnit and use real in-game input and server counts to validate the final category mode. Document actual coverage.
