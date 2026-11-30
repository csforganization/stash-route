# StashRoute Warehouse Polish Implementation Plan

> **For agentic workers:** Execute each task independently with a regression test before production changes; review the integrated diff against the design.

**Goal:** Make multi-slot deposits use a single open container where possible, and improve navigation and in-game usability on the existing client.

**Architecture:** The transfer controller retains its verified vanilla menu between eligible consecutive orders. Baritone is an optional scoped walker; GUI placement, rule selection, and world extraction keep their own small boundaries.

**Tech Stack:** Minecraft Java 26.2, Fabric Loader 0.19.5, Fabric API 0.161.0+26.2, Java 25, JUnit, isolated TCP game tests.

**Spec:** `docs/superpowers/specs/2026-11-29-stashroute-warehouse-polish-design.md`

## Global Constraints

- Client only; exact game version 26.2; existing saved warehouse format unchanged.
- Real container use/reach and real server synchronization remain authoritative; cancellation never sends another slot click.
- Only move under an explicit queue; never mine, place, interact with doors, or take over unrelated navigation. Never change a user's mod settings file.
- QA uses a private fixture; only replace StashRoute in the user instance after verification, with a rollback copy.

## Review Focus

- Next queued item rejected by the current rule or capacity: advance safely without treating an old menu as authorization for another item.
- Baritone absent, busy, losing focus/ownership, or cancelled: release owned movement and temporary settings without cancelling unrelated work.
- Vanilla recipe book can reposition the panel; buttons follow the panel without sitting on slots and remain accessible.
- Temporarily missing registry IDs survive an edit; search and hover show actual game items, and rules remain item-type based.
- Opened GUI or changed dimension never renders stale world markers, and both halves of a double chest generate one marker.

### Task 1: Retain a valid menu between queued deposits

**Files:** `TransferController.java`; `scripts/qa/TransferSmoke.java`.

- [ ] Add TCP test: two different slots deposited to one eligible barrel, server item counts both correct, exactly one automatic vanilla menu opening; see it fail on 0.1.0.
- [ ] Before advancing a completed deposit, reuse its existing binding only if no click/cursor remains, exact target still belongs to scope and accepts the next item, and real menu slots permit a planned next deposit. Preserve order counters and normal selection on target changes.
- [ ] Run isolated TCP and default tests; confirm no regressions in cancellation and partial capacity.

### Task 2: Optional real Baritone walker

**Files:** new `navigation` package, optional input guard mixin, `StashRouteClient.java`, localization, isolated navigation QA.

- [ ] Reproduce 0.1.0 unable to follow a route with a rise/turn or longer than the old cap. Verify pinned binary's navigation, ownership and input boundaries.
- [ ] Implement a `TransferController.Walker` using an owned Baritone path to real stand goals; return fallback or interruption appropriately. Release movement/settings on finish, focus loss, manual interruption, or F8. Do not open a container from Baritone.
- [ ] Verify path across the fixture, unchanged world, and no movement/interaction after F8; test without Baritone too.

### Task 3: Vanilla-anchored controls and rule item picker

**Files:** `ClassificationScreen.java`, new focused UI helpers/tests, `StashRouteClient.java`, localization.

- [ ] Add layout/catalog regressions before changes; verify real panel when the JEI overlay is loaded.
- [ ] Position controls above/inside title strip of the current vanilla menu footprint without blocking slots, preserving all existing active/cursor gates.
- [ ] Render searchable non-empty registry item grid with vanilla `setTooltipForNextFrame`, click-to-toggle, stable selected IDs, localized labels, and preserved validation/persistence behavior.

### Task 4: World markers

**Files:** new `marker` package and tests, `StashRouteClient.java`.

- [ ] Add tests for dimension/scope, block revalidation, distance bounds, and duplicate canonical entries.
- [ ] Use the exact 26.2 Fabric world extraction/submission events to submit a short, depth-tested indicator for loaded verified container keys.
- [ ] Verify presence in world render and absence for unloaded/foreign/replaced containers.

### Task 5: Integrate, verify, deliver

- [ ] Review code and audit changed boundaries; run `./gradlew --offline --console=plain clean build sourceZip`; verify a rebuilt release from the archive.
- [ ] Run private 26.2 runtime checks and document which third-party pins and scenarios actually ran. Reversibly update only StashRoute, not launcher settings or the game process.
