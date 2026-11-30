# Container Outline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the floating world glyph with a glowing outline on the container itself.

**Architecture:** Resolve loaded containers as before, extract live shape bounds into immutable frame values, then submit a depth-tested silhouette with translucent strokes.

**Tech Stack:** Minecraft/Fabric 26.2, Java 25, Gradle, Fabric game-test probe.

**Spec:** `docs/superpowers/specs/2026-11-30-container-outline-design.md`

## Global Constraints

Client-only, no new dependencies, no changes to storage, transfers or the aimed inventory card.

## Review Focus

The double chest should have no center seam. An opaque wall, F1 and unclassification must suppress the render. No marks extend above the chest as floating icons. Transfer target emphasis must not pulse rapidly or affect the game’s actual block light.

### Task 1: Replace and verify the world marker

- [x] Add framebuffer assertions to `scripts/qa/MarkerSmoke.java` for a visible outline on the chest and no floating icon. Verify 0.3.0 fails at the chest outline assertion.
- [ ] Update `src/main/java/dev/stashroute/marker/MarkerSelection.java` and `ClassifiedMarkers.java` to capture immutable container keys and live bounds, union double-chest extents, draw only edges with one adjacent camera-facing face, and blend the state-colored halo behind the crisp core.
- [ ] Build offline and re-run the gameplay probe. Review the screenshot, wall occlusion, F1 and unclassification.
- [ ] Update README and deliver the Minecraft 26.2 JAR and a real screenshot. No Git metadata is present in the project export.
