# Modrinth 发布材料

**v0.6.16**：[英文项目简介](description.md) · [英文更新日志](changelog-0.6.16.md) · [上传清单](publishing-checklist-0.6.16.md) · [版本元数据](metadata-0.6.16.json)。本次仅准备 Modrinth 材料，不代上传。

**历史快照** [v0.6.15 更新日志](changelog-0.6.15.md) · [上传清单](publishing-checklist-0.6.15.md) · [版本元数据](metadata-0.6.15.json)。

**历史快照** [v0.6.14 更新日志](changelog-0.6.14.md) · [上传清单](publishing-checklist-0.6.14.md) · [版本元数据](metadata-0.6.14.json)。

**历史快照**：[v0.6.13 更新日志](changelog-0.6.13.md) · [上传清单](publishing-checklist-0.6.13.md) · [版本元数据](metadata-0.6.13.json)。

**历史快照**：[v0.6.12 更新日志](changelog-0.6.12.md) · [上传清单](publishing-checklist-0.6.12.md) · [版本元数据](metadata-0.6.12.json)。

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

上传版本前，请登录后台核对现有项目和版本，再选用对应版本的 GitHub Release 安装包与更新日志。

与 CurseForge 的两处关键差异：

- **Baritone 无法作为 Modrinth 依赖绑定**：Modrinth 上没有 Baritone 项目，只能在简介里给 GitHub 下载链接。缺了它 Fabric 会阻止启动，这条说明不能删。
- **Quick Shulker** 使用[安装指南](../install-integrations.md)中的 MoRanpcy 发行包。各游戏版本的选装包不同，避免关联同名但接口不兼容的项目。

纪律：

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、Modrinth、CurseForge 三处必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本。
- 只上传本版清单中的 `stashroute-fabric-<version>+mc<line>.jar`，不上传 `-sources.jar`。
