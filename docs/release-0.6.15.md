## 未解锁也能直接自动合成

打开「背包 → 备货」，添加物品并勾选「自动合成」。只要服务器允许手动摆放合成，**普通工作台配方无需提前解锁，JEI 也可以不装**。这次修复适用于整张清单，包括中间材料、原版物品和采用标准有序或无序配方的模组物品。

- 同一种成品有多种做法时，即使配方书里已经有一种，任务也会继续查找可用做法。大清单靠后的物品也能参与规划。
- 服务器没有同步某类普通配方时，可以从游戏和已安装模组自带的数据读取这类配方，并检查 Fabric 加载条件。安装 JEI 后还会查询其公开的工作台配方。
- 蛋糕、蜂蜜块等配方留下的空桶和玻璃瓶现在会收回，按余料设置处理。即使玻璃瓶本身又能合成别的物品，也只收回原瓶。
- 26.2 双客户端实测中，一次备货合成台球杆、标准台球桌、书各 1 件和橡木台阶 5 个。四种成品开工前均未解锁，客端有无 JEI 都回存了 **8/8 件**。另有 1 块木板和 1 个台阶单独入库。

多人游戏需要服务器支持 Quick Shulker 便携开盒和工作台。如果服务器开启了 `minecraft:limited_crafting`，报告会提示限制合成。仅服务器安装的数据包可能改变做法。多个模组用相同材料和摆法合成不同物品时，以服务器实际返回的产物为准。机器、熔炉和依赖输入动态生成结果的特殊配方不属于普通工作台合成。

### 选择安装包

退出游戏，保留仓库配置，从下方 Assets 选一份 JAR 替换旧版。客户端需要 **Java 25、Fabric Loader、对应游戏版本的 Fabric API 和 Baritone Fabric API**。

| Minecraft Java 版 | StashRoute 安装包 | Fabric Loader 最低版本 | Baritone |
| --- | --- | --- | --- |
| 26.1、26.1.1、26.1.2 | `stashroute-fabric-0.6.15+mc26.1.jar` | 0.19.3 | [1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0) |
| 26.2 | `stashroute-fabric-0.6.15+mc26.2.jar` | 0.19.3 | [1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0) |
| 26.3 | `stashroute-fabric-0.6.15+mc26.3.jar` | 0.19.5 | [1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0) |
| 26.4、26.4.1 | `stashroute-fabric-0.6.15+mc26.4.jar` | 0.20.1 | [1.21.0 社区移植版](https://github.com/MMZaini/baritone/releases/tag/v1.21.0) |

**26.4 和 26.4.1** 共用一份安装包。便携开盒需要 [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4)。要补充工作台配方，可加装 [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) 和 [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0)，这两个选装包标为 Beta。多人游戏还需要服务器支持便携开盒。

[验收记录](https://github.com/csforganization/stash-route/blob/v0.6.15/docs/acceptance-0.6.15.md) · [按游戏版本查看依赖和下载地址](https://github.com/csforganization/stash-route/blob/v0.6.15/docs/install-integrations.md) · [玩家指南](https://github.com/csforganization/stash-route/blob/v0.6.15/docs/player-guide.md) · [English changelog](https://github.com/csforganization/stash-route/blob/v0.6.15/docs/modrinth/changelog-0.6.15.md)
