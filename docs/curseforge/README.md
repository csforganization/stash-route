# CurseForge 发布材料

这些材料对应候选 `0.6.8`，包含 `v0.6.7` 之后的功能。CTA、备货和选区的玩法断言均出现 PASS，但隔离 Gradle 游戏任务因客户端关闭 watchdog 248 / launcher 139 仍退出非零，完整验收尚未通过；不要上传或宣称已发布。CurseForge 当前状态需维护者登录核对；匿名 403 不能判断项目或文件状态。

| 文件 | 用途 |
| --- | --- |
| [publishing-checklist.md](publishing-checklist.md) | 逐步上传步骤 + 每个字段该填什么 |
| [description.md](description.md) | 项目简介全文（英文，粘贴进 Description） |
| [changelog-0.6.8.md](changelog-0.6.8.md) | 0.6.8 候选更新日志（验证后提交） |
| [changelog-0.6.7.md](changelog-0.6.7.md) | 0.6.7 更新日志（历史） |
| [changelog-0.6.6.md](changelog-0.6.6.md) | 0.6.6 更新日志（历史） |
| [changelog-0.5.4.md](changelog-0.5.4.md) | 0.5.4 更新日志（历史） |
| [changelog-0.5.2.md](changelog-0.5.2.md) | 0.5.2 更新日志（历史） |
| [metadata.json](metadata.json) | 机器可读项目/文件元数据；Project ID 已回填 1842539，0.6.8 File ID 和哈希待核实/发布后回填 |

`description.md` 和 `changelog-0.6.8.md` 当前是待验证的候选材料。核实新 JAR 哈希并登录确认已有文件状态之前，不要上传；不要把当前 JAR 与已发布 0.6.7 文件混淆。

约定：

- 同一份内容的 Modrinth 版本在 [docs/modrinth](../modrinth/README.md)；改简介或更新日志时两边一起改。

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、CurseForge 文件名和更新日志必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本的。
- 只有 `stashroute-<version>.jar` 是可发布产物，`-sources.jar` 不上传。
- 简介里的依赖说明（Baritone 1.19.0 硬依赖）不要删，缺了它会启动崩溃。
