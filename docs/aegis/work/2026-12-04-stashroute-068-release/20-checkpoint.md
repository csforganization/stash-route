# 检查点与恢复状态

## Current checkpoint

- Goal: 已公开 StashRoute 0.6.8，保留 CTA、验收状态和未完成平台渠道的准确记录。
- Branch / release commit: `main` / `f60ef482d15224f2373815c73e464758b2be1ab7`，tag `v0.6.8`；该 release commit/tag 已推到 GitHub，`origin/main` 同步。已发布标签保持不变。
- Completed: 离线 `clean build` 成功，JUnit 256 tests / 0 failures / 0 errors / 0 skipped；CTA largeBarrel、batch selection 和 preparation/stations/stonecutter 游戏玩法 markers 都 PASS；GitHub release JAR 与源码包 SHA-256 和 API digest 匹配；GitHub Release 公布了完整 watchdog/launcher 非零说明。
- Published artifacts: JAR `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459`; source archive `d5ad04466097b5b99f6792d6b94e7064ef04f2933c909d41339761e3b8a1a595`.
- QA caveat: 三个隔离游戏任务玩法标记通过，但 Java shutdown status 248、gamescope launcher 139，完整 Gradle game smoke 非零；没有宣称 smoke 通过。
- External status: GitHub v0.6.8 public. CurseForge anonymous HTTP 403; Modrinth anonymous content “Project not found”; MC百科公开待审列表曾显示 StashRoute。三者登录状态及已有版本/条目仍未核实，本轮未上传/更新。
- Current uncommitted delta: 发布之后的 README/渠道清单/元数据状态同步和 QA caveat 文案补充。候选/主发布提交已是公开 release tag 的快照；后续只需提交/推送发布状态同步文档，不改、不移动 tag。

## Next action

对上述发布后文档差异做 JSON/link/diff check，提交一个仅文档状态同步的 commit 并推送 `main`；核查 release API 资产 digest 和 tag 仍指向 `f60ef48`。不要尝试未经登录核实的 CurseForge/Modrinth/MC百科上传。

## Drift check

Decision: `continue` for post-release documentation synchronization. User authorized GitHub release after being informed of nonzero shutdown behavior. Preserve the distinction: gameplay markers passed; full game tasks did not exit successfully. No claim of upload to other platforms.
