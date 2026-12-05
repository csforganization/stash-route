# StashRoute 0.6.10 · Fabric 26.x 本地验收

工作树候选安装包，未上传发布平台。2026-12-05 根据 [Mojang 正式版清单](https://piston-meta.mojang.com/mc/game/version_manifest_v2.json) 选出的目标如下。每一行使用 Java 25、Gradle Wrapper，单独执行 `./gradlew -Pminecraft_version=<游戏版本> build` 及 `python3 scripts/release/check-compatibility.py --inspect <游戏版本> <安装包>`；五版构建、JUnit 和包内元数据/入口/Mixin 检查均通过。

| 安装包的游戏版本 | 最终二进制 SHA-256 |
| --- | --- |
| 26.1 | `ec8675382ac0f1b2919f346f80dcab05a441a1967fb4fc8e23c34193cd28a1c0` |
| 26.1.1 | `6f840d7c455135f12840c4c70e6b166a2e7bbf77d550fb61f57fdfcb26b656ce` |
| 26.1.2 | `5397ef28ae5a6d78e0e6d9870f5935eb47501730966adffbf76cf492131d300e` |
| 26.2 | `36ae53a711fd69ac2b8a258da95d554a9369b097d2f457ffc0d4edbfa9a02761` |
| 26.3 | `bd47f0e54a8cb2bf168c58422a5366d9289c25f751a938f210043eb82e0aa566` |

## 实机结果：15 / 15 通过

五个正式版分别在以下三种环境使用该行 SHA 的**同一个安装包**执行客户端门禁，全部有对应成功标记，游戏 JVM 和 Gradle 均以 0 退出。没有把编译成功代替实机结果。

## 测试如何判定

- **下限、无选装：** Fabric 在私有 `mods/` 中发现安装包和匹配的 Baritone，加入真实单人世界，用仓库面板从木桶取 1 枚铁锭再存回。集成服务端核对木桶/背包为 `1/0 → 0/1 → 1/0`，菜单已关闭、光标为空；字面搜索有效，没有拼音扩展。
- **下限、装 Mod Menu：** 从 Mod Menu 注册的工厂打开并关闭 StashRoute 配置页，核对进世界后 Baritone 的玩家和世界与客户端一致。
- **近期、装 Mod Menu 和 JECharacters：** 用相同的发行包、Loader 0.20.1、对应近期 Fabric API 和 Mod Menu，核对配置页和真实搜索结果（如 `tieding` 匹配「铁锭」而非「金锭」）。具体坐标见[依赖矩阵](../../../../gradle/compatibility.json)，复现见[隔离测试说明](../../../../scripts/qa/README.md)。环境不接触用户存档或启动器账号。准入要求是游戏 JVM 正常退出并输出行为标记；本机 gamescope 在部分 JVM 退出后自身返回 134/139，不作为游戏成功的替代证据。

## 26.2 既有多人流程

在独立 TCP 主客两端复跑 `run-smoke.sh --loopback`（Loader 0.19.5、Fabric API 0.161.0+26.2、Baritone 1.19.0）。前两次在重置取消场景的背包时超时，主机已移除 41 个物品而客机仍在等同步。让测试在服务端确认旧菜单已关、光标为空后才重置夹具，不改转移代码或预期数量。最终两端行为标记及 JVM/Gradle 均通过：正常取出 41/41、取消后 24/41、超容量只存入 5/12、同一菜单批次、A→B→A 重开、维度隔离与行走取货。此次没有复跑全部选装模组的多人玩法场景。

## 联动验证边界

- 三条官方 Baritone 线（1.18.0、1.19.0、1.20.0）的 `SettingsUtil.save(Settings)` 均为静态同步方法，并具有行走安全设置。没有把跨游戏 ABI 的 Baritone 当成通用依赖。
- [可复现的联动探针](../../../../scripts/compat-bindings/README.md)在根工作树对每版执行前一组合及近期组合，并在 26.1.2 检查同 ID 负例：10 组正例和 1 组拒绝均符合预期。夹具固定 37 个官方发行文件的 URL、Fabric 元数据和 SHA-256。
- 以真实发行 JAR 做只读绑定验证：Xaero 三件套、Inventory Profiles Next/libIPN、MoRanpcy 的 Quick Shulker。26.1 系列与 26.3 都测试了 World Map / Minimap / XaeroPlus `1.47.2 / 26.6.2 / 2.37.2` 与 `1.47.1 / 26.6.1 / 2.37.1` 的对应游戏构建；26.1 测试 IPN 2.3.7、2.3.8，26.3 测试当时已发行的 2.3.8。Quick Shulker 26.1 的 3.0.1、3.1.0 和 26.3 的 3.1.0、3.1.1 均有可绑定的开盒入口；同名 `quickshulker` 1.0.2 无此入口，不启用该功能。
- 只读绑定证明方法、字段、通道和回调符合已知接口，不证明每种服务器配置都允许开盒，也不证明所有联动 UI 已逐版实玩。未覆盖任意未来依赖、快照、其它加载器或所有第三方服务器。GitHub Actions 是否通过、远端分支保护是否启用，以远端实际运行和设置为准。

## 发布前防漏

与官方清单不符时拒绝继续。离线反例检查已验证：模拟新增正式版 26.4、缺少正式版信息、为空的上游结果、对 26.1 误传 26.1.2 安装包均被拒绝；预发行快照不增加正式矩阵行。
