# Batch Toggle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Default batch mode toggles classification; explicit overwrite replaces rules instead.

**Architecture:** Extend the existing preview/apply model with a removal disposition. Retain removed snapshots only in the last batch’s undo receipt, and use the existing topology/session guards before restoring them.

**Tech Stack:** Java 25, Fabric 26.2, JUnit, isolated client smoke.

**Spec:** `docs/superpowers/specs/2026-11-30-batch-toggle-default-design.md`

## Global Constraints

No inventory actions, forced chunk loads, or on-disk format changes. Apply only a current, painted preview. No Git metadata.

## Review Focus

Same-rule removal, stale preview, unloaded and changed target, undo after newer classifications, cached quantity and original scan timestamp.

### Task 1: Domain and undo

- [ ] Change `BatchClassificationTest` to expect default removal; add cached removal/restore and newer-edit assertions and run RED.
- [ ] Add `REMOVE` to `BatchClassification` preview and undo, and a guarded `WarehouseStore.Bucket.restoreClassification` for a previously removed immutable record. Run the targeted test.

### Task 2: Preview and verification

- [ ] Update `BatchClassificationClient` and translations to show mode and distinct removal/overwrite counts, retaining select/apply guards.
- [ ] Extend `MarkerSmoke` to assert default removal, undo, and explicitly selected overwrite; run full offline build and isolated client probe. Update README and release version.
