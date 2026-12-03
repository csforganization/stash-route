# StashRoute 0.6.7 发布记录

本次为 `v0.6.6` 的性能修复，适用于 Minecraft Java 26.2、Fabric、Java 25。服务端无需安装 StashRoute；装盒、拆盒和备货仍要求 Quick Shulker 3.1.0-26.2 及服务端便携打开支持。

## 发布产物

- 客户端安装包：`build/libs/stashroute-0.6.7.jar`，669398 字节，SHA-256 `8667dcdc0d51909cdd0c1ac57e6b5b07801580ac8a1a9786d6dd8a1d6ea3b777`。
- GitHub 源码包：从发布提交运行 `sourceZip` 生成 `build/distributions/stashroute-0.6.7-project.zip`。
- 两个模组平台只上传客户端安装包，不上传 `-sources.jar` 或源码 ZIP。

## 验证

[26.2 验收记录](acceptance-26.2.md#067-潜影盒快移与工作台批量收取)列出了 247 项 JVM 测试和相同哈希 JAR 的隔离双端验证：1280 件装盒、1314 件拆盒、300 件自动合成以及保护槽不被写入。玩法断言通过；烟测进程关闭仍有已知 Baritone 248 和 gamescope 139，整条命令退出非零。

## 发布渠道

- GitHub：[v0.6.7 直达页](https://github.com/csforganization/stash-route/releases/tag/v0.6.7)。使用 [0.6.7 更新日志](modrinth/changelog-0.6.7.md)，附上 JAR 和源码包，再从公开链接下载校验。
- CurseForge：[上传清单](curseforge/publishing-checklist.md)。2026-12-03 匿名文件页请求返回 HTTP 403，未核实页面私有状态，本轮未上传。
- Modrinth：[上传清单](modrinth/publishing-checklist.md)。同日项目匿名 API 返回 HTTP 404，未核实审核后台，本轮未上传。
- MC 百科：[收录清单](mcmod/submission-checklist.md)。未提交或更新条目。
