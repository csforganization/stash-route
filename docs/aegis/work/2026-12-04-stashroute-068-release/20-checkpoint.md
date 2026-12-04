# 检查点与恢复状态

## Current checkpoint

- Goal: 完成 StashRoute 0.6.8 GitHub 发布，并准确记录 CTA、QA 限制和未完成平台渠道。
- Branch / release commit: `main` / post-release documentation checkpoint `b15723b488b44c29ae7d00e9f39410cee2c102ac`; `origin/main` will be updated with this checkpoint commit; release tag `v0.6.8` remains fixed at `f60ef482d15224f2373815c73e464758b2be1ab7`.
- Completed: 用户确认 0.6.8；build/JUnit 256 项通过；CTA largeBarrel、批量选区、备货/切石玩法标记均通过；GitHub Release JAR/source ZIP 已公开，API digest 与本地资产匹配；Release 和各材料保留 watchdog 248 / gamescope 139 非零限制，未称整条烟测通过。
- Published JAR SHA-256: `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459`; source ZIP SHA-256: `d5ad04466097b5b99f6792d6b94e7064ef04f2933c909d41339761e3b8a1a595`.
- Post-release documentation sync commit: `b528738`; first push attempt hit TLS EOF; verified remote `main` still at release commit, then retry push succeeded (`f60ef48..b528738`).
- External status: GitHub v0.6.8 public and hashes verified. CurseForge anonymous HTTP 403; Modrinth anonymous body “Project not found”; MC百科 has public pending-list entry. These three logged-in platform states remain unverified and not uploaded/updated in this session.
- QA limitations: all three isolated game tasks had feature PASS markers but process shutdown status 248 / gamescope 139. Keep corresponding stage directories `/tmp/stashroute-qa-KPKV40hJ`, `/tmp/stashroute-qa-R4eQs6Iv`, `/tmp/stashroute-qa-92gSH4S9` and dependency cache `/tmp/stashroute-068-moddeps-t0rnjcuK` as reproducible evidence; processes exited.

## Current result

GitHub release slice is done. Non-GitHub platform uploads remain manual because anonymous status cannot establish project/file state and logged-in UI was not available. Do not claim those channels released. No further action is required for the GitHub artifact unless a release correction is requested.

## Drift check

Decision: `continue` only for optional manual platform follow-up; GitHub release scope is complete. Preserve the game-task nonzero caveat, keep `v0.6.8` tag immutable, and do not upload to other channels without verifying existing project/version state.
