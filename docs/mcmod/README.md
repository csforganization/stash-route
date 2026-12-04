# MC百科 收录材料

MC百科（mcmod.cn）是人工审核的 wiki 收录站，不是发布平台：提交条目 → 编辑员审核（1~30 天）→ 通过才有公开页面，之后每次编辑仍要过审。

| 文件 | 用途 |
| --- | --- |
| [submission-checklist.md](submission-checklist.md) | 提交入口、每个字段填什么、审核技巧、审核附言模板 |
| [tags-keywords.md](tags-keywords.md) | 标签选型、禁用标签、搜索关键词覆盖表 |
| [summary-zh.md](summary-zh.md) | 条目「简介」一行（主用 64 字 + 短/长版 + 英文对照） |
| [changelog-0.6.9.md](../modrinth/changelog-0.6.9.md) | GitHub v0.6.9 英文更新日志，[中文更新见发布记录](../release-0.6.9.md) |
| [changelog-0.6.8.md](../modrinth/changelog-0.6.8.md) | GitHub v0.6.8 英文更新日志（百科中文正文见 intro-zh.md） |
| [intro-zh.md](intro-zh.md) | 条目正文（中文，可按核验后的版本更新） |
| [metadata.json](metadata.json) | 结构化字段；通过后回填条目 URL 与 class id |
| `docs/images/banner-3x2.png` | 条目封面（1200×800，3:2），由 `scripts/release/make-banner.py` 生成 |

本目录是收录文案，现按 GitHub 已公开的 `v0.6.8` 更新，并包含 Carpet TIS Addition 的可选大木桶联动。三类玩法断言已通过；隔离 Gradle 游戏任务仍因 watchdog 248 / launcher 139 退出非零，详见验收记录。2026-12-04 公共待审列表已显示“聚合仓储 (StashRoute)”，本轮未登录更新该条目；登录后核对既有草稿并更新，勿重复提交。

要点：

- 前置 Mod 必须关联 **Baritone**（<https://www.mcmod.cn/class/3136.html>），漏填会让玩家装完直接启动失败。
- 联动只写确实可选的项目：快捷潜影盒（<https://www.mcmod.cn/class/4322.html>）、Xaero 三件套，以及 Carpet TIS Addition 大木桶规则（需按正文说明安装 Carpet/CTA）。
- 正文是自己写的，不是从 CurseForge 英文页搬的——百科规范明确不欢迎照搬外站介绍。
- 站内直接下载文件需要作者授权，首发挂外链即可。

GitHub `v0.6.8` 已公开；按 [收录清单](submission-checklist.md)登录 MC 百科核对并更新已有待审条目，勿重复提交。其他渠道步骤见 [0.6.8 发布记录](../release-0.6.8.md)。
