# 检查点与恢复状态

## Current checkpoint

- Goal: 产出可验证的 0.6.8 发布候选并覆盖 CTA 联动，不声称已发布。
- Branch / HEAD: `main` / `a9f60178ea2fd6bbf115322f2a34d6b39b6298e9`，领先 `origin/main` 4；沿用此前 TaskStartSnapshot，保留上一轮未提交文档改动、未跟踪 `docs/README.md` 和新建的计划/候选材料。
- Completed: 用户确认版本号 0.6.8；记录发布计划；更新版本属性、三渠道候选说明和 0.6.8 changelog；`clean` 成功，`build` 成功；JUnit 46 suites / 256 tests / 0 failures / 0 errors / 0 skipped；候选 JAR 元数据版本正确，SHA-256 `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459`。
- Fresh static verification: all 3 platform metadata JSON files parse; local links/anchors pass in 57 Markdown documents; `git diff --check` passes. JAR still hashes to `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459` (694149 bytes).
- Active slice: create and verify the GitHub v0.6.8 release commit/tag/assets; preserve the game-task nonzero status in notes. Other platforms remain manual/unverified.
- Functional smoke results: batch-resume/area selection markers PASS; CTA paired 42 then split into 18+24 markers PASS; preparation/stations/stonecutter markers PASS. Both host and guest/server stock assertions were present.
- Full game-task result: all three isolated runs exit nonzero after assertions. Each stage `.qa-java-status` is 248; each compositor log shows gamescope 3.17.0 and launcher status 139. Host lacks Xvfb/xvfb-run, so there is no alternate supported backend available in this environment. Preparation thread dump shows Baritone `pool-4-thread-*` idle/waiting during client shutdown. Existing acceptance records the same 248 in a same-topology Baritone-only control; that historical control reduces, but does not eliminate, uncertainty about attribution in all current scenarios.
- Preserved diagnostics: `/tmp/stashroute-qa-KPKV40hJ` (batch/area), `/tmp/stashroute-qa-R4eQs6Iv` (CTA), `/tmp/stashroute-qa-92gSH4S9` (preparation). Each run's game process was confirmed exited. QA dependency JARs staged at `/tmp/stashroute-068-moddeps-t0rnjcuK`; hashes verified against official release assets.
- Release disposition: User authorized GitHub release after shutdown disclosure；CurseForge、Modrinth 和 MC百科需维护者登录核对，不执行重复上传/提交。

## Next action

Create the 0.6.8 release commit from the scoped current worktree after final verification; rebuild from that committed snapshot, run `sourceZip`, create annotated tag, push `main` and tag, publish GitHub assets/notes. Afterward refresh GitHub asset hash/URL and state in this checkpoint. Do not report the Gradle smoke as successful; leave other platform state unclaimed.

## Drift check

Decision: `continue` under explicit human release disposition. The user authorized publishing after the watchdog/launcher failure and feature PASS evidence were reported. Preserve the failure in release notes; do not present a full smoke success. Verify candidate snapshot/tag/assets before GitHub publication and keep unauthenticated platform states separate.
