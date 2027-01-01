# StashRoute 0.6.14-rc.1 合成和存取验收

基于 `47d587c`，用 `-Pversion=0.6.14-rc.1` 在隔离目录构建。本文记录本地候选包的验证。未发布到 GitHub、Modrinth 或 CurseForge，未运行远端发布门禁。

## 26.2 的两个问题

复现环境为 Fabric Loader 0.20.1、Fabric API 0.161.2+26.2 和 Baritone 1.19.0。合成用例另装 JEI 30.48.0.244 与 Quick Shulker 3.1.0-26.2。使用真实游戏界面和隔离世界，结果按服务器库存核验。对照组为 0.6.13，SHA-256 为 `d2803a83335c56672ea5f7ff012642a616390296b65c2f7c99cfb3719debadec`。

| 操作 | 修复前 | 候选包 |
| --- | --- | --- |
| 配方书未解锁讲台。仓库提供 6 根云杉原木、9 本书、1 个空潜影盒，背包有工作台。请求 3 个讲台 | 0/3，报告为 `LIMIT` | 3/3，原木和书用完，服务器木桶里的潜影盒含 3 个讲台 |
| 打开并关上箱子矿车，接着从已分类的木桶自动取出铁锭 | 0/1，要求先手动开关容器 | 1/1，无须额外点箱子 |
| 回存前，服务端在开箱时重复发送相同整箱内容、单槽和空光标 | 仅修复矿车的中间包在此停于 0/1 | 1/1，铁锭回到木桶，玩家背包和光标均无残留 |
| 在下一次取出前，让服务端改变另一个槽位 | 安全对照 | 自动停止，铁锭原样留在木桶，未确认取出 |

- [讲台场景](../src/smoke/java/dev/stashroute/smoke/PreparationReportSmoke.java)和[存取场景](../src/smoke/java/dev/stashroute/smoke/WarehouseRoundTrip.java)已纳入[打包后验证](../scripts/qa/release-smoke.gradle)。新检查分别要求 `STASHROUTE_LECTERN_PASS stored=3 spruceLogs=6 books=9` 和 `STASHROUTE_MINECART_PASS withdrawn=1 deposited=1 changedSlotStopped=true`，并检查两种同步都确实从服务端发出。
- 使用额外的本地测试场景加载《方庭球韵》1.0.7。配方书未解锁、服务器允许自由合成时，同时请求台球杆和标准台球桌，服务端核实同一盒内各 1 件。此场景未纳入通用矩阵。原多人服是否下发这两个配方、是否开启限合成，现有证据无法确认。
- 日志中的“检测到手动操作或容器状态意外变化”涵盖多种中断。上述复现只证明重复同步可以触发同一提示，无法反推每次历史中断的原因。

## 修改和边界

1. [合成规划](../src/main/java/dev/stashroute/transfer/CraftPlan.java)从仓库和背包已有物品出发，先排除完全没有材料来源的选项。书架的 6 格木板若各有 12 个选项，先枚举整张网格就有 2,985,984 种组合。现在边选择边检查供料，回溯时撤掉失败分支的依赖。沿用原搜索上限，诊断仍会报告缺少的材料。单测覆盖混合木材和少 1 本书时只够 2 个讲台。
2. [JEI 补充查询](../src/main/java/dev/stashroute/transfer/ExtraCraftRecipes.java)会在只有切石机配方时继续查普通工作台配方。单次运行时异常只放弃当次补充，接口不兼容仍禁用该绑定。服务器限合成、隐藏配方、特殊配方与带合成余物的限制保持不变。触及搜索上限会单独提示。
3. [开箱关联](../src/main/java/dev/stashroute/storage/PendingMenuOpen.java)处理无方块序号的实体交互和同一 tick 内的累积确认。上次交互阻塞新任务时，可用一次原版统计请求确认服务器处理顺序。旧回复不能解锁新交互。只在仍等候目标开箱时，将自动开箱匹配窗口延至 100 tick 且最多 5 秒。普通手动关联仍限 12 tick 和 750 毫秒。
4. [存取菜单](../src/main/java/dev/stashroute/transfer/TransferMenu.java)仅在本菜单首次自动点击前允许完全相同的重复同步，版本号须相同或紧接上次。统计回复和重复同步均不计为搬运成功。发出点击后继续严格校验服务器回执。

## 跨进程联机验证

