# StashRoute 0.6.12 发布计划

**目标与已确认范围。** 最新公开版本是 GitHub v0.6.11。发布 0.6.12 到 GitHub，纳入 `38cba64`（大木桶恢复）和 `2e4f3ec`（缺料停止）。Modrinth/CurseForge 准备英文日志、上传清单与精确元数据，不上传、不声称发布。没有新的运行代码变更；TDD mode off / skipped，重新验证成品。不会承诺缺规则的每次重连自动恢复，也不声称已在 CFS 实服证实回存失败原因。

**基线与边界。** 起点 `main`/`2e4f3ec`，远端 main `7d61e13`；保留工作树既有的 `docs/curseforge/metadata.json` 修改。以 `AGENTS.md`、`gradle/compatibility.json`、`build.gradle`、`.github/workflows/compatibility.yml`、上一版 GitHub Release 为准。Java 25/Fabric；26.1、26.1.1、26.1.2 同一 JAR/SHA，26.2、26.3 独立。保持真实功能验证、接口绑定、未验证组合分开。包名/版本/精确游戏版本/依赖/SHA 同源。

1. 核对 Mojang 正式版本与矩阵，按三条线构建 0.6.12 JAR；校验 Fabric 元数据与 SHA-256，记录成品标识。
2. 更新项目说明的现行版本。在 `docs/modrinth/` 和 `docs/curseforge/` 写 0.6.12 的英文 changelog、上传清单和每版本 metadata；校验依赖、文件名、游戏版本、哈希。准备 GitHub 说明，将远端 CI 链接只在实际完成后加入 Release 正文。
3. 本地用成品跑两个缺陷的 26.2 隔离真实游戏回归；远端对冻结发布提交运行全部正式版 JUnit、各依赖端点真实玩法与报告检查、选装绑定。待同一 SHA 的 `All 26.x releases passed` 成功，下载 CI 构件并与本地、社区资料对应 SHA 校验。若失败，诊断并保持未发布。
4. 先提交任务专属变更、确认远端目标。CI 门禁通过后，用冻结提交创建 GitHub Release（先草稿），上传三份经核对的 JAR，先核对资产、摘要及标签指向，再转公开。再次检查 Release 元数据、数量、下载地址、SHA-256。保留三份正式 JAR 和发布材料；清理本次阶段目录/重复产物。无选装上传操作。
