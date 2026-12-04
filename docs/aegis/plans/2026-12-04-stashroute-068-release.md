# StashRoute 0.6.8 发布计划

## Goal

发布当前 `main` 的 StashRoute **0.6.8**，并在更新日志与各渠道材料中如实覆盖 `v0.6.7` 之后的变化，特别是 Carpet TIS Addition（CTA）的 `largeBarrel` 联动。最终交付包含可校验候选 JAR、匹配的版本/渠道材料、验收状态与无法由本会话完成的后台发布项。

## Architecture / Change Necessity

- 唯一运行时实现仍归 StashRoute 客户端；CTA/Carpet 提供规则和网络同步，StashRoute 仅观测 `largeBarrel` 状态并基于该状态配对容器，不引入必需运行时依赖。
- 不改代码逻辑：发布版本必须递增 `gradle.properties` 中的版本号，才能区分已公开的 0.6.7 标签资产与当前 `main`。用户已确认新版本号为 0.6.8。
- **Change Necessity:** 不变更版本号就无法安全地为新增行为制作独立发布物；将 CTA 功能补写进 0.6.7 会错误描述旧标签/JAR。最小边界是版本字段、0.6.8 发布/更新日志、平台材料与机器可读元数据；除非验收暴露实际缺陷，不扩大到功能实现。

## Approved scope and acceptance

- 基线：Minecraft 26.2 / Java 25 / Fabric Loader 0.19.5 / Fabric API 0.161.0+26.2。
- 比较边界：Git `v0.6.7` (`ebca240`) 至当前 `main` HEAD `a9f6017`。包括 0.6.7 标签后提交 `6330101`、`0ed8469`、`1b9fd61`、`a9f6017` 的已跟踪变化；上一轮已存在的工作区文档编辑保留，不以当前工作区 JAR 作为新版本证据。
- 更新日志须覆盖经源码/验收核实的用户可见变化：CTA 大木桶配对与规则同步、三维批量选区、按需工作站/切石备货、仓库缓存/查询优化、偏好保存与操作恢复改进，以及同批速率与安全边界。历史 0.6.7 内容不重写。
- CTA 文案须明确：多人时服务器需安装 Carpet 与 Carpet TIS Addition 并开启 `largeBarrel`，客户端需安装 Fabric Carpet 接收规则；单人需本地装相应模组。它是可选联动，不是 StashRoute 必需依赖。
- 版本通过条件：版本字符串与 JAR 元数据均为 0.6.8；全量 JVM build 通过；隔离 QA 覆盖 CTA 大木桶、批量选区/恢复、备货/切石工作站与普通转移；记录游戏进程退出码及玩法断言，不能把已知 Baritone/JVM shutdown 异常隐去或记作整条烟测成功；候选 JAR 哈希与随附元数据一致。
- **2026-12-04 owner disposition:** 在已知三个隔离 smoke 均为功能 markers PASS、但客户端退出 248 / gamescope 139 的证据已披露后，用户指示“可以发布了”。按该授权继续发布 GitHub 0.6.8，并在 Release/文档中保留 QA 子进程和整条任务非零的限制；不得宣称 smoke 命令通过。此授权不代表 CurseForge、Modrinth、MC 百科已登录或已上传。

## Required baseline refs

- `gradle.properties`、`build.gradle`、`src/main/resources/fabric.mod.json`
- `docs/release-0.6.7.md`、`docs/acceptance-26.2.md`
- `README.md`、`scripts/qa/README.md`、`scripts/qa/run-smoke.sh`
- `docs/modrinth/`、`docs/curseforge/`、`docs/mcmod/` 的现有描述、清单和 metadata
- `docs/aegis/work/2026-12-04-project-audit/90-evidence.md`：256 项 JVM 测试与现有玩法检查是审查前证据，必须区分于 0.6.8 新鲜验证

## Compatibility and release boundary

- 不改变 0.6.7 标签或其公开二进制；不复用 0.6.7 的 SHA/文件 ID。
- CTA 与其他可选集成保持可选；不把 Carpet/CTA 加进 `depends` 或发布平台必需依赖。
- 0.6.8 候选需从当前 `main` 对应的源码快照构建。发布前不能混入未经审阅的工作区内容，不能覆盖或删除用户现有文件、日志或 QA 证据。
- 禁止在公开发布完成前把 `main`、本地同名 `build/libs` 产物或“当前版本号仍是 0.6.7”的构建误标为已发布 0.6.8。

## TDD Route

- Mode: off
- Decision: skipped
- Strict authority: none
- Test posture: 发布版本/文档变更，不添加产品行为；运行 JVM 全量构建和针对当前功能的隔离端到端场景。
- Reason: 用户未要求 test-first；版本发布仍须 fresh verification。
- Verification: `./gradlew --offline --console=plain clean build`；使用 0.6.8 JAR 运行 `scripts/qa/run-smoke.sh` 支持的隔离场景，并逐项检查产物元数据、哈希、链接和 JSON。

## Tasks

1. **核实发布差异与验收依据** — 对照标签和 HEAD，逐项检查 CTA、批量选区、工作站/切石、缓存/偏好修订及对应测试/QA 场景；校正不准确的历史或当前描述。文件范围：代码、测试、QA 文档（只读；如发现产品缺陷则暂停并重新定范围）。
2. **生成 0.6.8 发布材料** — 将 `gradle.properties` 升至 0.6.8；新增 `docs/release-0.6.8.md`、`docs/modrinth/changelog-0.6.8.md`、`docs/curseforge/changelog-0.6.8.md`；更新两平台 description、publishing checklist 与 metadata，以及 MC 百科正文/元数据/收录清单中的版本及 CTA 内容；更新 README 版本边界和文档索引。不得更改 0.6.7 历史记录/哈希。
3. **构建与功能验收** — 执行全量 JVM 构建；基于新建的 JAR 运行 `--large-barrel`、`--batch-resume`、`--preparation` 和必要的普通转移场景。按 `AGENTS.md` 记录并安全清理本轮临时 QA 目录；未解决故障需保留证据并停止发布。
4. **产物与发布检查** — 核对 `fabric.mod.json` 版本、Java/Loader/API 约束、SHA-256、JAR 内容与非测试依赖；检查更新日志、三平台文案、metadata JSON 和本地链接。输出平台人工核验/登录步骤；仅在当前授权范围和可用后台支持下执行外部上传，否则保持为待办，不把准备当发布。

## Plan pressure / execution route

- Ownership/contract/retirement：本轮无新运行时 owner、API 或迁移；若验证发现代码缺陷、依赖声明冲突或平台合同变化，暂停发布计划并重新评估。
- Complexity: within-budget；版本/文案/元数据修改，运行时实现不变。
- Execution route: inline。发布材料共享同一版本快照，避免并行写入同一说明。
- Branch/TaskStartSnapshot: `main`, HEAD `a9f60178ea2fd6bbf115322f2a34d6b39b6298e9`, upstream ahead by 4. 初始工作区含同一会话前序审查产生的文档变更及 `docs/README.md`；用户确认继续发布后，这些相关文档被纳入此次候选快照，不重置、不清理，其他临时 QA stage 保留作证据。工作树列表仅当前 checkout。
- Stop: 功能断言、JVM 测试或 JAR 一致性失败时停止；游戏任务非零须在 Release 中完整披露，不能报告为 smoke 通过。用户已明确授权在此披露下继续 GitHub 发布；CurseForge/Modrinth/MC 百科登录状态未确认时不上传、不重复创建条目。
