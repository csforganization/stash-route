# StashRoute 0.6.8 发布候选

## Requested outcome

准备 StashRoute 0.6.8，纳入 GitHub `v0.6.7` 标签之后的当前 `main` 变更，特别是可选 Carpet TIS Addition `largeBarrel` 联动；新版本号已由用户确认。

## Scope and non-goals

- 基线：Minecraft 26.2 / Java 25 / Fabric Loader 0.19.5 / Fabric API 0.161.0+26.2。
- 代码基线：`main` HEAD `a9f60178ea2fd6bbf115322f2a34d6b39b6298e9`；发布基线 `v0.6.7` / `ebca240`。
- 包含 CTA 大木桶、三维批量选区、工作台/切石机按需备货以及仓库查询/配置后续改进的发布描述。
- 不修改 0.6.7 标签、旧产物或历史 SHA；不将可选 Carpet/CTA 声明为 StashRoute 必需依赖。
- 未经新鲜验收不得标记候选 ready，也不得打标签、推送或上传平台。平台后台登录/提交不在本会话可用能力范围内；不索取凭据。

## Baseline refs

`docs/aegis/plans/2026-12-04-stashroute-068-release.md` · `gradle.properties` · `README.md` · `docs/acceptance-26.2.md` · `scripts/qa/README.md` · `scripts/qa/run-smoke.sh` · `docs/release-0.6.7.md`。

## Change necessity and compatibility

版本号必须由 0.6.7 升至 0.6.8，才能与公开二进制快照区分。CTA 仍是可选：多人服务器需 Fabric Carpet + Carpet TIS Addition 并启用规则，客户端需 Fabric Carpet 收到规则；StashRoute 本身不更改服务器规则、不捆绑 CTA。

## Stop conditions

- 全量 JVM 构建失败、验收断言失败或候选 JAR 与记录哈希不一致。
- CTA/Carpet TIS Addition 或 Quick Shulker 验收依赖缺失，或公开平台后台状态/已有文件无法核实。
- 游戏玩法断言成功但 JVM/Gradle 退出非零时，分别报告，不把整条 QA 记为通过。
