# CurseForge v0.6.12 上传清单

本次发布只上传 GitHub；此清单及英文日志已准备，未代上传 CurseForge。

- [ ] 日后上传前登录后台，核对正确项目和已有记录。等该版本 [GitHub Release](https://github.com/csforganization/stash-route/releases/tag/v0.6.12) 可下载，且发布提交的 [All 26.x releases passed](https://github.com/csforganization/stash-route/actions/workflows/compatibility.yml) 通过。
- [ ] 在下列 JAR 中逐一核对游戏版本、Fabric Loader、Fabric API、Baritone Fabric API 与 [版本元数据及 SHA-256](metadata-0.6.12.json)。客户端使用 Java 25。Fabric API 的包内下限列在表中，实际安装选择对应游戏版本。

| JAR 文件 | 精确游戏版本 | Fabric Loader | Fabric API 下限 | 已验证 Baritone |
| --- | --- | --- | --- | --- |
| `stashroute-fabric-0.6.12+mc26.1.jar` | 26.1、26.1.1、26.1.2 | >=0.19.3 | >=0.145.1 | 1.18.0 |
| `stashroute-fabric-0.6.12+mc26.2.jar` | 26.2 | >=0.19.3 | >=0.160.0 | 1.19.0 |
| `stashroute-fabric-0.6.12+mc26.3.jar` | 26.3 | >=0.19.5 | >=0.161.0 | 1.20.0 |

- [ ] 每份 JAR 发布为 **Fabric / Release**，用[本版英文更新日志](changelog-0.6.12.md)。26.1 系列只上传一份并勾选表中的三个版本；不上传 sources、CFS 热修复包或测试包。
- [ ] 标记 Fabric API 为必需。Baritone Fabric API 也是必需的客户端依赖；若后台无法关联，在版本说明保留对应版本的外部下载地址。Quick Shulker 只对便携开盒功能必需；JEI、Mod Menu 和 Just Enough Characters 是可选的。
- [ ] 上传后实际下载、核对 SHA-256 与游戏版本，再回填平台版本／文件 ID；未做此步不声称已发布。
