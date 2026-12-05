# Curseforge v0.6.11 上传清单

- [ ] 登录后台核对项目和已有文件；未核实前，不把本清单视为平台已发布。
- [ ] 从 [GitHub 正式发布](https://github.com/csforganization/stash-route/releases/tag/v0.6.11)下载下面三个安装包，与[版本元数据](metadata-0.6.11.json)逐一比对 SHA-256。

| JAR 后缀 | 精确游戏版本 | Baritone Fabric API |
| --- | --- | --- |
| `+mc26.1.jar` | 26.1、26.1.1、26.1.2 | 1.18.0 |
| `+mc26.2.jar` | 26.2 | 1.19.0 |
| `+mc26.3.jar` | 26.3 | 1.20.0 |

- [ ] 每个 JAR 建一条版本记录，只选表中游戏版本，标记 Fabric / Release，使用[本版英文更新日志](changelog-0.6.11.md)。26.1 系列只上传一次。不要将同一 JAR 标记为其他游戏版本。
- [ ] 标记 Fabric API 为必需；Baritone Fabric API 是必需的独立客户端依赖，若后台无法关联，应在文件说明中写明对应版本。不要将 JEI、Mod Menu 或 Just Enough Characters 标为必需。
- [ ] 上传后逐一核对可下载文件、游戏版本标签及下载哈希，再记录平台版本或文件 ID。

[完整兼容性 CI](https://github.com/csforganization/stash-route/actions/runs/47484173949)已通过；精确版本的依赖测试针脚见版本元数据，不代表所有第三方模组组合均已验证。
