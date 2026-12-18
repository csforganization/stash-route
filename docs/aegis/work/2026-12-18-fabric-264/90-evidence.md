# Fabric 26.4 / 26.4.1 移植 - Evidence


## EvidenceBundleDraft: fabric-264

- Artifact key: fabric-264
- Slice ID: fabric-264
- Type: 本地构建和客户端回归
- Source: Gradle、release-smoke、report-gate、compat-bindings
- Summary: 7 个正式版各 279 项 JUnit；24 个基础和选装场景、13 个报告或不可用状态场景通过；26.4 和 26.4.1 共享 JAR 并实测远距离寻路及 F8。
- Verifier: 逐版核对 SHA-256、探针结果、客户端退出码和游戏断言
- Evidence status: evidence-finalized

## 2026-12-18 本地验证

与 Mojang 正式版清单对账，共 7 个 26.x 版本。下列 SHA-256 来自本次实测的 0.6.12 安装包；旧版本为独立回归构建，不替换历史发行文件。

| Minecraft 客户端 | 构建基线 | SHA-256 |
| --- | --- | --- |
| 26.1、26.1.1、26.1.2 | 26.1 | `cf8b8ac299b6490cd059278f8d5757bc7f6eed60fc524bac6d79f647282f5f68` |
| 26.2 | 26.2 | `e41b66b2686c95a930f736252b347df06c39ee0f3495ebda49ab5e5e808e262c` |
| 26.3 | 26.3 | `7e91287bfaed83c7a8b9190997fbf274868a78a2378f0e28937bf07cd26b8b33` |
| 26.4、26.4.1 | 26.4 | `6c91eca5c67f8bca6d1d7432036e83de0db643938493322b4f7f84f9fde11dae` |

- **交付**：`./gradlew -Pminecraft_version=26.4.1 build` 仍输出以 26.4 构建的同一个安装包，元数据精确列出两版。使用 [PR #5199 作者的 Baritone 1.21.0](https://github.com/MMZaini/baritone/releases/tag/v1.21.0)，不是上游正式发布。构建与手动冒烟脚本按矩阵核对 SHA-256，玩家运行时由 Fabric 检查版本。
- **真实客户端**：按[矩阵](../../../../gradle/compatibility.json)分别跑无选装、Mod Menu、近期 Mod Menu + JECharacters，另在 26.1.1、26.1.2、26.4.1 测共享包的基线 API。两版新客户端实测分类、交互范围外寻路、途中 F8 取消且库存不变、重试取出并存回 1 个铁锭、设置入口、全拼和首字母搜索。每项核对 Java 客户端退出码 0 和对应成功标记，不以 gamescope 退出时的 139 代替客户端状态。
- **备货与选装**：26.1 至 26.3 的 5 个正式版各测有、无 JEI 两种备货报告。26.4 和 26.4.1 无匹配的 Quick Shulker，实测备货禁用，未验证便携装拆盒或自动合成。26.4 另测 JEI 32.5.0.12 与 MezzConfig 0.7.4 的连接注册；后者排除 26.4.1。各版两组接口探针和 26.1.2 同 ID 反例通过；地图、锁格接口通过不代表完整玩法验证。
- **范围**：按[本地 QA 指南](../../../../scripts/qa/README.md)复测。仅本地交付，未发布；正式发布前仍需核对远端 `All 26.x releases passed`、平台文档和届时可用的依赖。
