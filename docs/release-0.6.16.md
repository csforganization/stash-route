## 装盒、拆盒和备货无需快捷潜影盒

直接在「仓库 → 模式」选择装盒或拆盒，或从「背包 → 备货」建立清单。**无需切换设置。** 当前连接支持 Quick Shulker 时仍从背包打开。没装或服务器没提供便携通道时，角色会临时放下需要的潜影盒、工作台或切石机，用完挖回、拾取并放回原槽。

- **空间紧张时自动潜行。** 优先用身旁的普通地面。找不到位置时，会尝试潜行点箱顶、木桶等可用表面，放好后松开潜行再打开。没有安全位置就停止，保留场地原有方块。
- **按手头的工具安排合成。** 工作站优先用背包里的，需要时再从仓库取，取来的工作站留在背包。回收切石机需要一把未锁定、至少还剩两点耐久的合适镐。没有镐时，有可行的工作台配方就改用工作台。
- **核对回收结果。** 放置要等服务器确认。掉落物滚远时，角色会尝试走一两步拾取，包括相邻箱顶。盒子要核对颜色、名称和 27 格内容。中途失去确认时会停下并提示检查坐标。
- **普通工作台配方仍可直接合成。** 服务器允许手动合成时，无需提前解锁，JEI 可选。适用于多物品清单、原版和模组的标准有序或无序配方。服务器限制合成、特殊机器和动态产物仍有各自限制。

### 第一次使用落地模式

在允许放置、挖掘且有正常方块掉落的生存区域站稳，清空双手和光标，松开潜行，在身旁留两格净空。装盒、拆盒至少留一个空背包格，备货至少留两个。使用普通工作站和原版潜影盒，盒子可以染色、改名。避开漏斗和其他玩家。若服务器会清除或修改掉落物，请勿使用落地模式。

按 F8 停止后，已发出的操作仍可能生效。请核对现场、背包和光标，手动收好遗留物品。已发送但没收到确认的便携请求不会自动再发一次。

### 选择安装包

退出游戏，保留仓库配置，从下方 Assets 选一份 JAR 替换旧版。客户端需要 **Java 25、Fabric Loader、对应游戏版本的 Fabric API 和 Baritone Fabric API**。

| Minecraft Java 版 | StashRoute 安装包 | Fabric Loader 最低版本 | Baritone |
| --- | --- | --- | --- |
| 26.1、26.1.1、26.1.2 | `stashroute-fabric-0.6.16+mc26.1.jar` | 0.19.3 | [1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0) |
| 26.2 | `stashroute-fabric-0.6.16+mc26.2.jar` | 0.19.3 | [1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0) |
| 26.3 | `stashroute-fabric-0.6.16+mc26.3.jar` | 0.19.5 | [1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0) |
| 26.4、26.4.1 | `stashroute-fabric-0.6.16+mc26.4.jar` | 0.20.1 | [1.21.0 社区移植版](https://github.com/MMZaini/baritone/releases/tag/v1.21.0) |

**26.4 和 26.4.1** 共用一份安装包。便携开盒需要 [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4)。要补充工作台配方，可加装 [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) 和 [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0)，这两个选装包标为 Beta。多人游戏仅在使用便携功能时需要服务器提供相应支持。

[验收记录](https://github.com/csforganization/stash-route/blob/v0.6.16/docs/acceptance-0.6.16.md) · [按游戏版本查看依赖和下载地址](https://github.com/csforganization/stash-route/blob/v0.6.16/docs/install-integrations.md) · [玩家指南](https://github.com/csforganization/stash-route/blob/v0.6.16/docs/player-guide.md) · [English changelog](https://github.com/csforganization/stash-route/blob/v0.6.16/docs/modrinth/changelog-0.6.16.md)
