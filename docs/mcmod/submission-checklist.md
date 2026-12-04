# StashRoute — MC百科 收录清单

MC百科（mcmod.cn）不是发布平台，是**人工审核的 wiki 收录站**：提交条目后由编辑员审核，通过后才有公开页面；之后每次编辑同样要过审。所以这里没有"上传即发布"，只有"提交 + 等审核"。

## 0. 前置条件

百科的条目要有可验证的公开来源，审核员会点开相关链接核对。GitHub Release 本身就算有效来源，但审核员通常更习惯点 CurseForge / Modrinth 页面：

- 本次公开页面检查显示 StashRoute 已列入待审队列；登录后核对已有草稿和审核状态，勿重复提交。GitHub `v0.6.8` 已公开，更新条目时使用 [该版本 Release](https://github.com/csforganization/stash-route/releases/tag/v0.6.8) 的来源和下载信息。客户端玩法断言通过，但隔离游戏任务在关闭时仍报 watchdog 248 / launcher 139；应在编辑说明中保留此事实，不称整条 smoke 通过。

## 1. 提交入口

| 用途 | 地址 |
| --- | --- |
| 添加模组 | <https://www.mcmod.cn/class/add/>（需登录） |
| 审核队列 / 进度 | <https://www.mcmod.cn/queue.html> |
| 我提交条目的审核状态 | <https://www.mcmod.cn/verify/> |

## 2. 字段填写

| 字段 | 填写值 |
| --- | --- |
| 中文名 | `聚合仓储` |
| 英文名 | `StashRoute` |
| 简称 / 缩写 | `StashRoute`（没有通行缩写就留空，别硬造） |
| 简介 | `面向 Minecraft 26.2 Fabric 的纯客户端仓库管理：容器分类、区域库存缓存、排队存取，Baritone 带路。`（64 字；短/长版见 `summary-zh.md`） |
| 封面 | `docs/images/banner-3x2.png`（1200×800，3:2，由 `scripts/release/make-banner.py` 生成）。百科列表位是 170×115，缩到 340 宽时标题仍清晰 |
| 类型 / 标签 | 类型 `实用`；标签 `存储`、`自动`、`寻路`、`客户端`、`仓库`（取舍与禁用词见 `tags-keywords.md`） |
| 支持平台 | `Fabric` |
| 运行环境 | **仅客户端**（客户端需装，服务端不需要） |
| 支持的 MC 版本 | **26.2**（百科版本检索里有 26.2，只勾这一个） |
| 作者 | `limao996`（原作者）；开发团队可填 `csforganization` |
| 开源协议 | **MIT** |
| 相关链接 | GitHub `https://github.com/csforganization/stash-route`；CurseForge `https://www.curseforge.com/minecraft/mc-mods/stashroute`；Modrinth `https://modrinth.com/mod/stashroute` |
| 前置 Mod | **Baritone**（必需）→ <https://www.mcmod.cn/class/3136.html> |
| 联动 Mod（可选） | 快捷潜影盒 Quick Shulker → <https://www.mcmod.cn/class/4322.html>；Xaero's World Map / Xaero's Minimap / XaeroPlus |
| 正文 | `intro-zh.md` 全文（百科编辑器现已支持 MD，可直接粘贴） |

Baritone 是硬依赖，前置关系务必填；填错或漏填，玩家照着百科装完会直接启动失败。

## 3. 提交技巧（来自百科社区）

- **审核时间 1~30 天不等**，催审可以在一定程度上提高优先级（[社区讨论](https://bbs.mcmod.cn/forum.php?mod=viewthread&tid=20227&page=1&authorid=179043)）。
- **作者本人编辑也要过审**。积攒待审核项、附上清楚的"审核附言"有助于加快（[作者自述](https://bbs.mcmod.cn/thread-24057-1-1.html)）。
- 通过收录后可以申请该模组的**编辑员 / 区域管理员**，之后维护条目可免审核。
- **正文自己写**：百科规范明确不欢迎照搬其他站点的介绍（[编辑规范讨论](https://bbs.mcmod.cn/forum.php?mod=viewthread&tid=4023&extra=page%3D1%26filter%3Ddigest%26orderby%3Dlastpost&ordertype=1&page=4)）。`intro-zh.md` 是按本项目 README 重写的，不是从 CurseForge 英文页机翻。
- **站内直接下载需要作者授权**（[授权综合帖](https://bbs.mcmod.cn/thread-615-1-1.html)）。首发不必申请，挂外链即可；等有需求再授权站内文件。

## 4. 审核附言模板

> 我是本模组作者 limao996。聚合仓储（StashRoute）是 26.2 / Fabric 的纯客户端仓库管理模组，源码在 https://github.com/csforganization/stash-route ，MIT 协议。CurseForge：https://www.curseforge.com/minecraft/mc-mods/stashroute ，Modrinth：https://modrinth.com/mod/stashroute 。必需前置 Baritone 1.19.0，已在条目中关联。条目正文由我本人撰写。

## 5. 通过后

1. 打开条目页，核对：前置关系、支持版本、运行环境、协议、三个外链都能点开。
2. 把条目 URL 和 class id 回填到 `metadata.json`。
3. 以后每次版本更新，记得同步百科的“支持的 MC 版本”和正文中的 StashRoute 版本号；当前候选为 0.6.8，发布前不更新成已公开版本。