用 `scripts/qa/run-smoke.sh` 的 `--jar` 和 `--baritone-jar` 指定上述 26.2 候选包及 Baritone，再加 `--loopback --prepare-only` 生成独立目录。在该目录用 `-Ploader_version=0.20.1 -Pfabric_api_version=0.161.2+26.2` 运行 `runClientGameTest`，每个游戏进程限制为 1,536 MiB 堆和 4 个可用处理器。测试主机不加载 StashRoute，访客通过 TCP 连接。仅在隔离主机测试代码中，让玩家选好首单后的第一次方块交互延迟约 1 秒，再走原版开箱流程。主机实测延迟为 1000 毫秒。

- 两个容器合计取出 41/41。取消对照停在 24/41，另一个容器保留 17 件。
- 木桶只够再放 5 个铁锭时，请求存入 12 个，只确认 5 个，玩家背包保留 7 个。另一轮连续回存 12 个铁锭和 3 个金锭只开了一次菜单。
- 按 A、A、B、A 顺序执行时，A 开启两次、B 一次。跨维度缓存隔离和寻路返仓也已完成。

## 版本覆盖

Mojang 正式版清单与 [构建矩阵](../gradle/compatibility.json) 一致。4 份安装包都通过精确版本元数据检查。每个游戏版本单测 286 项，共 2,002 项，无失败、错误或跳过。

| 文件名 | 精确游戏版本 | SHA-256 |
| --- | --- | --- |
| `stashroute-fabric-0.6.14-rc.1+mc26.1.jar` | 26.1、26.1.1、26.1.2 | `79380036adb13ee7f902b53f39d3027b7a66b637fcd705c28b4a4f301ea3d707` |
| `stashroute-fabric-0.6.14-rc.1+mc26.2.jar` | 26.2 | `6d868494df40e94ecf660ba364d27f32654e26aa1009dcc2e4d7d1ef0416d231` |
| `stashroute-fabric-0.6.14-rc.1+mc26.3.jar` | 26.3 | `98e528229d00666a03ac5c904cd634e6fe63ef47afd33d6444cd24be8d6d5637` |
| `stashroute-fabric-0.6.14-rc.1+mc26.4.jar` | 26.4、26.4.1 | `95ef9ee15b52570ca40dcb1b6b83d00a3087c7a26a5505013377459396567c5a` |

### 真实客户端

每个版本都验证低依赖无选装、低依赖带 Mod Menu，以及近期依赖带 Mod Menu 和 JECharacters 4.6.9。补丁版额外验证系列基础依赖。无选装时执行木桶往返，26.4 系列还验证寻路取消和重新到达。近期 Loader 统一为 0.20.1。表中两档依赖按低依赖、近期依赖排列。

| 游戏 | 低依赖 Loader | Fabric API | Mod Menu | Baritone | 有无 JEI 的备货或禁用验证 |
| --- | --- | --- | --- | --- | --- |
| 26.1 | 0.19.3 | 0.145.1+26.1 / 0.155.4+26.1.2 | 18.0.0 / 18.0.2 | 1.18.0 | Quick Shulker 3.1.0-26.1，不装 JEI 或装 JEI 29.37.0.100 均通过 |
| 26.1.1 | 0.19.3 | 0.145.4+26.1.1 / 0.155.4+26.1.2 | 18.0.0 / 18.0.2 | 1.18.0 | Quick Shulker 3.1.0-26.1，不装 JEI 或装 JEI 29.37.0.100 均通过 |
| 26.1.2 | 0.19.3 | 0.145.4+26.1.2 / 0.155.4+26.1.2 | 18.0.0 / 18.0.2 | 1.18.0 | Quick Shulker 3.1.0-26.1，不装 JEI 或装 JEI 29.54.0.123 + MezzConfig 0.7.1 均通过 |
| 26.2 | 0.19.3 | 0.160.0+26.2 / 0.161.1+26.2 | 20.0.0 / 20.0.4 | 1.19.0 | Quick Shulker 3.1.0-26.2，不装 JEI 或装 JEI 30.48.0.244 均通过 |
| 26.3 | 0.19.5 | 0.161.0+26.3 / 0.168.0+26.3 | 21.0.0 / 21.0.2 | 1.20.0 | Quick Shulker 3.1.1-26.3，不装 JEI 或装 JEI 31.24.0.132 + MezzConfig 0.7.1 均通过 |
| 26.4 | 0.20.1 | 0.169.2+26.4 / 0.169.5+26.4.1 | 22.0.0-rc.1 / 22.0.0-rc.2 | 1.21.0 | 缺 Quick Shulker，不装 JEI 或装 JEI 32.5.0.12 + MezzConfig 0.7.4 都验证备货禁用 |
| 26.4.1 | 0.20.1 | 0.169.5+26.4.1 / 0.169.5+26.4.1 | 22.0.0-rc.2 / 22.0.0-rc.2 | 1.21.0 | 缺 Quick Shulker 和可用 JEI 依赖，验证备货禁用 |

