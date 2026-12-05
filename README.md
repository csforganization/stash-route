<img src="docs/images/banner-readme.png" alt="StashRoute（聚合仓储）">

# StashRoute（聚合仓储）

[![Minecraft 26.x](https://img.shields.io/badge/Minecraft-26.x-brightgreen)](https://www.minecraft.net/) [![Fabric](https://img.shields.io/badge/Mod%20Loader-Fabric-blue)](https://fabricmc.net/) [![MIT License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE) [![GitHub Release](https://img.shields.io/github/v/release/csforganization/stash-route)](https://github.com/csforganization/stash-route/releases/latest) [![CurseForge](https://img.shields.io/badge/CurseForge-Project-F16436?logo=curseforge&logoColor=white)](https://www.curseforge.com/minecraft/mc-mods/stashroute) [![](https://img.shields.io/badge/powered_by-dsh-4D6BFE?style=flat-square&logo=deepseek&logoColor=white)](https://github.com/deepseek-ai/deepseek-harness)

忘了铁锭放在哪个箱子？打开背包里的「仓库」，搜一下「铁锭」，选好数量，角色就会走到存铁的箱子旁，把它取回来。挖矿回家也一样：从背包选中圆石、煤炭和矿石，聚合仓储会按你设好的分类把它们分别存好。

这是一个 **Minecraft Java 版的 Fabric 客户端模组**，支持箱子、陷阱箱、木桶和放在地上的潜影盒。单人可以直接用；多人只需你自己安装，但请先确认服务器允许自动寻路和存取。它不是远程背包：角色要走到容器旁，才能真正拿到东西。

**[下载安装](#安装) · [联动模组怎么装](docs/install-integrations.md) · [第一次存取](#第一次存取) · [详细玩法](docs/player-guide.md) · [服务器推荐：洌泉](#服务器推荐)**

![仓库面板：上方是仓库库存，下方是背包，右侧是准备存取的物品](docs/images/warehouse-panel.png)

## 安装

1. 在启动器里选好 Minecraft 版本，安装 [Fabric Loader](https://fabricmc.net/use/installer/)，使用 **Java 25**。
2. 下载适合该游戏版本的 [Fabric API](https://modrinth.com/mod/fabric-api/versions) 和 [Baritone](https://github.com/cabaletta/baritone/releases)。Baritone 负责寻路，请选文件名以 `baritone-api-fabric` 开头的包。
3. 到 [GitHub 下载页](https://github.com/csforganization/stash-route/releases/latest) 选择与你的**完整游戏版本**一致的聚合仓储安装包，把它和上面两个模组放进该游戏实例的 `mods` 文件夹，再启动游戏。例如，玩 26.2 就选 `stashroute-fabric-0.6.10+mc26.2.jar`，不要选带 `-sources` 的文件。旧版 0.6.9 只支持 26.2；下载页没有对应版本时，不要拿其他版本的包代替。

| 你的 Minecraft 版本 | Fabric Loader 至少 | Fabric API 至少 | Baritone 选哪版 |
| --- | --- | --- | --- |
| 26.1 | 0.19.3 | 0.145.1 | 1.18.x |
| 26.1.1、26.1.2 | 0.19.3 | 0.145.4 | 1.18.x |
| 26.2 | 0.19.3 | 0.160.0 | 1.19.x |
| 26.3 | 0.19.5 | 0.161.0 | 1.20.x |

升级前先退出游戏，备份 `config/stashroute.json` 和 `config/stashroute/`，并从 `mods` 移出旧版聚合仓储，不要同时装两个版本。

## 第一次存取

找一个有空位的箱子，在背包里准备一块圆石：

1. **告诉模组这个箱子能放什么。** 打开箱子，点「容器分类」，选择「黑名单」，不添加任何物品，直接保存。这表示什么都不排除，可以存入任意物品。
2. **存进去。** 关上箱子，打开「背包 → 仓库」。点下方背包里的圆石，数量选 **1**。确认右侧列表，确保鼠标上没拿东西、没有潜行，再点「开始存取」。
3. **取回来。** 再打开仓库，这次点**上方库存**里的圆石，数量选 **1**，点「开始存取」。想中途停下可以按 **F8**；已经搬走的物品不会撤回。

仓库面板记住的是**上次开箱时看到的数量**。别人动过箱子或漏斗搬走了物品，重新打开箱子就能刷新；箱子多时可以用「仓库 → 仓库缓存」一起扫描。

## 仓库大了，还能怎么玩？

- **把不同地方分开管。** 按 **F9** 划定仓库区域，基地仓库和农场就能各看各的库存。想一次给一排箱子设规则，用[批量分类](docs/player-guide.md#批量分类)。
- **找箱子、存整组。** 准星对准已分类的箱子就能预览里面有什么。还可以在「选项 → 控制 → 聚合仓储」给[手持物品快捷操作](docs/player-guide.md#手持物品快捷键)绑键，一键存入主手物品，或带你找到存着同款物品的箱子。
- **给建筑工程备料。** 安装 [Quick Shulker](https://github.com/MoRanpcy/quickshulker) 且服务器允许便携开盒后，可以[自动装盒、拆盒](docs/player-guide.md#装盒与拆盒)，也可以从投影文件导入[备货清单](docs/player-guide.md#备货清单与缺料-hud)，边收集边看还差多少。普通箱子的存取不用装它。

### 导航与地图

装了 [Xaero 世界地图、小地图和 XaeroPlus](docs/player-guide.md#xaero-地图可选)，可以直接在地图上圈出仓库；不装地图也能用 **F9**。喜欢用拼音找物品，可以加装[通用拼音搜索](https://modrinth.com/mod/justenoughcharacters)，在仓库里输入 `td` 就能找到「铁锭」。这些都是可选功能。

## 服务器推荐

### 洌泉 MC 生存服务器｜来方块世界，建一处自己的家

想在熟悉的方块世界里开垦一片天地、搭起自己的家园，再和伙伴们一起探索与生活？欢迎来「洌泉」开启你的生存日常：从第一份物资、第一间小屋开始，把喜欢的风景一点点变成自己的世界。

**种田建造 · 结伴探索 · 书写你的生存故事**

➡️ **[访问洌泉服务器官网](https://洌泉.cn/)**，了解服务器详情与加入方式。

[![洌泉 MC 生存服务器宣传海报](docs/images/liequan-server-poster.jpg)](https://洌泉.cn/)

[文档索引](docs/README.md)
