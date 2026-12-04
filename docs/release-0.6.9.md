# StashRoute 0.6.9（聚合仓储）

适用于 **Minecraft Java 26.2 / Fabric / Java 25**。客户端需安装 Fabric API 和 [Baritone Fabric API 1.19.0](https://github.com/cabaletta/baritone/releases/download/v1.19.0/baritone-api-fabric-1.19.0.jar)。

## 更新内容

- 新增三个默认未绑定的快捷键：存入主手整组、输入数量取出同款物品、寻路并打开有货的容器。取出时先补主手，再将剩余放入可用背包槽。找箱时先用缓存定位，再检查实际菜单。若候选已缺货，则关闭菜单并继续查找。
- 在 Mod Menu 的「聚合仓储设置 → 设置快捷键」中可修改全部八个键位。简体中文下，模组菜单显示「聚合仓储」及中文简介，控制分类、设置标题和任务通知也随游戏语言切换。
- 旧版批量取消键的迁移状态会保存。编辑器会校验原版选项文件是否写入成功，失败时显示提示。
- 保存仓库缓存时，先以读取端的 NBT 额度验证新文件，成功后再原子替换旧文件。
- 可选联动按是否安装及运行时接口启用。测试基线见[安装与兼容性说明](../README.md)。

## 英文更新日志

[Modrinth](modrinth/changelog-0.6.9.md) · [CurseForge](curseforge/changelog-0.6.9.md)

## 下载

- [GitHub Release](https://github.com/csforganization/stash-route/releases/tag/v0.6.9)
- [安装 JAR](https://github.com/csforganization/stash-route/releases/download/v0.6.9/stashroute-0.6.9.jar)
- [完整源码包](https://github.com/csforganization/stash-route/releases/download/v0.6.9/stashroute-0.6.9-project.zip)
