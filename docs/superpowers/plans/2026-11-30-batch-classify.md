# Batch Classification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Classify many containers with one chosen rule without individually opening them.

**Architecture:** Reuse the rule editor with a submit callback. Keep batch selection and applying/undoing rules in a client-session controller backed by the existing bucket; pass selected keys to the existing outline renderer.

**Tech Stack:** Fabric/Minecraft 26.2, Java 25, Gradle, JUnit and the isolated client probe.

**Spec:** `docs/superpowers/specs/2026-11-30-batch-classify-design.md`

## Global Constraints

No forced chunk loads, auto-open, movement, transfers or cache format change. No writes before explicit Apply. Existing rules are skipped by default. Workspace is not a Git checkout; no worktree or commit is possible.

## Review Focus

Double-chest selection uses a single canonical key; unloading and shape changes are checked before applying; changing the preview must not auto-apply a different set; an overwrite must preserve inventory; undo must leave later edits and new cache data safe; disconnected or replaced player/level must not retain pending work.

### Task 1: Local batch domain

- [ ] Write `BatchClassificationTest`: toggle canonical keys, preview separate dispositions, apply only the unchanged preview, preserve inventory for overwrites, selective undo.
- [ ] Run the focused tests to see failure before adding implementation.
- [ ] Implement `BatchClassification` with `toggle`, `preview`, `apply` and one-shot `Undo.restore`, backed by the existing `WarehouseStore.Bucket` and a `Function<ContainerKey, Availability>`.
- [ ] Run focused tests.

### Task 2: Minecraft interaction

- [ ] Add `WarehouseScreen` entry beside search and standalone mode for `ClassificationScreen`; keep single-container save/remove unchanged.
- [ ] Add `BatchClassificationClient` and preview, G/H/J controls, session binding, no auto-open, and temporary purple world outline using `ClassifiedMarkers` for selected unclassified and classified targets.
- [ ] Add language resources, README, and isolated gameplay checks. Run full offline build and review the integrated path before delivering.
