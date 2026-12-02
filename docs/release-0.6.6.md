# StashRoute 0.6.6 发布准备

候选版本 **0.6.6**，Minecraft Java **26.2 / Fabric**，Java 25。上一个公开版本为 `v0.5.4`；本地 0.6.5 只完成候选准备、未推送，因此本次 0.6.6 更新日志合并记录自 0.5.4 以来的功能，并包含最新性能改进。

## 候选产物

- 客户端 JAR：`build/libs/stashroute-0.6.6.jar`，656549 字节，SHA-256 `c2796de3c1aaa88309c078a801c4548a991adedbeb9c77f8022f30e80bfb4d85`。
- GitHub 源码包：`build/distributions/stashroute-0.6.6-project.zip`（从发布提交的 `sourceZip` 构建）。
- Modrinth、CurseForge 只上传 `stashroute-0.6.6.jar`；不要上传 `-sources.jar`。

## 验证与边界

JDK 25 下离线 `./gradlew --offline --console=plain build` 成功，242 项 JVM 测试通过。隔离 TCP 实机测试使用上述相同 JAR，断言 300 件木板合成与回盒、缺少 Quick Shulker 的禁用入口及直接启动拒绝、普通仓库存取、18/35 格批次、带 IPN 锁槽回退、70 件装拆盒和单中转格拆盒均通过。300 件方案记录 35 次工作台点击、一次工作台打开和一次潜影盒打开。

玩法标记通过，但涉及 Baritone 的双端 smoke JVM 关闭时仍报已知退出码 248，gamescope 为 139；Gradle 烟测任务因此退出非零，不能称为整条烟测成功。服务器专门禁用 Quick Shulker 菜单 provider 的配置无法仅从客户端通道探测；实际打开超时会停止，不自动重发。

详见 [26.2 验收记录](acceptance-26.2.md#066-批量合成与备货门禁)。

## 发布顺序

1. 在本地将候选提交合入 `main`；复核 JAR 校验值、源码包内容和三平台版本号。
2. 推送 `main`，创建 `v0.6.6` 标签和 GitHub Release。GitHub Release 附 JAR 和源码包，并使用 [0.6.6 更新日志](modrinth/changelog-0.6.6.md)。从公开 Release 下载 JAR，再核对上述 SHA-256。
3. 用 [CurseForge 清单](curseforge/publishing-checklist.md)和 [Modrinth 清单](modrinth/publishing-checklist.md)上传 0.6.6 安装包并设置正确依赖。公开状态须分别在平台确认；之后再回填版本 ID。
4. GitHub 和模组平台公开可下载后，按 [MC百科清单](mcmod/submission-checklist.md)提交或更新条目。

**候选阶段状态（2026-12-03）：** 当时 GitHub 远端尚无 `v0.6.6`；CurseForge / Modrinth 上传和 MC 百科提交仍待平台确认，不由本地 Git 操作代替。公开状态以后续 GitHub 和平台页面为准。

## 当前发布状态

- GitHub `main` 已推送，tag `v0.6.6` 指向提交 `754de1e30050765ac7223a8de5c57b9d5901d9c1`。GitHub Release 已正式公开：[StashRoute 0.6.6](https://github.com/csforganization/stash-route/releases/tag/v0.6.6)。JAR 与源码包均已上传；GitHub 资产 API 报告的 JAR SHA-256 与候选一致。
- Modrinth 匿名公开 API 于 2026-12-03 返回 HTTP 404（此前维护者记录审核中）；不能由此创建公开版本。项目审核后按 Modrinth 清单上传。
- CurseForge 项目页面/上传需要维护者账号；0.6.6 文件尚未核实或上传。按 CurseForge 清单完成后复核下载哈希。
- MC 百科依赖公开下载，待 GitHub 与至少一个模组平台的下载可用后提交或更新。
- 发布时提供的 CurseForge 与 Modrinth 凭证已暴露在对话中，未使用；应先在平台撤销并重签，再考虑任何自动上传。
