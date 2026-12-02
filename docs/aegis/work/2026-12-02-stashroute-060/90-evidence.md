# StashRoute 0.6.0 投影备货 - Evidence


## EvidenceBundleDraft: jvm-060

- Artifact key: jvm-060
- Slice ID: jvm-060
- Type: build-and-test
- Source: docs/acceptance-26.2.md#060-投影备货2026-12-02
- Summary: 最终交付 JAR：离线 build 退出 0，173 tests, 0 failures/errors/skipped；构建内容不含测试代码。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: game-play-060

- Artifact key: game-play-060
- Slice ID: game-play-060
- Type: contained-tcp-client-test
- Source: docs/acceptance-26.2.md
- Summary: 带/不带 IPN、选装模组缺失和旧装拆盒双端玩法标记均已实测；Baritone 退出和 QA GL 启动限制另列，不记整个命令通过。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: jvm-061

- Artifact key: jvm-061
- Slice ID: jvm-061
- Type: build-and-test
- Source: docs/acceptance-26.2.md
- Summary: 离线 build 成功，196 项无失败；JAR 哈希与三份隔离测试副本一致，未引入投影模组依赖。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: gameplay-061

- Artifact key: gameplay-061
- Slice ID: gameplay-061
- Type: contained-tcp-client-test
- Source: docs/acceptance-26.2.md
- Summary: 隔离双端验证原生导入、常驻绑定 HUD 缺额 6→3→3→0、扫描无点击、普通存取有/无 IPN 4/32 击；全部玩法标记在退出 watchdog 之前。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: closeout-062

- Artifact key: final-062
- Slice ID: closeout-062
- Type: build-and-gameplay
- Source: docs/acceptance-26.2.md
- Summary: 213 项 JVM；同哈希三组双端；库存两处角标与备货数量网格实机；整组 3 对 6 次、锁槽和混合零头验证；退出 248 单列。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: closeout-063

- Artifact key: final-063
- Slice ID: closeout-063
- Type: build-and-gameplay
- Source: docs/acceptance-26.2.md
- Summary: 222 项 JVM；同哈希双端有/无 IPN，18/35 格单次访问，8 轮原版配方一击取出，真实数量与余料；退出 248 单列。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: closeout-064

- Artifact key: final-064
- Slice ID: closeout-064
- Type: build-and-gameplay
- Source: docs/acceptance-26.2.md
- Summary: 232 JVM；有无 IPN/Mod Menu 双端同 JAR；18 与 35 格同帧、逐组对照和配置保存；批量合成及余料回存；退出 248 单列。
- Verifier: lead
- Evidence status: evidence-finalized

## EvidenceBundleDraft: closeout-065

- Artifact key: final-065
- Slice ID: closeout-065
- Type: build-and-gameplay
- Source: docs/acceptance-26.2.md
- Summary: 235 JVM；同哈希三组隔离双端；普通取出零头、装拆盒及备货的仓库和便携菜单均确认实际批次；退出 248 单列。
- Verifier: lead
- Evidence status: evidence-finalized
