# 按游戏版本安装聚合仓储的联动模组

**只想让角色走到箱子旁存取物品？** 装好聚合仓储、Fabric API 和 Baritone 就够了。下面的地图、拼音搜索、潜影盒和锁格功能都是选装，不必把整张表都下载一遍。

## 第一步：认准你玩的版本

在启动器里选中平时玩的游戏实例，看清 **Minecraft 的完整版本号**（例如 `26.1.2`），并确认加载器是 **Fabric**、Java 是 **25**。不要把模组装到另一个整合包，也不要选 Forge 或 NeoForge 的文件。

还没装聚合仓储？先看[基础安装说明](../README.md#安装)。**26.1、26.1.1、26.1.2 三个正式版都选 `+mc26.1.jar` 结尾的聚合仓储安装包**；26.2 和 26.3 则分别选 `+mc26.2.jar` 和 `+mc26.3.jar`。表中“26.1 / 26.1.1 / 26.1.2”列推荐的 Fabric API `0.155.4+26.1.2` 和其他联动组合适用于这三个 26.1 正式版；自行换版本时，仍要核对各模组下载页列出的游戏版本。

## 第二步：按功能下载

**装盒、拆盒、备货和自动合成**从 0.6.16 起无需 Quick Shulker。没有便携功能时会临时放置并回收潜影盒、工作台和切石机。自 0.6.15 起，普通工作台配方无需提前解锁，JEI 可选。服务器开启限制合成时仍按服务器规则执行。详见[玩家指南](player-guide.md)。

<a id="26-4"></a>
### 26.4 和 26.4.1

使用 Java 25、Fabric Loader 0.20.1 或更新版本。把下面三个文件放进客户端 `mods` 目录：

1. [stashroute-fabric-0.6.16+mc26.4.jar](https://github.com/csforganization/stash-route/releases/download/v0.6.16/stashroute-fabric-0.6.16%2Bmc26.4.jar)（两版通用）。
2. [Fabric API 0.169.5+26.4.1](https://modrinth.com/mod/fabric-api/version/tqkeSlzt)（同时支持两版）。
3. [Baritone 社区移植版](https://github.com/MMZaini/baritone/releases/tag/v1.21.0) 的 `baritone-api-fabric-1.21.0.jar`。这是 [上游 PR #5199](https://github.com/cabaletta/baritone/pull/5199) 作者的构建，非上游正式发行物。测试用文件 SHA-256：`0fb5f7b415bf3a71fea822c0dfaf600152563f1605dc1ea596a7cd70512043c1`。不要与旧版或 standalone 包混装。

选装设置入口可用 [Mod Menu 22.0.0-rc.2](https://modrinth.com/mod/modmenu/version/zztVUZrE)。[JECharacters 4.6.9](https://modrinth.com/mod/justenoughcharacters/version/fTpybBSu) 的发布页只列到 26.3，但同一文件在两版均已实测全拼和首字母搜索。地图和锁格的两套接口检查版本见[选装清单](../scripts/compat-bindings/fixtures.json)，接口通过不代表全部地图和锁格操作已实测。

**选装便携开盒和工作站**。26.4 和 26.4.1 都可使用 MoRanpcy 的 [Quick Shulker 3.1.1-26.4](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.4)。多人游戏需要服务器也支持便携开盒。

**选装 JEI 补充配方。** 两版都实测了 [JEI 32.5.0.18](https://modrinth.com/mod/jei/version/91ezNmj9) 和 [MezzConfig 0.7.6](https://modrinth.com/mod/mezzconfig/version/KqcEYBc0)。这两个依赖的下载页标为 Beta。普通工作台自动合成、仓库存取和拼音搜索均可不装它们。

### 26.1 至 26.3

竖着看**自己的游戏版本那一列**。每个链接都指向具体版本的下载页；Modrinth 点 **Download**，GitHub 展开 **Assets** 选 `.jar`。不要下载 `Source code`、`-sources.jar` 或 `-standalone-` 包。

| 想用什么 | 26.1 / 26.1.1 / 26.1.2 | 26.2 | 26.3 |
| --- | --- | --- | --- |
| **仓库存取（必装这两个）** | [Fabric API 0.155.4](https://modrinth.com/mod/fabric-api/version/1Tj1Vv5F) + [Baritone 1.18.0](https://github.com/cabaletta/baritone/releases/tag/v1.18.0) | [Fabric API 0.161.1](https://modrinth.com/mod/fabric-api/version/cSTVVyPF) + [Baritone 1.19.0](https://github.com/cabaletta/baritone/releases/tag/v1.19.0) | [Fabric API 0.168.0](https://modrinth.com/mod/fabric-api/version/MkVuWdxf) + [Baritone 1.20.0](https://github.com/cabaletta/baritone/releases/tag/v1.20.0) |
| 拼音搜索（只装客户端，不需要 JEI） | [JECharacters 4.6.9](https://modrinth.com/mod/justenoughcharacters/version/fTpybBSu) | [JECharacters 4.6.9](https://modrinth.com/mod/justenoughcharacters/version/fTpybBSu) | [JECharacters 4.6.9](https://modrinth.com/mod/justenoughcharacters/version/fTpybBSu) |
| 从 JEI 补充自动合成配方（选装） | 26.1 / 26.1.1：[JEI 29.37.0.100](https://modrinth.com/mod/jei/version/8jzi56L3)；26.1.2 可用 [JEI 29.54.0.123](https://modrinth.com/mod/jei/version/J55aCpsE) + [MezzConfig](https://modrinth.com/mod/mezzconfig/version/7DOlBizd) | [JEI 30.48.0.244](https://modrinth.com/mod/jei/version/j62WSkzi)（内置所需 MezzConfig） | [JEI 31.24.0.132](https://modrinth.com/mod/jei/version/s5IfQyC6) + [MezzConfig 0.7.1](https://modrinth.com/mod/mezzconfig/version/26GXFp06) |
| 从模组菜单打开设置 | [Mod Menu 18.0.2](https://modrinth.com/mod/modmenu/version/ZJ6YTrMY) | [Mod Menu 20.0.4](https://modrinth.com/mod/modmenu/version/6Y7arWuG) | [Mod Menu 21.0.2](https://modrinth.com/mod/modmenu/version/Gu63yAGP) |
| 在地图上圈仓库（同列三个都装） | [世界地图](https://modrinth.com/mod/xaeros-world-map/version/ZpUBkoFm) + [小地图](https://modrinth.com/mod/xaeros-minimap/version/DVSdniw4) + [XaeroPlus](https://modrinth.com/mod/xaeroplus/version/PakPJqDK) | [世界地图](https://modrinth.com/mod/xaeros-world-map/version/W8qSt5Gs) + [小地图](https://modrinth.com/mod/xaeros-minimap/version/kYWdcLLn) + [XaeroPlus](https://modrinth.com/mod/xaeroplus/version/GVT2mhmH) | [世界地图](https://modrinth.com/mod/xaeros-world-map/version/VM8lNSSM) + [小地图](https://modrinth.com/mod/xaeros-minimap/version/MfxfgXaO) + [XaeroPlus](https://modrinth.com/mod/xaeroplus/version/7BI7mCc7) |
| 便携开盒和工作站（免放置） | [Quick Shulker 3.1.0-26.1](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.1) | [Quick Shulker 3.1.0-26.2](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.0-26.2) | [Quick Shulker 3.1.1-26.3](https://github.com/MoRanpcy/quickshulker/releases/tag/3.1.1-26.3) |
| 搬运时避开锁定的背包格 | [Inventory Profiles Next](https://modrinth.com/mod/inventory-profiles-next/version/lOBWkkzv) + [libIPN](https://modrinth.com/mod/libipn/version/94nbGWNs) | [Inventory Profiles Next](https://modrinth.com/mod/inventory-profiles-next/version/oQFRysLk) + [libIPN](https://modrinth.com/mod/libipn/version/gCGiN7gp) | [Inventory Profiles Next](https://modrinth.com/mod/inventory-profiles-next/version/y8vT21Sb) + [libIPN](https://modrinth.com/mod/libipn/version/aKBFonyQ) |
| Carpet 大木桶 | [Fabric Carpet](https://modrinth.com/mod/carpet/version/ygtmLbO3) + [TIS Addition](https://modrinth.com/mod/carpet-tis-addition/version/9r0SBdIE) | [Fabric Carpet](https://modrinth.com/mod/carpet/version/bGrLxJ8v) + [TIS Addition](https://modrinth.com/mod/carpet-tis-addition/version/eo0F9BTy) | [Fabric Carpet](https://modrinth.com/mod/carpet/version/yt9oDFOj) + [TIS Addition](https://modrinth.com/mod/carpet-tis-addition/version/eLuQcDxh) |

**这几个地方最容易选错：**

- **Baritone**：在 Assets 里找 `baritone-api-fabric-版本号.jar`。例如玩 26.2 选 `baritone-api-fabric-1.19.0.jar`。
- **拼音搜索**：表里三列指向同一个 Fabric 安装包，下载一次即可。把它放进当前实例的 `mods` 文件夹，重启后就能在仓库里用全拼或首字母搜索中文物品名。
- **JEI 和拼音插件不是一回事。** JEI 用于查配方，勾选备货面板的「自动合成」才会使用；JECharacters 用于按拼音查物品。手动装 JEI 时，表里写有 MezzConfig 就一起装，启动器已经装过则不要放第二份。26.1 / 26.1.1 不要拿只支持 26.1.2 的 MezzConfig 来凑版本。
- **锁格**：除表里的 IPN 和 libIPN 外，还需要 [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin/version/5gm6MHc3)。如果启动器已自动装好这三个，就不用再手动复制一次。
- **Quick Shulker**：选表里 **MoRanpcy** 的版本。同名模组的便携接口可能不同。要从投影文件导入备货清单，**不要求安装 Litematica**。

## 第三步：放进正确的文件夹

1. 完全退出游戏。在启动器里对**刚才确认过版本的实例**选择「打开游戏目录」或「打开实例文件夹」，进入 `mods`。
2. 将下载的 `.jar` **原样放进去，不用解压**。更新已有模组时，先把它的旧 JAR 移出 `mods`；同一个模组不要同时留两个版本。
3. 从同一个 Fabric 实例启动。建议先只装必需模组，确认「背包 → 仓库」能打开，再按功能一次加一组。比如玩 **26.2**，只想在地图上圈仓库，就加表中 **26.2 列的三个 Xaero 包**；不用装 Quick Shulker 或 IPN。

## 多人游戏：哪些需要服主配合？

- **聚合仓储、Baritone、Mod Menu、JECharacters、Xaero 地图、IPN 锁格**：这些仓库功能装在你自己的客户端即可。使用自动寻路和存取前，先确认服务器允许。
- **Quick Shulker**：单人可按需安装。多人若想从背包直接打开盒子和工作站，服务器也要支持。只装客户端、服务器未提供对应通道时，自动使用[临时放置与回收](player-guide.md#临时放置与回收)。若通道可用但开盒请求超时，先检查现场与背包。
- **Carpet 大木桶**：单人安装 Fabric Carpet 和 TIS Addition，再开启 `largeBarrel`。多人由服主安装这两个模组并开启[大木桶规则](https://carpet.tis.world/zh-Hans/docs/rules#大木桶-largebarrel)；你自己的客户端装 Fabric Carpet 接收规则即可。普通木桶不用装它们。

## 装好后怎么看？

- **设置或拼音**：有 Mod Menu 时，从「模组 → 聚合仓储 → 配置」打开设置。要试拼音，切到中文，在有铁锭的仓库搜 `tieding` 或 `td`。
- **地图或装盒**：打开当前世界的 Xaero 世界地图，找「划定仓库」；不装地图也可以按 **F9**。打开仓库右侧的「模式」选择装盒或拆盒。鼠标悬停在「模式」或背包的「备货」按钮上，可查看落地模式提示。
- **启动器提示缺少模组或版本不符**：先看提示点名的是哪个模组，再核对**游戏版本、Fabric 版、所需前置**三项。版本页没列出你的游戏版本时，不要靠改文件名或拿相邻大版本的 JAR 来凑。

下一步：[用一个箱子试存取](../README.md#第一次存取) · [查看装盒、地图和备货的详细玩法](player-guide.md)。
