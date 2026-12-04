# StashRoute 0.6.7 发布记录

本次为 `v0.6.6` 的性能修复，适用于 Minecraft Java 26.2、Fabric、Java 25。服务端无需安装 StashRoute；装盒、拆盒和备货仍要求 Quick Shulker 3.1.0-26.2 及服务端便携打开支持。

## 发布产物

- 客户端安装包：[GitHub 标签 `v0.6.7` 资产](https://github.com/csforganization/stash-route/releases/download/v0.6.7/stashroute-0.6.7.jar)，669398 字节，SHA-256 `8667dcdc0d51909cdd0c1ac57e6b5b07801580ac8a1a9786d6dd8a1d6ea3b777`。不要用同路径的本地 `build/libs/` 文件代替，先核对哈希。
- GitHub 源码包：从发布提交运行 `sourceZip` 生成 `build/distributions/stashroute-0.6.7-project.zip`。
- 两个模组平台只上传客户端安装包，不上传 `-sources.jar` 或源码 ZIP。

## 验证

[26.2 验收记录](acceptance-26.2.md#067-潜影盒快移与工作台批量收取)列出了 247 项 JVM 测试和相同哈希 JAR 的隔离双端验证：1280 件装盒、1314 件拆盒、300 件自动合成以及保护槽不被写入。玩法断言通过；烟测进程关闭仍有已知 Baritone 248 和 gamescope 139，整条命令退出非零。

## 发布渠道

- GitHub：[v0.6.7 直达页](https://github.com/csforganization/stash-route/releases/tag/v0.6.7)。公开资产清单可见 JAR，SHA-256 与本文件记录一致。
- CurseForge：[上传清单](curseforge/publishing-checklist.md)。2026-12-04 匿名文件页返回 HTTP 403；无法判断文件/项目当前状态，需维护者登录后台核对。未执行上传。
- Modrinth：[上传清单](modrinth/publishing-checklist.md)。2026-12-04 项目页面返回 HTTP 200，但内容为“Project not found”；未能读取 API。不能据此确认审核状态，先由维护者登录核对既有 Project ID，避免误建重复项目。未执行上传。
- MC 百科：[收录清单](mcmod/submission-checklist.md)。2026-12-04 公共收录页面的待审列表可见“聚合仓储 (StashRoute)”；当前处于待审核列表，不应重复提交。尚未登录核对该草稿是否包含 0.6.7 更新。

## 标签快照与当前 main

`v0.6.7` 标签固定在发布提交 `ebca240`。其后的 `main` 提交加入了未发布的后续功能。在 2026-12-04 的此前文档审查时，工作区 `gradle.properties` 仍为 `version=0.6.7`；后续已将候选版本提升为 `0.6.8`，不得据这段历史记录推断当前候选状态。标签源码中不存在 `CarpetLargeBarrel.java` 与 `BatchSelectionArea.java`，当前源码已包含它们；当前 README 描述的是源码候选，不表示其功能已进入 0.6.7 JAR。

此前文档审查通过 GitHub Release 页面确认公开 `v0.6.7` 资产 SHA-256 与第 7 行一致；当时本地工作区 `build/libs/stashroute-0.6.7.jar` 是另一个构建（694149 字节，SHA-256 `21c4bd1941f7838c0a3a22145a1bb40c0b1dc46a81f5c41f30175650f308cbe2`），**不可用于 0.6.7 平台发布**。该文件已在后续候选构建前被清理。平台匿名页面检查受限，需维护者登录核对。
