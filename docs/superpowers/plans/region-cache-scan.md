# Region Cache Scan Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Populate missing or refresh all bound container caches in the current warehouse region.

**Architecture:** Add a region-filtered scan queue to the existing navigation/opening controller. An authoritative full snapshot advances a read-only path, never the pickup planner.

**Tech Stack:** Fabric 26.2, Java 25, Gradle/JUnit, private client fixture.

**Spec:** `docs/superpowers/specs/region-cache-scan.md`

## Global Constraints

No server mod, slot clicks, forced chunks or record format changes. No Git metadata.

## Review Focus

Unscanned vs scanned-empty, unrelated regions, cross-border doubles, stale bindings, empty cursor and main hand, ambiguous open, cancellation and single-click-free menu ownership.

- [ ] Test `RegionScan.targets(region, entries, mode)` for fresh, scanned-empty, external and canonical double keys and observe RED.
- [ ] Add `TransferController.startScan`, scan progress and results, reuse existing verified navigation and full packet handling. Do not send inventory clicks or clear saved inventory.
- [ ] Add cache management entry and localized controls/results; verify Gradle and an isolated client run, and remove temporary artifacts.
