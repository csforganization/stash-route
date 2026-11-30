# Creative Stock Order Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a stock display order matching the current client's creative tab contents, also in Survival.

**Architecture:** Lazily capture visible category tabs from the current connection using the existing creative registry rebuild API. Take the first rank for each item ID; retain distinct stock entries for component variants and place unlisted items after ranked ones. Filter before sort and page after sort.

**Tech Stack:** Java 25, Fabric 26.2, Gradle, JUnit.

**Spec:** `docs/superpowers/specs/2026-11-30-creative-stock-order.md`

## Global Constraints

Read-only client sort; no creative permission or networking; retain queue and default sorting. Workspace has no Git metadata.

## Review Focus

Items repeated across tabs, unlisted items, pinned variants, search, small-window sort picker.

### Task 1: Creative rank and menu

- [ ] Add catalog tests with duplicated IDs, component variants and unlisted items; observe focused test failure.
- [ ] Add `CreativeStockOrder.firstRanks(Iterable<Identifier>)` and `capture(ClientPacketListener)` plus `StockSort.CREATIVE` and the rank-aware catalog overload. Lazily capture per screen on entry to creative ordering; an unavailable index must not throw out the panel.
- [ ] Fit all choices in the menu and verify the full build; keep only latest distribution and clean test-generated logs.
