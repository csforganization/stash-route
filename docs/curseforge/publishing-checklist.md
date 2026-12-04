# StashRoute — CurseForge 发布清单（0.6.8）

本清单对应 GitHub 已公开的 `v0.6.8`。公开 JAR 已构建，256 项 JVM 测试与 CTA/选区/备货玩法断言通过；隔离任务退出仍有 watchdog 248 / launcher 139，详见 GitHub Release 说明。CurseForge 匿名页返回 HTTP 403，后台项目和已有文件状态需维护者登录确认。公开 JAR 哈希见第 2 节；CurseForge File ID 待平台上传后回填。

**发布处置：** 用户于 2026-12-04 在得知隔离游戏任务的 watchdog 248 / launcher 139 非零退出后指示“可以发布了”。若继续发布，版本说明需保留此限制，不能描述为整条 smoke 通过。匿名 403 不能判断项目或文件状态；维护者登录后核对已有项目及 0.6.7/0.6.8 文件，避免重复上传。

## 0. 上次可见状态（历史记录，登录后逐项复核）

**重要：** 2026-12-04 匿名文件页返回 HTTP 403，本次无法确认下列项目资料、文件和依赖是否仍符合当前后台。不要把表格中的“已完成/待完成”直接当成今天的状态；登录后先核对项目和已有文件，避免重复上传。

项目已创建并公开可见：

- URL：<https://www.curseforge.com/minecraft/mc-mods/stashroute>
- Project ID：`1842539`
- 所有者：`limao996`

**上次记录为已完成**

| 项 | 状态 |
| --- | --- |
| 标题 / Slug | `StashRoute` / `stashroute` |
| 摘要 | 已发布（118 字符，与 `metadata.json` 一致） |
| 简介 | 已发布，包含全部小节和 4 张截图 |
| 分类 | `Storage` + `Utility & QoL`（CurseForge 的实际分类名是 Utility & QoL，保持不动） |
| 图标 | 已设置（256×256 缩略图正常）；横幅 `docs/images/banner-3x2.png` 可加进 Gallery 第一张 |

**上次记录为待完成（当前需后台核实）**

| 项 | 现状 | 下一步 |
| --- | --- | --- |
| 许可证 | 上次核对时项目 API 返回的 license 为空 | 见第 1 节 |
| 发布文件 | 上次核对时文件列表为空（0 个文件） | 见第 2 节 |
| 依赖关系 | 上次核对时未设置 | 见第 3 节 |

若 0.5.2 的文件其实已经上传过，第 2 节照常走：CurseForge 允许多个文件共存，新版本另起一个文件即可，不需要删旧文件。

## 1. 登录后核对许可证

先确认当前许可证设置；若仍为空，项目 → **Settings / Edit project** → License 选 **MIT**，与仓库 `LICENSE` 一致。CurseForge 允许自定义许可证文本，但下拉里有标准 MIT 时优先选择标准项。

许可证为空不会阻止上传文件，但页面会显示成未授权状态，别人无法判断能不能整合进整合包。

## 2. 上传 GitHub v0.6.8 发布资产（登录核对后）

项目页 → **Files** → **Upload File**。先登录查看是否已有 0.6.8 文件；若已存在，先下载并校验 SHA-256，勿重复上传。仅确认没有目标版本且 GitHub `v0.6.8` 资产已公开后才创建新文件。

| 字段 | 填写值 |
| --- | --- |
| File | 仅使用验收后公开的 `v0.6.8` GitHub Release JAR；不要用未核验的当前工作区构建或 `-sources.jar` |
| Display name | `StashRoute 0.6.8` |
| Release type | **Release** |
| Game version | 勾选 **26.2**（若列表没有，先在项目的 Game Versions 里启用 26.2） |
| Mod loader | **Fabric** |
| Changelog | 粘贴 `changelog-0.6.8.md` 全文 |

上传前核对：SHA-256、大小与 `fabric.mod.json` 版本必须与 [GitHub v0.6.8 Release](https://github.com/csforganization/stash-route/releases/tag/v0.6.8) 资产一致；本地已核验 JAR 为 694149 字节，SHA-256 `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459`。

图库可继续使用现有横幅。**不要**上传 `-sources.jar`。

新文件可能需要短暂审核才对外可见，上传后文件列表为空属正常，等审核通过再自查。

## 3. 依赖关系

StashRoute 的 `fabric.mod.json` 把 Baritone 写成硬依赖，缺了 Fabric 会直接阻止启动，但 CurseForge 的依赖条目只能指向 CurseForge 上的项目：

- **Fabric API**：加为 **Required dependency**（CurseForge 上有官方 Fabric API 项目，注意别选到同名的其他项目）。
- **Baritone**：官方只在 GitHub 发布，CurseForge 上以 Baritone 为名的项目都是第三方上传，且版本不一定是 1.19.0。**不要**加成依赖，简介里已经有显眼的 GitHub 下载链接和 "hard dependency" 说明。
- **Quick Shulker**：3.1.0 是 GitHub 分支版本，不加依赖。
- **Just Enough Characters**：可选拼音搜索，不是必需项，不加成依赖（`fabric.mod.json` 中为 `suggests`）。
- **Carpet/CTA 大木桶联动**：可选功能，不是硬依赖；说明文字见 `description.md`。不要将它们加为 Required dependency。服务端规则与客户端 Fabric Carpet 的要求需保留在描述中。

## 4. 发布后自检

1. 无痕窗口打开项目页：简介、4 张截图、分类、许可证都在。
2. 文件区能看到 `StashRoute 0.6.8`，标签为 **26.2 / Fabric / Release**；下载后 SHA-256 与已公开 GitHub 资产一致。
3. 用 CurseForge App 或第三方启动器搜索 `StashRoute`，确认能搜到、能安装。
4. 把 File ID 回填进 `metadata.json` 的 `release.fileId`，以后版本可以走 API 自动化（Token 只放在你自己的环境变量里）。
5. 与 GitHub Release v0.6.8、Modrinth 实际版本保持一致；只有在登录后台确认无冲突后再提交。
