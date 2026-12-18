# StashRoute 0.6.13 发布 - Intent

## TaskIntentDraft

- Requested outcome: 将 26.4 和 26.4.1 适配作为新版本发布至 GitHub，核验 4 份公开 JAR。
- Goal: 将 26.4 和 26.4.1 适配作为新版本发布至 GitHub，核验 4 份公开 JAR。
- Success evidence:
- 完整工作流通过、两平台材料与 CI 交付包一致，发布后匿名下载逐字节核验。
- Stop condition: 未通过完整 CI、依赖或摘要不符，不公开发布。
- Non-goals:
- 不代上传 Modrinth / CurseForge，不改历史标签和发布资产。
- Scope: 从 main 4a8c290 及已验证的 26.4 移植发布；不提交已有的 docs/curseforge/metadata.json 修改。
- Change kinds:
- release
- Risk hints:
- none

## BaselineReadSetHint

- AGENTS.md
- gradle/compatibility.json
- .github/workflows/compatibility.yml

## BaselineUsageDraft

- Required baseline refs:
- AGENTS.md
- gradle/compatibility.json
- .github/workflows/compatibility.yml
- Delivered context refs:
- AGENTS.md
- gradle/compatibility.json
- .github/workflows/compatibility.yml
- Acknowledged before plan:
- AGENTS.md
- gradle/compatibility.json
- .github/workflows/compatibility.yml
- Cited in plan:
- AGENTS.md
- gradle/compatibility.json
- .github/workflows/compatibility.yml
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
- none
- Non-goals:
- 不代上传 Modrinth / CurseForge，不改历史标签和发布资产。

These records are Method Pack drafts / hints, not authoritative runtime decisions.
