# MC百科 收录材料

MC百科（mcmod.cn）是人工审核的 wiki 收录站，不是发布平台：提交条目 → 编辑员审核（1~30 天）→ 通过才有公开页面，之后每次编辑仍要过审。

| 文件 | 用途 |
| --- | --- |
| [submission-checklist.md](submission-checklist.md) | 提交入口、每个字段填什么、审核技巧、审核附言模板 |
| [tags-keywords.md](tags-keywords.md) | 标签选型、禁用标签、搜索关键词覆盖表 |
| [summary-zh.md](summary-zh.md) | 条目「简介」一行（主用 64 字 + 短/长版 + 英文对照） |
| [intro-zh.md](intro-zh.md) | 条目正文（中文，约 2500 字，可直接粘贴） |
| [metadata.json](metadata.json) | 结构化字段；通过后回填条目 URL 与 class id |
| `docs/images/banner-3x2.png` | 条目封面（1200×800，3:2），由 `scripts/release/make-banner.py` 生成 |

要点：

- 前置 Mod 必须关联 **Baritone**（<https://www.mcmod.cn/class/3136.html>），漏填会让玩家装完直接启动失败。
- 联动只写实际验证过的：快捷潜影盒（<https://www.mcmod.cn/class/4322.html>）、Xaero 的三件套。
- 正文是自己写的，不是从 CurseForge 英文页搬的——百科规范明确不欢迎照搬外站介绍。
- 站内直接下载文件需要作者授权，首发挂外链即可。

三个平台的对应关系：

| 平台 | 性质 | 状态 |
| --- | --- | --- |
| CurseForge | 发布/下载站 | 项目 1842539，文件待上传 |
| Modrinth | 发布/下载站 | 项目 U8I9wFLG，审核中 |
| MC百科 | wiki 收录 | 材料就绪，可提交 |
