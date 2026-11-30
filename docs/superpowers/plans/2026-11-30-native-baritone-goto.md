# Baritone Goto Implementation Plan

> **For agentic workers:** Implement in place (this source delivery has no Git metadata). Use TDD and verify the packaged mod in the isolated Fabric QA runner.

**Goal:** Require official Fabric Baritone 1.19.0 on Minecraft 26.2 and use its native goto process to reach classified containers from cached coordinates.

**Architecture:** `BaritoneWalker` dispatches the native `goto x z` for an unloaded destination and uses Baritone's own `GoalGetToBlock` near a verified container. `TransferController` retains the final reach, menu, and inventory checks. A small settings lease restores only values still owned by StashRoute and defers config-file writes until restoration.

**Tech Stack:** Fabric 26.2, Java 25, official Baritone 1.19.0 API, JUnit and isolated client QA.

## Global Constraints

- No custom path search, path geometry or fixed distance/route-length limit, keyboard injection, or no-Baritone fallback.
- Preserve current warehouse membership, dimension and menu checks. A cached position authorizes walking, not opening.
- No takeover of a public Baritone goal issued by the user; cancel only our goal and restore settings even after failure or interruption.

## Review Focus

- The far destination begins outside the client's loaded chunks; success requires exactly one legitimate container open after walking.
- F8 and independent Baritone takeover must not dispatch container interactions; original values return and temporary settings do not leak into persistent files.
- Start and packaging must require official Baritone and must not bundle it inside the StashRoute JAR.

### Task 1: Dependency and route

- [ ] Run the dependency regression and record the missing hard dependency as RED; stage the old JAR for the far-route gameplay RED.
- [ ] Add `baritone: 1.19.0` to Fabric metadata and a checked official compile/runtime dependency; use portable download or a local Gradle property.
- [ ] Replace the walker and private ABI hooks with public Baritone commands/goals and a settings-save hook. Keep authoritative checks at the actual opening boundary and remove old walking classes/config/test assumptions.
- [ ] Run `./gradlew --offline build` with the verified local Baritone JAR and rerun isolated gameplay QA against the resulting JAR.
