# CurseForge 发布材料

**v0.6.16**：[英文项目简介](description.md) · [英文更新日志](changelog-0.6.16.md) · [上传清单](publishing-checklist-0.6.16.md) · [版本元数据](metadata-0.6.16.json)。本次仅准备 CurseForge 材料，不代上传。

**历史快照** [v0.6.15 更新日志](changelog-0.6.15.md) · [上传清单](publishing-checklist-0.6.15.md) · [版本元数据](metadata-0.6.15.json)。

**历史快照** [v0.6.14 更新日志](changelog-0.6.14.md) · [上传清单](publishing-checklist-0.6.14.md) · [版本元数据](metadata-0.6.14.json)。

**历史快照**：[v0.6.13 更新日志](changelog-0.6.13.md) · [上传清单](publishing-checklist-0.6.13.md) · [版本元数据](metadata-0.6.13.json)。

**历史快照**：[v0.6.12 更新日志](changelog-0.6.12.md) · [上传清单](publishing-checklist-0.6.12.md) · [版本元数据](metadata-0.6.12.json)。

| 文件 | 用途 |
| --- | --- |
| [publishing-checklist.md](publishing-checklist.md) | 逐步上传步骤 + 每个字段该填什么 |
| [description.md](description.md) | 项目简介全文（英文，粘贴进 Description） |
| [changelog-0.6.8.md](changelog-0.6.8.md) | 已发布 GitHub v0.6.8 更新日志（CurseForge 文件尚待后台核实/提交） |
| [changelog-0.6.7.md](changelog-0.6.7.md) | 0.6.7 更新日志（历史） |
| [changelog-0.6.6.md](changelog-0.6.6.md) | 0.6.6 更新日志（历史） |
| [changelog-0.5.4.md](changelog-0.5.4.md) | 0.5.4 更新日志（历史） |
| [changelog-0.5.2.md](changelog-0.5.2.md) | 0.5.2 更新日志（历史） |
| [metadata.json](metadata.json) | 机器可读项目/文件元数据；Project ID 已回填 1842539，GitHub v0.6.8 SHA 已记录，CurseForge File ID 待平台确认/上传后回填 |

上传文件前，请登录后台核对现有项目和文件，再选用对应版本的 GitHub Release 安装包与更新日志。

约定：

- 同一份内容的 Modrinth 版本在 [docs/modrinth](../modrinth/README.md)；改简介或更新日志时两边一起改。

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、CurseForge 文件名和更新日志必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本的。
- 只上传本版清单中的 `stashroute-fabric-<version>+mc<line>.jar`，不上传 `-sources.jar`。
- 简介里的必需依赖说明不能删；Baritone Fabric API 的版本按游戏系列选择。
