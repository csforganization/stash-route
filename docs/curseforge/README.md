# CurseForge 发布材料

**v0.6.9 文件更新日志**见 [英文文案](changelog-0.6.9.md)，对应 [GitHub v0.6.9 安装包](https://github.com/csforganization/stash-route/releases/tag/v0.6.9)。下方项目说明和元数据保留 v0.6.8 的发布记录。

GitHub 上的 `v0.6.8` 已公开，包含 `v0.6.7` 之后的功能；该 JAR 的 CTA、备货和选区玩法断言均出现 PASS，但隔离 smoke 仍因 watchdog/launcher 非零退出，具体见发布记录。CurseForge 文件/项目状态尚未登录核实；匿名 403 不能判断已有文件状态。确认后台中不存在同版本后，才使用 GitHub Release 资产上传。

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

`description.md` 和 `changelog-0.6.8.md` 对应 GitHub 已公开的 0.6.8。CurseForge 后台尚未核对，本目录不表示该平台文件已发布；登录并确认没有同版本文件后，可从 GitHub Release 下载对应 JAR 并对照哈希。

约定：

- 同一份内容的 Modrinth 版本在 [docs/modrinth](../modrinth/README.md)；改简介或更新日志时两边一起改。

- 版本号以 `gradle.properties` 的 `version` 为准，GitHub Release、CurseForge 文件名和更新日志必须一致。
- 更新日志按版本单独放文件（`changelog-<version>.md`），不要覆盖旧版本的。
- 只有 `stashroute-<version>.jar` 是可发布产物，`-sources.jar` 不上传。
- 简介里的依赖说明（Baritone 1.19.0 硬依赖）不要删，缺了它会启动崩溃。
