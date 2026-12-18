## 新增 Minecraft 26.4 和 26.4.1 支持

两个正式版共用一个 Fabric 安装包。新版适配了仓库面板、配方书布局和 HUD。普通容器可分类、搜索、自动寻路存取，途中可按 **F8** 停止任务。

### 26.4 / 26.4.1 安装

使用 **Java 25** 和 **Fabric Loader 0.20.1 或更新版本**。退出游戏，保留仓库配置，将旧版聚合仓储和 Baritone 替换为以下组合：

- `stashroute-fabric-0.6.13+mc26.4.jar`（见下方 Assets）
- [Fabric API 0.169.5+26.4.1](https://modrinth.com/mod/fabric-api/version/tqkeSlzt)（两版通用）
- [Baritone API Fabric 1.21.0](https://github.com/MMZaini/baritone/releases/download/v1.21.0/baritone-api-fabric-1.21.0.jar)：这是 [PR #5199](https://github.com/cabaletta/baritone/pull/5199) 作者的**社区移植版**，不是上游正式发行版。不要与其他 Baritone 包混装。

**选装限制：** 这两版尚无匹配的 Quick Shulker，暂不能便携装拆盒或投影备货。26.4.1 缺少配套的 MezzConfig，不建议安装仅支持 26.4 的 JEI 依赖组合。两项均不影响普通仓库存取。Mod Menu 设置和 JECharacters 拼音搜索可用。

### 其他版本

| Minecraft Java 版 | Fabric 安装包 | Baritone Fabric API |
| --- | --- | --- |
| 26.1、26.1.1、26.1.2 | `stashroute-fabric-0.6.13+mc26.1.jar` | 1.18.0 |
| 26.2 | `stashroute-fabric-0.6.13+mc26.2.jar` | 1.19.0 |
| 26.3 | `stashroute-fabric-0.6.13+mc26.3.jar` | 1.20.0 |

旧版本同样需要 Java 25、Fabric Loader、对应游戏版本的 Fabric API 和 Baritone Fabric API。[按游戏版本查看依赖下载和联动安装指南](https://github.com/csforganization/stash-route/blob/v0.6.13/docs/install-integrations.md)
