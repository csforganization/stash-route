# CurseForge v0.6.16 上传清单

本次仅在 GitHub 发布。以下材料供后续上传 CurseForge 使用。

- [ ] 在 CurseForge 后台确认项目和已有的版本记录，避免重复提交。
- [ ] 核对 [GitHub v0.6.16](https://github.com/csforganization/stash-route/releases/tag/v0.6.16) 和对应提交的 [All 26.x releases passed](https://github.com/csforganization/stash-route/actions/workflows/compatibility.yml) 结果。
- [ ] 选 Fabric、客户端、Release 和 Java 25。每个 JAR 单独上传，逐项勾选对应游戏版本。26.1 系列共用一份，26.4 系列共用一份。排除候选包、测试包和源码包。

| JAR | Minecraft 正式版 | Fabric Loader | Fabric API 声明下限 | 已验证 Baritone |
| --- | --- | --- | --- | --- |
| `stashroute-fabric-0.6.16+mc26.1.jar` | 26.1、26.1.1、26.1.2 | `>=0.19.3` | `>=0.145.1` | 1.18.0 |
| `stashroute-fabric-0.6.16+mc26.2.jar` | 26.2 | `>=0.19.3` | `>=0.160.0` | 1.19.0 |
| `stashroute-fabric-0.6.16+mc26.3.jar` | 26.3 | `>=0.19.5` | `>=0.161.0` | 1.20.0 |
| `stashroute-fabric-0.6.16+mc26.4.jar` | 26.4、26.4.1 | `>=0.20.1` | `>=0.169.2` | 1.21.0 |

- [ ] 使用[本版英文更新日志](changelog-0.6.16.md)，核对[项目简介](description.md)。标明 Fabric API 和 Baritone Fabric API 为必需依赖。无法关联时保留具体下载链接。26.4 系列使用 [Baritone 1.21.0 社区移植版](https://github.com/MMZaini/baritone/releases/tag/v1.21.0)。
- [ ] 按[安装指南](../install-integrations.md)选择对应版本的 Fabric API。装盒、拆盒和备货支持临时放置。26.4 和 26.4.1 免放置可选装 Quick Shulker 3.1.1-26.4，多人便携功能需要服务器支持。普通工作台配方无需提前解锁，JEI 可选。选装配方查询可用 JEI 32.5.0.18 与 MezzConfig 0.7.6。后两者标为 Beta。保留选装说明和多人服要求，避免关联同名但不兼容的模组。
- [ ] 对照[版本元数据](metadata-0.6.16.json)核验每个文件的 SHA-256、下载地址、依赖和适用版本。发布后重新下载并核验，再回填平台记录 ID。

## SHA-256

- `stashroute-fabric-0.6.16+mc26.1.jar`  `b8903ddbc697eb474cf5ef1ef542c3130fac4ce996f298dd7d3a198754fe9ae5`
- `stashroute-fabric-0.6.16+mc26.2.jar`  `f4226a8f3faa68e1e6b0c9805509ad53da84b05b0ea68c75ef12b658fd308395`
- `stashroute-fabric-0.6.16+mc26.3.jar`  `2f5d83b797dcf0d5debcdf6c3d680486a4a77783845951a894cd5246d8e9b5c1`
- `stashroute-fabric-0.6.16+mc26.4.jar`  `fb49ea5930809ec7be364abb0cffb70ae7ab99892fef6c9d52f13cd120f1df9e`
