# CurseForge 发布材料

StashRoute 发布到 CurseForge 所需的文件（当前待上传版本 **0.6.7**；0.5.2、0.5.4 与 0.6.5 材料保留作历史）。上传本身由维护者在网页或 App 提交。

| 文件 | 用途 |
| --- | --- |
| [publishing-checklist.md](publishing-checklist.md) | 逐步上传步骤 + 每个字段该填什么 |
| [description.md](description.md) | 项目简介全文（英文，粘贴进 Description） |
| [changelog-0.6.7.md](changelog-0.6.7.md) | 0.6.7 更新日志（粘贴进文件上传页） |
| [changelog-0.6.6.md](changelog-0.6.6.md) | 0.6.6 更新日志（历史） |
| [changelog-0.5.4.md](changelog-0.5.4.md) | 0.5.4 更新日志（历史） |
| [changelog-0.5.2.md](changelog-0.5.2.md) | 0.5.2 更新日志（历史） |
| [metadata.json](metadata.json) | 机器可读的项目/文件元数据；Project ID 已回填 1842539，0.6.7 的 File ID 待上传后补 |

约定：

- 同一份内容的 Modrinth 版本在 [docs/modrinth](../modrinth/README.md)；改简介或更新日志时两边一起改。

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、CurseForge 文件名和更新日志必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本的。
- 只有 `stashroute-<version>.jar` 是可发布产物，`-sources.jar` 不上传。
- 简介里的依赖说明（Baritone 1.19.0 硬依赖）不要删，缺了它会启动崩溃。
