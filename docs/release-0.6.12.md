## 修复内容

- **已有大木桶绑定恢复：** 多人 Carpet 握手正常、但未收到 `largeBarrel` 规则时，手动打开一个先前已分类、两半结构未变的大木桶。收到服务器完整的 54 格库存后，当前世界的已有配对可重新显示和扫描，不用重新分类。恢复不会创建新配对或删除重叠记录；服务器明确同步的规则优先。缺规则的情况下，重连或切换客户端世界后可能还需要再开一次。
- **备货缺料不再反复开同一个箱子：** 同一个空潜影盒不会既被保留用于打包，又被当作合成原料。开箱前已知缺料就直接结束；如果缓存过期、借出空盒后才发现缺料，就尝试归还一次然后结束，并保留未完成目标。正常备货仍只统计确认回存的物品。

## 下载

| Minecraft Java 版 | Fabric 安装包 | Baritone Fabric API |
| --- | --- | --- |
| 26.1、26.1.1、26.1.2 | `stashroute-fabric-0.6.12+mc26.1.jar` | 1.18.x（验证 1.18.0） |
| 26.2 | `stashroute-fabric-0.6.12+mc26.2.jar` | 1.19.x（验证 1.19.0） |
| 26.3 | `stashroute-fabric-0.6.12+mc26.3.jar` | 1.20.x（验证 1.20.0） |

需要 **Java 25**、Fabric Loader、对应游戏版本的 **Fabric API** 和 Baritone Fabric API。26.1 系列三版共用同一 JAR，无需下载三个包。安装前退出游戏，用新 JAR 替换旧版，不删除仓库配置。备货需兼容的 Quick Shulker；JEI 仅为可选配方来源。

[联动安装指南](https://github.com/csforganization/stash-route/blob/v0.6.12/docs/install-integrations.md)
