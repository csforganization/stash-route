# Task HUD and Toasts Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use subagent-driven-development (recommended) or executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show task progress outside chat and announce each terminal result exactly once.

**Architecture:** `TaskFeedback` holds one accepted task's presentation, with separate notification and diagnostic output sinks. `StashRouteClient` updates it from existing controllers after ticks and binds rendering and native Toasts.

**Tech Stack:** Java 25, Fabric API, Minecraft 26.2, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-01-task-status-hud-design.md`

## Global Constraints

- No chat/action-bar writes, dependency changes, or task/packet behavior changes.
- Keep English and Simplified Chinese messages and retain recovery information.

## Review Focus

- A task that finishes before its first tick still gets one notification; the next identical task also gets one.
- Pack workflow suppresses its inner transfer's terminal result.
- Partial scans retain failure coordinates in diagnostics but do not enqueue a Toast per container.
- Pack staging and recovery warnings are in the same Toast as its result.
- Cancel/failure is not described as success; progress is cleared before popup dispatch.

### Task 1: Implement and integrate feedback

**Files:** `src/main/java/dev/stashroute/client/TaskFeedback.java`, `StashRouteClient.java`, `src/test/java/dev/stashroute/client/TaskFeedbackTest.java`, `src/main/resources/assets/stashroute/lang/{en_us,zh_cn}.json`, `README.md`.

**Interfaces:** `TaskFeedback(Consumer<Component> popup, Consumer<Component> diagnostic)`, `begin()`, `pending()`, `progress()`, `update(Status, ScanStatus, boolean, long, long, Component)`, `finishTransfer(Status, ScanStatus, List<OrderResult>)`, `finishPack(Summary, boolean)`, `notify(Component)`. Completion consumes the accepted task independently of its status values.

- [x] Add tests using real transfer/scan/pack records and visible popup/diagnostic outputs. Assert that cancelled results clear the HUD, identical runs each emit once, pack progress takes precedence, and recovery/staging remains visible while detailed entries stay in diagnostics.
- [x] Run `./gradlew test --offline --tests '*TaskFeedbackTest'`; expect failure for the missing presentation class.
- [x] Implement state and presentation; bind the overlay to both HUD and container rendering and route user notifications to native Toast, diagnostics to the client log. Document player-visible behavior.
- [x] Run `./gradlew build --offline`; expect build and full suite to pass. Review lifecycle, translations, and UI API registrations.
- [x] Review follow-up: report a pending result before accepting a new task; include already-confirmed final moves when a portable task stops. `./gradlew build --offline` passed all 135 tests.
- [x] Retain the compiled mod JAR; remove intermediate files from this run and commit on the isolated branch.
