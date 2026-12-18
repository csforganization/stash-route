# Fabric 26.4 / 26.4.1 移植 - Intent

## TaskIntentDraft

- Requested outcome: 适配 StashRoute Fabric 26.4、26.4.1
- Goal: 适配 StashRoute Fabric 26.4、26.4.1
- Success evidence:
- 矩阵对账、JAR 元数据、逐版测试及实机标记
- Stop condition: 缺依赖时明确未验证项，不宣称正式发布
- Non-goals:
- 不发布、不改存档
- Scope: 现有客户端、矩阵、回归脚本和安装说明；main 4a8c290，保留原有 CurseForge 元数据修改
- Change kinds:
- compatibility
- Risk hints:
- none

## BaselineReadSetHint

- AGENTS.md
- gradle/compatibility.json
- build.gradle
- scripts/qa/README.md

## BaselineUsageDraft

- Required baseline refs:
- AGENTS.md
- gradle/compatibility.json
- build.gradle
- scripts/qa/README.md
- Delivered context refs:
- none
- Acknowledged before plan:
- AGENTS.md
- gradle/compatibility.json
- build.gradle
- scripts/qa/README.md
- Cited in plan:
- AGENTS.md
- gradle/compatibility.json
- build.gradle
- scripts/qa/README.md
- Missing refs:
- none
- Advisory decision: continue

## ImpactStatementDraft

- Compatibility boundary: Compatibility boundary not yet refined.
- Affected layers:
- none
- Owners:
- none
- Invariants:
- 保留旧版、Baritone 必需、共享包逐版测试
- Non-goals:
- 不发布、不改存档

These records are Method Pack drafts / hints, not authoritative runtime decisions.