共 38 次通过的打包后客户端运行，包含前述 26.2 实例依赖的两组针对性验证。26.4.1 的低依赖无选装和备货禁用检查参数相同，复用同一次通过记录。额外的《方庭球韵》和双进程 TCP 检查单列。

有 Quick Shulker 的 5 个版本都在配方书未解锁时检查橡木台阶。无 JEI 时保留原料并报告无可用配方。有 JEI 且服务器允许时确认回存 5 件。服务器开启限合成时保留 64 根原木，回存 0 件。

### 接口绑定和未测范围

- [选装接口](../scripts/compat-bindings/fixtures.json)在每个游戏版本上各验证前一版和近期版，使用相同成品 JAR，另对 26.1.2 运行一次同 ID 不兼容 Quick Shulker 拒绝检查。合计 15 组通过。Xaero、IPN 和 Quick Shulker 的绑定探测不发包，不代表这些版本的全部玩法都已实测。
- 26.4、26.4.1 未验证便携装拆盒和自动合成。26.4.1 未运行 JEI。未连接玩家的多人服务器，未重放整套客户端模组和服务器插件。
- 26.2 低依赖客户端首次在开箱前退出，原组合重新运行通过。双进程附加检查的启动器曾 3 次在 60 秒退出。保留外层 shell 作为隔离进程的直接父进程后，原隔离和超时约束下完成整轮联机检查。只计完整通过的运行。

## 其余审查发现

下列为代码审查发现，未在本轮改动对应行为，也未逐项实机复现。优先级按对库存判断和玩家误操作的影响排列。

| 优先级 | 触发方式与风险 | 建议 |
| --- | --- | --- |
| 高 | [首次分类](../src/main/java/dev/stashroute/client/StashRouteClient.java#L364)前先 Shift 取物。未分类菜单允许原版预测，若服务器接受预测后没有再发槽位，[已接收的快照](../src/main/java/dev/stashroute/storage/ServerMenuSnapshot.java#L22)仍可能是开箱时的数量。保存分类后会高估可取库存。 | 将未确认的预测点击标为库存待刷新，直到再次收到完整内容。 |
| 中 | 服务器缺少大木桶规则时，[恢复配对](../src/main/java/dev/stashroute/storage/CarpetLargeBarrel.java#L45)依赖已保存的双桶键。批量取消分类会移除这个键，[撤销](../src/main/java/dev/stashroute/client/BatchClassification.java#L150)复核时可能跳过原配对。 | 为该批撤销保留原配对证据，同时复核两半方块。 |
| 中 | [选择空盒](../src/main/java/dev/stashroute/transfer/ProjectionPreparation.java#L341)只取首项。红蓝两种盒子都空，只有蓝色符合回存规则时，若先取红色，已装好的盒子可能滞留背包。 | 在取盒前优先选择有回存去处的种类。 |
| 中 | [拆盒预筛](../src/main/java/dev/stashroute/transfer/PackWorkflow.java#L324)排除缓存满箱。若漏斗刚刚腾出空间，拆盒仍可能跳过唯一可用容器。 | 复用普通存入的满箱末位复核。 |
| 中 | [批量分类快捷键](../src/main/java/dev/stashroute/client/BatchClassificationClient.java#L183)只合并同一 tick 的 F10 按键。系统重复键跨 tick 时，长按可能先取消草稿，再撤销上批更改。 | 用松键后重新按下区分两次操作。 |
| 低 | [备货区域选择](../src/main/java/dev/stashroute/panel/PreparationScreen.java#L207)仅显示区域名。同名区域可选错。 | 加入坐标或范围。 |
| 低 | [Modrinth](modrinth/metadata-0.6.13.json) 和 [CurseForge](curseforge/metadata-0.6.13.json) 的 `testedDependencyPins` 沿用了编译用 JEI。26.1.2 客户端实测用 `J55aCpsE`，26.4.1 没有可测 JEI 组合。 | 发布前从[客户端测试清单](../scripts/qa/jei-fixtures.json)提取实际组合，独立列出编译依赖和缺测项，并按对应 JAR 核对旧条目。 |
