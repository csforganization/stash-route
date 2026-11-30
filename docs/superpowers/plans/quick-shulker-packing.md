# Quick Shulker Packing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Transfer between selected portable shulkers and the warehouse using one empty backpack slot and no server-side StashRoute.

**Architecture:** Gate the panel by Quick Shulker installation and negotiated open-channel availability. Alternate the existing warehouse transfer controller (locked to a single staging slot) with a portable-menu controller; validate each leg against authoritative sync. The workflow pins its session, box snapshots, and scope, and reports partial progress and staged stock.

**Tech Stack:** Fabric 26.2, Java 25, Quick Shulker 3.1.0-26.2, Gradle, JUnit.

**Spec:** `docs/superpowers/specs/quick-shulker-packing.md`

## Global Constraints

No forced load, nested shulkers, creative writes, client inventory prediction, cursor across menus, or public server testing. Never start another leg after a cancelled or ambiguous operation. Handle known no-space/rule failures through ordinary moves only.

## Review Focus

Confirm contents and back item after a portable close, never send warehouse withdrawals to other slots, exclusive runs, actual selected box validation, partial settle, hidden controls and unsupported connections.

- [ ] Add fit/staging regression tests and capture RED.
- [ ] Wire the portable and warehouse confirmed legs via the pure-client workflow and the new panel controls.
- [ ] Verify with focused tests, full build, and a private Quick Shulker loopback fixture. Preserve final JAR and clean local scratch.
