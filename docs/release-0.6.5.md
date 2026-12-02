# StashRoute 0.6.5 发布准备

候选版本为 **0.6.5**，面向 Minecraft Java **26.2 / Fabric** 客户端，使用 Java 25。上一公开发布基线为 `v0.5.4`。

## 候选产物

- 安装包 `build/libs/stashroute-0.6.5.jar`，650108 字节。SHA-256 `6ae4cf71646f8108b059de13cc0da6223a34c99ecc88d4962ac2e1fddd76ad2c`。
- 源码包 `build/distributions/stashroute-0.6.5-project.zip` 可随 GitHub Release 提供。模组平台使用安装包。

## 验证记录

JDK 25 下运行 `./gradlew --console=plain --rerun-tasks build` 成功，235 项 JVM 测试通过，安装包 SHA-256 与既有玩法验收记录一致。初次离线运行缺少 Mod Menu 20.0.4 的 Maven 缓存，联网复跑解决了依赖解析。

[26.2 验收记录](acceptance-26.2.md#065-精确取出与潜影盒批次)记录了同哈希 JAR 在三组隔离双端环境中的玩法断言。历史烟测在玩法断言完成后出现 Baritone 退出码 248、gamescope 退出码 139。本轮未重跑游戏烟测或核对平台后台状态。

## 发布顺序

1. 发布时将候选提交推送至 GitHub，从该提交创建 `v0.6.5` 和 GitHub Release。使用 [0.6.5 更新日志](modrinth/changelog-0.6.5.md)，附上安装包。下载后比对 SHA-256。
2. 按 [CurseForge 上传清单](curseforge/publishing-checklist.md)和 [Modrinth 上传清单](modrinth/publishing-checklist.md)填写版本、文件与依赖。Fabric API 为平台必选依赖，Baritone 1.19.0 为运行硬依赖，由玩家从其 GitHub 下载。平台公开后核对标签和下载哈希，再回填各自的文件或版本 ID。
3. 公开下载可用后，按 [MC百科收录清单](mcmod/submission-checklist.md)更新条目与下载链接。
