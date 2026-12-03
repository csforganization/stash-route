# Modrinth 发布材料

StashRoute 发布到 Modrinth 所需的文件。当前待上传 **0.6.7**；0.5.2、0.5.4 和 0.6.5 材料保留作历史。上传本身需要用维护者的 Modrinth 账号完成。

| 文件 | 用途 |
| --- | --- |
| [publishing-checklist.md](publishing-checklist.md) | 逐步创建项目/版本 + 每个字段填什么（依赖项目 ID 已用 API 核对） |
| [description.md](description.md) | 项目简介全文（英文 Markdown，Modrinth 支持表格） |
| [changelog-0.6.7.md](changelog-0.6.7.md) | 0.6.7 更新日志 |
| [changelog-0.6.6.md](changelog-0.6.6.md) | 0.6.6 更新日志（历史） |
| [changelog-0.5.4.md](changelog-0.5.4.md) | 0.5.4 更新日志（历史） |
| [changelog-0.5.2.md](changelog-0.5.2.md) | 0.5.2 更新日志（历史） |
| [metadata.json](metadata.json) | 机器可读元数据；0.6.7 发布后回填 Modrinth 版本 ID |

与 CurseForge 的两处关键差异：

- **Baritone 无法作为 Modrinth 依赖绑定**：Modrinth 上没有 Baritone 项目，只能在简介里给 GitHub 下载链接。缺了它 Fabric 会阻止启动，这条说明不能删。
- **Quick Shulker 不能加**：本项目要求 3.1.0（MoRanpcy 的 GitHub 分支），而 Modrinth 上两个同名项目最高只到 1.0.2 / 1.4.0-1.20，加依赖会误导玩家。

纪律：

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、Modrinth、CurseForge 三处必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本。
- 只上传 `stashroute-<version>.jar`。
