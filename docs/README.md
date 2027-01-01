# StashRoute 文档索引

本页是文档导航，不替代各文件中的具体事实或发布平台的实时状态。开始前先区分**当前源码**、**固定发布快照**和**历史设计/验收记录**。

## 当前使用说明

- [项目首页](../README.md)：项目介绍、安装、第一次存取和[洌泉服务器推荐](../README.md#服务器推荐)。
- [联动模组安装指南](install-integrations.md)：选自己的游戏版本，按想要的功能下载；区分哪些只装客户端、哪些需要服主配合。
- [玩家指南](player-guide.md)：仓库分区、批量分类、寻路、装盒、投影备货，以及遇到问题时的处理方法。
- [0.6.16 发布说明](release-0.6.16.md)和[验收记录](acceptance-0.6.16.md)介绍无快捷潜影盒时的临时放置、潜行、回收与联机验证。
- [0.6.15 发布说明](release-0.6.15.md)和[验收记录](acceptance-0.6.15.md)涵盖未解锁自动合成、联机多物品清单及余料回存。
- [0.6.14 发布说明](release-0.6.14.md)介绍讲台合成、存取中断、拆盒容量和批量撤销修复。
- [0.6.14-rc.2 本地验收](acceptance-0.6.14-rc.2.md)记录了首次分类、批量撤销、装拆盒和同名仓库选择的修复，以及跨版本验证。
- [0.6.14-rc.1 本地验收与审查](acceptance-0.6.14-rc.1.md)记录了讲台合成、存取恢复及第二轮审查的起点。
- [0.6.13 发布说明](release-0.6.13.md)：26.4 和 26.4.1 共用安装包、社区移植版 Baritone 及选装限制。
- [0.6.12 发布说明](release-0.6.12.md)：大木桶绑定恢复、备货缺料停止，以及三种安装包的适用范围。
- [0.6.11 备货与 JEI 验收](acceptance-0.6.11-preparation.md)：0.6.11 安装包哈希、真实前置模组与未解锁橡木台阶的正反例，以及后续本地热修复证据。
- [0.6.10 的 26.1 三版共用包验收](acceptance-26.1-family.md)：上一版的同一 JAR 跨补丁实机结果和依赖范围。
- [0.6.10 的 26.x 兼容验收](aegis/work/2026-12-05-fabric-26x/90-evidence.md)：记录合并前五个独立候选包的本地测试，不是统一包的验收或公开发布声明。
- [Minecraft 26.2 验收记录](acceptance-26.2.md)：按版本排列的历史实测；文末单独列出标签之后尚未发布的 `main` 改动。
- [隔离烟测说明](../scripts/qa/README.md)：现有 QA 脚本的参数、覆盖范围、输出及清理要求。

## 发布快照与渠道材料

- [0.6.9 发布记录](release-0.6.9.md)：手持物品快捷操作、模组菜单本地化和安装资产。
- [0.6.8 发布记录](release-0.6.8.md)：GitHub `v0.6.8` 已公开，含构建与玩法验证证据、QA 关停限制及未完成的平台渠道。
- [0.6.7 发布记录](release-0.6.7.md)：固定 GitHub `v0.6.7` 标签资产与历史平台状态；不要以当前源码同号构建替代该发布 JAR。
- [Modrinth 材料](modrinth/README.md) · [CurseForge 材料](curseforge/README.md) · [MC 百科材料](mcmod/README.md)：平台文案、清单、元数据。平台可见性是有时间戳的观测，发布/提交前必须重新确认。
- [0.6.5](release-0.6.5.md) 与 [0.6.6](release-0.6.6.md)：历史候选/发布说明；当前状态不要从旧章节推断。

## 设计与项目过程档案

- [`superpowers/specs/`](superpowers/specs/) 保存历史设计/方案材料。它们记录当时决策，不等于当前实现；遇到分歧时以当前 README、代码和适用验收证据核对。
- [`aegis/`](aegis/) 保存审查和开发过程记录。其 INDEX 仅索引仍存在的过程文件；旧计划和草稿若已清理，可从 Git 历史追溯，不作为当前文档入口。

## 从源码构建（开发者）

在仓库根目录使用 JDK 25，运行 `./gradlew -Pminecraft_version=26.1.2 build`；Windows 使用 `gradlew.bat`。指定 26.1、26.1.1 或 26.1.2 时，默认都以 26.1 为构建目标，生成同一份 `+mc26.1.jar`，在三个正式版上分别验收。指定 26.2、26.3 时仍生成各自的包；省略版本时默认构建 26.2。首次构建需要联网下载依赖；缓存齐全后可加 `--offline`，本地已有对应 Baritone 包可用 `-PbaritoneJar=/绝对路径/对应版本.jar`。安装包在 `build/libs/`，`./gradlew sourceZip` 生成完整源码包。

26.4 / 26.4.1 用 `./gradlew -Pminecraft_version=26.4 jar stageBaritone` 构建共享安装包和独立的测试依赖。Gradle 9.8.0 和 Loom 1.19.7 需用 JDK 25 启动。两版均使用矩阵锁定 SHA-256 的 Baritone 移植包，包括通过 `-PbaritoneJar` 指定的文件。`-Pminecraft_version=26.4.1 -PexactRuntime=true test` 只用于精确运行时回归，不打补丁专用包。

维护者入口：[正式版依赖矩阵](../gradle/compatibility.json) · [每次更新的兼容检查](../.github/workflows/compatibility.yml) · [选装模组接口检查](../scripts/compat-bindings/README.md)。发布前确认 `All 26.x releases passed` 通过。

准备平台元数据时，运行 `python3 scripts/release/check-compatibility.py --pins` 获取编译用 JEI 与各游戏版本客户端的依赖组合。客户端组合取自 [JEI 测试清单](../scripts/qa/jei-fixtures.json)与 [Quick Shulker 测试清单](../scripts/compat-bindings/fixtures.json)。实测通过后再填写 `testedDependencyPins`。在对应版本的源码目录运行 `python3 scripts/release/check-compatibility.py --check-metadata 版本号 build/libs`，核对两份平台清单、安装包及 SHA-256。该命令不会上传文件。复核 0.6.13 的修订元数据时，使用提交 `e196b13` 的校验脚本与依赖清单。

## 更新约定

1. 版本号与公开产物不可只看 `gradle.properties`：必须核对 Git 标签、标签对应的源码和发布资产哈希。
2. 改当前功能说明时，对照源码与对应版本验收；不要把未发布 `main` 功能写进已发布版 changelog。
3. 平台状态注明检查日期与观测方法；403/404 或匿名接口失败不等于后台状态结论。
4. 更新 README 后检查站内链接锚点；更新 JSON 后做解析校验；平台文案同步修改时保持语言和事实一致。
