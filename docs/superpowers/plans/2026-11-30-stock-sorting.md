# Warehouse Inventory Sorting Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the inventory grid six display orders without changing the transfer queue.

**Architecture:** Sort the search results before paging with a pure catalog view. A small screen opened from the warehouse header switches the view and invalidates old click coordinates.

**Tech Stack:** Fabric 26.2, Java 25, Gradle, JUnit.

**Spec:** `docs/superpowers/specs/2026-11-30-stock-sorting-design.md`

## Global Constraints

No new dependencies, disk format, or transfer behavior. Original order is default. No Git metadata in this workspace.

## Review Focus

Large quantities are compared as longs; localized/custom names sort as displayed; ties keep component variants distinct; filtering precedes sorting and paging; changing the view does not reorder queued transfers.

### Task 1: Sort the filtered view

- [ ] Add failing `WarehouseCatalogTest` cases for quantity and name directions, namespace keys, stable ties and search together.
- [ ] Add `StockSort` and `WarehouseCatalog.view(String, StockSort, Locale)` while leaving existing callers of `entries` and `search` unchanged.
- [ ] Add a header button and six-choice screen; switching order resets the stock page only. Run the warehouse tests and whole build, then isolated gameplay probe. Clean test stages and keep the final JAR.
