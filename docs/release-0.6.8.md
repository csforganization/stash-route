# StashRoute 0.6.8 发布记录（候选）

## 候选范围

目标是将当前 `main` 发布为 StashRoute **0.6.8**，承接公开 `v0.6.7`（提交 `ebca240`）之后的已提交功能。候选更新日志需重点覆盖：

- 可选 Carpet TIS Addition 大木桶联动：`largeBarrel` 开启时，将面对面相邻的原版木桶作为 54 格容器；客户端观察 Carpet 规则同步，不改服务器设置。
- 三维批量选区与区域内加载容器去重。
- 备货按需使用工作台/切石机，优先玩家背包工作站，必要时才取已扫描仓库工作站。
- 仓库查询、缓存快照、批量操作恢复与偏好设置的后续改进。

CTA/Carpet 是可选联动，不是 StashRoute 必需依赖。多人服务器需要 Fabric Carpet 与 Carpet TIS Addition 并启用 `largeBarrel` 规则，客户端需要 Fabric Carpet 接收规则；单人需要本地安装两者。具体行为及限制以 [README](../README.md) 和 0.6.8 更新日志为准。

## 候选产物

- 客户端候选 JAR：`build/libs/stashroute-0.6.8.jar`，694149 字节，SHA-256 `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459`。仅为本地候选，尚非公开资产。
- JAR 内 `fabric.mod.json` 已核对为 `stashroute` / `0.6.8`；Java 25、Fabric Loader、Minecraft、Fabric API 与 Baritone 依赖字段正确；未嵌入 QA GameTest 类或 CTA/Carpet。
- GitHub 源码包：从最终发布提交运行 `sourceZip` 生成，尚未创建。
- 不发布 `-sources.jar`；CTA/Carpet 不随 StashRoute 捆绑。
- 不得复用 0.6.7 JAR、校验值、文件 ID 或版本 ID。

## 验证状态

- `./gradlew --offline --no-daemon clean build` 分两步运行成功；JUnit 共 256 项，0 失败、0 错误、0 跳过。候选 JAR 内 `fabric.mod.json` 为版本 0.6.8，依赖仍只有 Fabric Loader/Minecraft/Java/Fabric API/Baritone；未嵌入 CTA/Carpet 或 QA GameTest 类。
- **CTA 大木桶候选实测：** 使用官方 Carpet TIS Addition `v1.83.1`（mc26.2，SHA-256 `7b9d113658a97622f8c50bc29e45be34b0c00907544f5f1155b09b0be321b69c`）与 Fabric Carpet `26.2+v260616`。主机加载 Carpet+CTA，访客客户端只加载 Carpet。服务端/客户端 `STASHROUTE_QA_LARGE_BARREL_*_PASS` 均通过：开启规则时配对库存 42，关闭后拆分为两个单桶并显示剩余 18；服务器库存未变。
- **备货/切石候选实测：** 使用 Quick Shulker `3.1.0-26.2`（SHA-256 `799f98ab07844dba2a73efdbabc9d72896dabd425f84ff695924a5002ea08ab2`，本轮未安装 IPN）。`STASHROUTE_QA_STONE_FAST_PASS`、`STASHROUTE_QA_STATIONS_{CLIENT,SERVER}_PASS`、`STASHROUTE_QA_PREPARATION_{CLIENT,SERVER}_PASS`、批量传输/普通库存标记均通过；覆盖按需切石/工作台、优先持有工作站、混装/单品装盒、文件导入、缺料和回存。
- 批量选区 smoke 另有 guest 的 `STASHROUTE_QA_BATCH_RESUME_PASS` 与 `STASHROUTE_QA_BATCH_AREA_PASS`、host/server PASS；截图显示三维选区 HUD 与边框。
- **完整游戏任务仍非通过：** CTA、备货、批量选区三个隔离任务均在功能 PASS 标记之后，客户端关闭触发 watchdog 248，headless launcher segfault/139，Gradle 游戏任务退出非零。`scripts/qa/headless-java.sh` 写出的 `.qa-java-status` 在三次运行均为 248，说明 Java 子进程本身未正常关闭；三次 `qa-compositor.log` 都表明所选后端为 gamescope 3.17.0，host 缺少 Xvfb/xvfb-run，launcher 返回 139。这里确认的是玩法断言通过，不称整条游戏 smoke 通过。历史验收记录了仅装官方 Baritone 的同拓扑对照也触发 248，但这不是本次各组合的全新 control。
- **QA 状态披露：** 2026-12-04 用户在获知隔离游戏任务因客户端 watchdog 248 / gamescope 139 退出非零后明确指示继续发布。本次 Release 可以按用户处置继续，但三个游戏 Gradle smoke 不标为通过；各项实际玩法断言通过及关闭故障分别列明。

- 复现目录 `/tmp/stashroute-qa-R4eQs6Iv`（CTA）、`/tmp/stashroute-qa-92gSH4S9`（备货）及 `/tmp/stashroute-qa-KPKV40hJ`（批量选区）保留，因关闭失败尚未排除；各次 QA 进程均已退出。QA 依赖 JAR 暂存于 `/tmp/stashroute-068-moddeps-t0rnjcuK`，文件哈希与各官方 release 资产匹配。
- 候选工作树与平台文案已通过 3 份 JSON 解析、57 份 Markdown 本地链接/锚点及 `git diff --check`。

## 发布渠道

- GitHub：待本地验收、标签和资产核对后发布 `v0.6.8`；推送/发布前复核工作树、发布提交和资产哈希。
- CurseForge：匿名文件页曾返回 HTTP 403。维护者需登录核对项目/文件列表，确认没有同版本文件后再上传。
- Modrinth：2026-12-04 匿名页面显示“Project not found”。维护者需登录确认既有 Project ID `U8I9wFLG`，不能据匿名页直接新建或上传。
- MC 百科：公共待审列表已显示“聚合仓储 (StashRoute)”。维护者需登录核对现有草稿及审核状态，验收通过且 0.6.8 已公开后更新，勿重复提交。

截至此候选记录更新时，GitHub `v0.6.8` 尚未打标签或公开；GitHub CLI 已登录，将按用户授权继续发布。CurseForge、Modrinth、MC 百科的后台状态仍待维护者登录核对，当前不声称这些平台已上传或公开。
