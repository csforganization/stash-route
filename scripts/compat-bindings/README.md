# 选装模组 ABI 门禁

在 Linux CI checkout 根目录使用 Python 3.8+、JDK 25、`bubblewrap`（需可用的非特权用户命名空间）：

```sh
python3 scripts/compat-bindings/check.py --game "$GAME"
```

`GAME` 支持 `26.1`、`26.1.1`、`26.1.2`、`26.2`、`26.3`、`26.4`、`26.4.1`。省略 `--jar` 时，先按游戏所属发行线构建安装包，再独立以 `-PexactRuntime=true` 导出指定游戏的测试运行依赖。例如 `--game 26.1.2` 会构建 `+mc26.1.jar`，在 **26.1.2** 的 Minecraft、Fabric API 和 Loader 类路径上检查，不会生成 26.1.2 专属安装包。

26.4 和 26.4.1 共用 `+mc26.4.jar`，分别绑定两组 Xaero 和同一组 IPN 2.3.9 / libIPN 6.10.0。两组都使用 Quick Shulker 3.1.1-26.4，要求成功绑定开盒接口。实际备货与服务器限合成检查见[客户端验证](../qa/README.md#automatic-crafting-and-report-gate)。

要测试已经构建的候选包（CI 使用此模式，**不重新打包**）：

```sh
python3 scripts/compat-bindings/check.py --game 26.1.2 --jar build/libs/stashroute-fabric-0.6.14+mc26.1.jar
```

CI 每条发行线只构建一次；先保留只读 JAR 和 SHA-256，再为该线每个精确游戏版本分别运行 JUnit、绑定探针和客户端门禁。所有成员通过才上传该 JAR 一次。探针拒绝文件名或版本集合不符的包；沙箱从 `/subject.jar` 加载并核对实际桥接类的来源，同时检查 Minecraft 运行时版本和每个外部 JAR 声明的游戏范围。

`fixtures.json` 固定两组实际发行物，不在 CI 中自动选 `latest`。清单键是 Modrinth 版本 ID 或 MoRanpcy/quickshulker 官方 GitHub Release tag。下载只允许这些官方分发域和 GitHub 的 HTTPS 资产重定向，验证提交的 SHA-256、Fabric mod ID 和版本；不会解压 JAR 提供的路径。更新清单时，应核对 Modrinth 版本文件 SHA-512（GitHub 取对应官方 Release），重新计算 SHA-256，按 XaeroPlus 发布文件指定的 World Map/Minimap 组合配套，不可仅因 mod ID 或游戏名相似便认定兼容。

每个组合使用新的无网络 JVM，无宿主工作区、用户目录、可写宿主挂载或凭据环境。JVM 调用生产 Xaero 反射适配层、IPN 锁槽 facade 绑定和 Quick Shulker sender 绑定。26.3 两组 IPN 都是 2.3.8/libIPN 6.9.0，因为没有第二个该线的 Fabric 发行物。26.1.2 另用同 ID 的 Quick Shulker 1.0.2 作为负例，要求拒绝绑定。下载失败、摘要或绑定不符、沙箱不可用均退出非零，不跳过。正常或异常退出时 Python 清理临时夹具；Gradle 构建产物遵循原项目规则。

此门禁不启动游戏、不连接服务器、不发开盒包、不点击或读取真实玩家库存。通过表示 ABI 能力探测与负例按预期，不等价于在游戏中完成地图绘制或装拆盒。
