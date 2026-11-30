# Warehouse Search, Local Scope and Container HUD Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make cached inventory easier to find, inspect and use outside warehouse regions.

**Architecture:** Filter only the panel's rendered catalog. Share scope policy between the panel and transfer execution. Layer a read-only hit-based HUD over the existing world marker extraction flow.

**Tech Stack:** Java 25, Fabric 26.2, Gradle, JUnit.

**Spec:** `docs/superpowers/specs/2026-11-30-warehouse-hud-design.md`

## Global Constraints

Fabric/Minecraft 26.2, Java 25, client only. No dependencies, forced chunk loads, remote opening or storage migration. No Git metadata in this workspace; leave changes in place.

## Review Focus

- Filtering must not alter withdrawal totals nor cancel hidden selections (panel tests and click/drag inspection).
- Across a boundary, either half of a double chest makes it a warehouse container (scope test).
- Unloaded local containers and entry into a warehouse cannot continue a local transfer (scope test and integration review).
- Null inventory is not equivalent to empty inventory (HUD state test).
- Aimed preview must not survive loss of hit or hide the crosshair or hotbar (HUD hit integration and layout tests).

### Task 1: Inventory search

- [ ] Add failing `WarehouseCatalogTest` coverage for localized/custom name, identifier, whitespace/empty query and unchanged aggregate.
- [ ] Implement `WarehouseCatalog.search(String)`; add and place `EditBox` in `WarehouseScreen`/`PanelLayout`; reset stock page and frame on changes, keep painted hit-testing authoritative.
- [ ] Run panel tests and test narrow screens; add English and Chinese labels.

### Task 2: Local container scope

- [ ] Update `WarehouseScopeTest` for outside scope permitting loaded, wholly outside containers only, and for region and overlap behavior remaining intact.
- [ ] Make `WarehouseScope.resolve` use local-loaded mode outside, including no-region worlds. Use its `allows` policy on current candidate keys also at transfer time. Keep start identity stable; reject local transfer after entering a region, and remove unloaded or reclassified candidates.
- [ ] Verify scope tests and controller call path.

### Task 3: HUD and world markers

- [ ] Add marker state and preview grid tests for unscanned versus empty, status priority, component exact totals and fitting/bounded overflow.
- [ ] Keep marker visibility and nearby real container validation; add status accent, distance/focus treatment and a high-contrast depth-tested design. Pass active transfer target via client wiring and keep render submission immutable.
- [ ] Register Fabric GUI HUD for the player's current block hit; reuse catalog aggregation rather than rereading inventory. Show rule summary, cached state and counted items in a bounded grid. Do not send packets. Keep keys localized.
- [ ] Run marker tests and perform integrated review.

### Delivery

- [ ] Update README, run full `clean build`, and report real-client verification scope.
