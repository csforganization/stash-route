# 选装模组 ABI 门禁

在 Linux CI checkout 根目录使用 Python 3.8+、JDK 25、`bubblewrap`（需可用的非特权用户命名空间）：

```sh
python3 scripts/compat-bindings/check.py --game "$GAME"
```

`GAME` 支持 `26.1`、`26.1.1`、`26.1.2`、`26.2`、`26.3`。独立 Gradle init task 构建该游戏的生产 JAR，再导出其测试运行依赖；不修改根构建脚本，不使用其他版本的客户端。探针检查实际 Minecraft 版本、StashRoute 元数据以及每个外部 JAR 声明的 Minecraft 范围。

`fixtures.json` 固定两组实际发行物，不在 CI 中自动选 `latest`。清单键是 Modrinth 版本 ID 或 MoRanpcy/quickshulker 官方 GitHub Release tag。下载只允许这些官方分发域和 GitHub 的 HTTPS 资产重定向，验证提交的 SHA-256、Fabric mod ID 和版本；不会解压 JAR 提供的路径。更新清单时，应核对 Modrinth 版本文件 SHA-512（GitHub 取对应官方 Release），重新计算 SHA-256，按 XaeroPlus 发布文件指定的 World Map/Minimap 组合配套，不可仅因 mod ID 或游戏名相似便认定兼容。

每个组合使用新的无网络 JVM，无宿主工作区、用户目录、可写宿主挂载或凭据环境。JVM 调用生产 Xaero 反射适配层、IPN 锁槽 facade 绑定和 Quick Shulker sender 绑定。26.3 两组 IPN 都是 2.3.8/libIPN 6.9.0，因为没有第二个该线的 Fabric 发行物。26.1.2 另用同 ID 的 Quick Shulker 1.0.2 作为负例，要求拒绝绑定。下载失败、摘要或绑定不符、沙箱不可用均退出非零，不跳过。正常或异常退出时 Python 清理临时夹具；Gradle 构建产物遵循原项目规则。

此门禁不启动游戏、不连接服务器、不发开盒包、不点击或读取真实玩家库存。通过表示 ABI 能力探测与负例按预期，不等价于在游戏中完成地图绘制或装拆盒。
