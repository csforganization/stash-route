## 自动合成和连续存取修复

**讲台可以从原木和书开始备货了。** 有多种木材可选时，规划器会先检查现有材料，再尝试下一步。26.2 实测中，配方书还没解锁讲台，开启自动合成并装好 JEI 后，用 6 根云杉原木和 9 本书合成了 3 个讲台，全部装盒回存。服务器要求解锁配方时仍需先解锁。

**关掉箱子矿车后可以直接开始存取。** 修复了必须手动再点一次容器才能继续的问题。开箱时，重复到达的相同库存同步不会再误停任务。如果槽位内容意外变化，任务仍会停止。

### 其他修复

- 只有切石机配方时，会继续从 JEI 查询工作台配方。达到合成规划的搜索上限时会单独提示。
- 第一次保存分类前已移动物品时，仓库会等待服务器确认库存。若显示未扫描，重新打开容器或扫描即可刷新。
- 备货优先选有地方回存的空潜影盒。同名仓库可以通过两角坐标区分。
- 拆盒会复核符合分类规则的容器。只够再放 5 件时，就取出 5 件，其余留在盒中。使用 Inventory Profiles Next 时，请把盒子放在未锁定的格子里。
- 长按 **F10** 只取消一次草稿，松开再按才会撤销上一批更改。恢复配对的大木桶在批量取消分类后也能撤销。

### 选择安装包

退出游戏，保留仓库配置，从下方 Assets 选一份 JAR 替换旧版。客户端需要 **Java 25、Fabric Loader、对应游戏版本的 Fabric API 和 Baritone Fabric API**。

| Minecraft Java 版 | StashRoute 安装包 | Fabric Loader 最低版本 | Baritone |
| --- | --- | --- | --- |
| 26.1、26.1.1、26.1.2 | `stashroute-fabric-0.6.14+mc26.1.jar` | 0.19.3 | [1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0) |
| 26.2 | `stashroute-fabric-0.6.14+mc26.2.jar` | 0.19.3 | [1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0) |
| 26.3 | `stashroute-fabric-0.6.14+mc26.3.jar` | 0.19.5 | [1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0) |
| 26.4、26.4.1 | `stashroute-fabric-0.6.14+mc26.4.jar` | 0.20.1 | [1.21.0 社区移植版](https://github.com/MMZaini/baritone/releases/tag/v1.21.0) |

**26.4 和 26.4.1** 已用同一份安装包实测备货。便携开盒需要 [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4)。要补充工作台配方，可加装 [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) 和 [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0)，这两个选装包标为 Beta。多人游戏还需要服务器支持便携开盒。

[按游戏版本查看依赖和下载地址](https://github.com/csforganization/stash-route/blob/v0.6.14/docs/install-integrations.md) · [玩家指南](https://github.com/csforganization/stash-route/blob/v0.6.14/docs/player-guide.md) · [English changelog](https://github.com/csforganization/stash-route/blob/v0.6.14/docs/modrinth/changelog-0.6.14.md)
