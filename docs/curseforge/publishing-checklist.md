# StashRoute — CurseForge 发布清单（0.5.4）

上传需要用你自己的 CurseForge 账号完成。第 0 节是 2026-12-01 01:05 用项目 ID 实查的状态（本次发布未重新核对线上页面）；第 2 节起的字段与校验值对应本轮 0.5.4 产物。

## 0. 现状

项目已创建并公开可见：

- URL：<https://www.curseforge.com/minecraft/mc-mods/stashroute>
- Project ID：`1842539`
- 所有者：`limao996`

**已完成**

| 项 | 状态 |
| --- | --- |
| 标题 / Slug | `StashRoute` / `stashroute` |
| 摘要 | 已发布（118 字符，与 `metadata.json` 一致） |
| 简介 | 已发布，包含全部小节和 4 张截图 |
| 分类 | `Storage` + `Utility & QoL`（CurseForge 的实际分类名是 Utility & QoL，保持不动） |
| 图标 | 已设置（256×256 缩略图正常）；横幅 `docs/images/banner-3x2.png` 可加进 Gallery 第一张 |

**待完成**

| 项 | 现状 | 下一步 |
| --- | --- | --- |
| 许可证 | 上次核对时项目 API 返回的 license 为空 | 见第 1 节 |
| 发布文件 | 上次核对时文件列表为空（0 个文件） | 见第 2 节 |
| 依赖关系 | 上次核对时未设置 | 见第 3 节 |

若 0.5.2 的文件其实已经上传过，第 2 节照常走：CurseForge 允许多个文件共存，新版本另起一个文件即可，不需要删旧文件。

## 1. 补许可证

项目 → **Settings / Edit project** → License 选 **MIT**，与仓库 `LICENSE` 一致。CurseForge 允许自定义许可证文本，直接把 `LICENSE` 内容粘进去也可以，但下拉里有标准 MIT 就先用标准项。

许可证为空不会阻止上传文件，但页面会显示成未授权状态，别人无法判断能不能整合进整合包。

## 2. 上传 0.5.4

项目页 → **Files** → **Upload File**。

| 字段 | 填写值 |
| --- | --- |
| File | `build/libs/stashroute-0.5.4.jar` |
| Display name | `StashRoute 0.5.4` |
| Release type | **Release** |
| Game version | 勾选 **26.2**（若列表没有，先在项目的 Game Versions 里启用 26.2） |
| Mod loader | **Fabric** |
| Changelog | 粘贴 `changelog-0.5.4.md` 全文 |

上传前核对文件：

- SHA-256 `9bf184176e970088cc08991b8586dfb4ca249d953069261fa02ab4d340c05f8d`
- 大小 `396501` 字节
- 内含 `fabric.mod.json` 的 `"version": "0.5.4"`，字节码 Java 25

新版横幅（`docs/images/banner-3x2.png` / `banner-16x9.png`）已按 0.5.4 重新生成，需要替换 Gallery 旧图时一并更新。**不要**上传 `-sources.jar`。

新文件可能需要短暂审核才对外可见，上传后文件列表为空属正常，等审核通过再自查。

## 3. 依赖关系

StashRoute 的 `fabric.mod.json` 把 Baritone 写成硬依赖，缺了 Fabric 会直接阻止启动，但 CurseForge 的依赖条目只能指向 CurseForge 上的项目：

- **Fabric API**：加为 **Required dependency**（CurseForge 上有官方 Fabric API 项目，注意别选到同名的其他项目）。
- **Baritone**：官方只在 GitHub 发布，CurseForge 上以 Baritone 为名的项目都是第三方上传，且版本不一定是 1.19.0。**不要**加成依赖，简介里已经有显眼的 GitHub 下载链接和 "hard dependency" 说明。
- **Quick Shulker**：3.1.0 是 GitHub 分支版本，不加依赖。
- **Just Enough Characters**：0.5.4 起支持可选拼音搜索，但它不是必需项，同样不加成依赖（`fabric.mod.json` 里只是 `suggests`）。

## 4. 发布后自检

1. 无痕窗口打开项目页：简介、4 张截图、分类、许可证都在。
2. 文件区能看到 `StashRoute 0.5.4`，标签为 **26.2 / Fabric / Release**，下载后 SHA-256 与第 2 节一致。
3. 用 CurseForge App 或第三方启动器搜索 `StashRoute`，确认能搜到、能安装。
4. 把 File ID 回填进 `metadata.json` 的 `release.fileId`，以后版本可以走 API 自动化（Token 只放在你自己的环境变量里）。
5. 与 GitHub Release v0.5.4、Modrinth 的版本号保持一致，以 `gradle.properties` 的 `version` 为准。
