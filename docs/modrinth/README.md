# Modrinth 发布材料

**v0.6.9 文件更新日志**见 [英文文案](changelog-0.6.9.md)，对应 [GitHub v0.6.9 安装包](https://github.com/csforganization/stash-route/releases/tag/v0.6.9)。下方项目说明和元数据保留 v0.6.8 的发布记录。

GitHub 上的 `v0.6.8` 已公开，包含 `v0.6.7` 标签后的功能。此目录文案对应该版本；Modrinth 后台和已有文件状态尚未登录核实。匿名页面曾显示 “Project not found”，不能据此判定项目不存在或已发布到 Modrinth。

| 文件 | 用途 |
| --- | --- |
| [publishing-checklist.md](publishing-checklist.md) | 逐步创建项目/版本 + 每个字段填什么（依赖项目 ID 已用 API 核对） |
| [description.md](description.md) | 项目简介全文（英文 Markdown，Modrinth 支持表格） |
| [changelog-0.6.8.md](changelog-0.6.8.md) | 已发布 GitHub v0.6.8 更新日志；Modrinth 使用前先核实后台状态 |
| [changelog-0.6.7.md](changelog-0.6.7.md) | 0.6.7 更新日志（历史） |
| [changelog-0.6.6.md](changelog-0.6.6.md) | 0.6.6 更新日志（历史） |
| [changelog-0.5.4.md](changelog-0.5.4.md) | 0.5.4 更新日志（历史） |
| [changelog-0.5.2.md](changelog-0.5.2.md) | 0.5.2 更新日志（历史） |
| [metadata.json](metadata.json) | 机器可读元数据；Modrinth 上传成功后回填版本 ID，GitHub v0.6.8 资产哈希已记录 |

`description.md` 和 `changelog-0.6.8.md` 对应 GitHub 已发布的 0.6.8。Modrinth 项目和版本是否已存在仍需登录确认；上传时使用 [GitHub v0.6.8 Release](https://github.com/csforganization/stash-route/releases/tag/v0.6.8) 的 JAR，并保留隔离 smoke shutdown 248/139 非零的披露，不把整条 smoke 说成通过。

与 CurseForge 的两处关键差异：

- **Baritone 无法作为 Modrinth 依赖绑定**：Modrinth 上没有 Baritone 项目，只能在简介里给 GitHub 下载链接。缺了它 Fabric 会阻止启动，这条说明不能删。
- **Quick Shulker 不能加**：本项目要求 3.1.0（MoRanpcy 的 GitHub 分支），而 Modrinth 上两个同名项目最高只到 1.0.2 / 1.4.0-1.20，加依赖会误导玩家。

纪律：

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、Modrinth、CurseForge 三处必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本。
- 只上传 `stashroute-<version>.jar`。
