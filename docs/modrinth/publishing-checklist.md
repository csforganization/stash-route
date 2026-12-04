# StashRoute — Modrinth 发布清单（0.6.8）

本清单对应 GitHub 已公开的 `v0.6.8`。公开 JAR 已构建，256 项 JVM 测试及 CTA/选区/备货玩法断言通过；隔离任务关闭仍报 watchdog 248 / launcher 139，Release 说明已披露。匿名 Modrinth 页面显示 “Project not found” 并不能证明后台项目不存在；登录确认 Project ID `U8I9wFLG` 和已有版本后再决定是否上传，勿重复建项目/版本。

**发布处置：** 用户于 2026-12-04 在得知隔离游戏任务的 watchdog 248 / launcher 139 非零退出后指示“可以发布了”。继续发布时必须在版本说明中保留此限制，不能描述为整条 smoke 通过。提交前仍须登录确认现有 Project ID `U8I9wFLG` 与 0.6.7 文件，匿名 “Project not found” 不足以判断项目不存在；不得重复建项目/版本。

## 0. 现状

- Project ID: `U8I9wFLG`
- Existing 0.5.2 version ID: `m1Wg1UVR`（历史记录）
- Current project/version visibility: **login required to verify**; anonymous page showed “Project not found” on 2026-12-04.

Do not create a duplicate project. First confirm the existing Project ID `U8I9wFLG` and whether 0.6.7 already exists in the maintainer dashboard.

## 1. 登录后确认项目可见

登录维护者账号后确认页面和 Project ID `U8I9wFLG`；匿名“Project not found”不足以判断项目是否存在。只有确认可管理既有项目后才继续创建版本。

### 1.2 上传 0.6.8 GitHub Release 资产至 Modrinth（登录确认项目/版本后）

项目页 → **Versions** → **Create version**，然后按下表填写。

| 字段 | 值 |
| --- | --- |
| Version name / number | `StashRoute 0.6.8` / `0.6.8` |
| Channel | Release |
| Loaders / Game versions | 只勾 Fabric / 只勾 26.2 |
| Changelog | `changelog-0.6.8.md` 全文 |
| File | 从 GitHub `v0.6.8` Release 下载的公开 JAR；不要用本地重构建包替代，也不要传 `-sources.jar` |
| Dependencies | 必选 `P7dR8mSH`（Fabric API）；可选 `NcUtCpym`、`1bokaNcj`、`EnPUzSTg`；CTA/Carpet 是可选联动，不设为 StashRoute 必需依赖 |

GitHub v0.6.8 Release JAR 已公开：694149 字节，SHA-256 `5497488b3d4190da0f5d7b071008c86f9dacbc430920f964e822b5152f2d0459`。Modrinth 后台仍待登录核实；此 GitHub 资产非 Modrinth 上传记录。隔离 smoke 玩法断言通过但任务关停非零，说明中须披露且不得称整条 smoke 通过。

### 1.3 发布后核对

确认已在 GitHub Release 公开的 0.6.8 JAR 与 Modrinth 文件哈希一致，再检查 Modrinth 版本、loader、游戏版本和依赖。

```sh
python3 - <<'PY'
import json, urllib.request
def get(u):
    r = urllib.request.Request(u, headers={'User-Agent': 'stashroute-check/1.0'})
    return json.load(urllib.request.urlopen(r, timeout=20))
p = get('https://api.modrinth.com/v2/project/U8I9wFLG')
vers = get('https://api.modrinth.com/v2/project/U8I9wFLG/version')
v = next(x for x in vers if x['version_number'] == '0.6.8')
print('slug      :', p['slug'])
print('summary   :', p['summary'], f"({len(p['summary'])} chars)")
print('categories:', p['categories'])
print('side      : client=%s server=%s' % (p['client_side'], p['server_side']))
print('license   :', p['license']['id'])
print('version   :', v['version_number'], v['version_type'], v['loaders'], v['game_versions'])
print('deps      :', [(d.get('project_id'), d['dependency_type']) for d in v['dependencies']])
for f in v['files']:
    print('file:', f['filename'], 'size:', f['size'], 'hashes:', f['hashes'])
PY
```

期望值：

| 字段 | 期望 |
| --- | --- |
| slug | `stashroute` |
| summary | `Client-side warehouse catalogue and confirmed container transfers for Minecraft 26.2 Fabric, with Baritone navigation.`（118 字符） |
| categories | `storage`、`management`、`utility`（界面限制数量时至少 `storage` + `management`） |
| side | `client=required`、`server=unsupported` |
| license | `mit` |
| version | `0.6.8`、`release`、`["fabric"]`、`["26.2"]` |
| deps | 必须有 `P7dR8mSH`（Fabric API，required）；可选 `NcUtCpym`、`1bokaNcj`、`EnPUzSTg` |
| file | `stashroute-0.6.8.jar`；大小及 SHA 与已验证的 GitHub 0.6.8 资产一致 |

发布后下载 `stashroute-0.6.8.jar` 并与更新后的 SHA-256 对照，再进行启动器安装检查。SHA 字段必须来自已发布的 0.6.8 资产，不得复用 0.6.7 哈希。

## 2. 项目级字段（首版已填，升版通常不动）

| 字段 | 值 |
| --- | --- |
| Project type | Mod |
| Name / Slug | `StashRoute` / `stashroute` |
| Summary | 见上表（≤256 字符） |
| Description | `description.md`（Modrinth 用标准 Markdown，表格可渲染） |
| Environment | Client **Required**，Server **Unsupported** |
| License | MIT |
| Source / Issues | `https://github.com/csforganization/stash-route` / `/issues` |

## 3. 依赖红线（审核后重点看这两条）

- **Baritone 不能作为依赖绑定**：Modrinth 上没有 Baritone 项目（`/project/baritone` 404）。它是硬依赖，缺了 Fabric 会阻止启动，只能靠简介里的 GitHub 链接。简介这段不能删。
- **Quick Shulker 不能加**：本项目要求 3.1.0（MoRanpcy 的 GitHub 分支），Modrinth 上两个同名项目最高只到 `1.0.2` / `1.4.0-1.20`，加了会误导玩家。
- **Just Enough Characters 不加**：0.5.4 起支持可选拼音搜索，但只是 `suggests`，缺了不影响启动，因此不绑依赖。
- 允许加的可选依赖只有三个 Xaero 项目，项目 ID 已在 `metadata.json` 里。

## 4. 图库

| 图片 | 建议标题 |
| --- | --- |
| `docs/images/banner-16x9.png` | StashRoute — 26.2 Fabric client-side warehouse（设为 Featured） |
| `docs/images/warehouse-panel.png` | Warehouse panel with stock cache and transfer queue |
| `docs/images/container-markers.png` | Container outlines, HUD and classification rule |
| `docs/images/map-region.png` | Drawing a warehouse region on the Xaero world map |
| `docs/images/batch-classification.png` | Batch classification rule selection |

继续使用现有横幅（`banner-16x9.png` 为图库用，`banner-3x2.png` 为 MC百科封面，`banner-readme.png` 为 README 头图）。通过审核后从外部 API 看不到图库内容，只能人工在页面上看一遍标题和顺序。

## 5. 收尾

1. 项目与版本公开后，运行第 1.3 节的脚本逐项对照。
2. 用 Modrinth App 或 Prism 安装时，应只拉 `stashroute-0.6.8.jar`；缺 Baritone 时启动报依赖错误是预期行为。
3. 把新版本 ID 回填 `metadata.json` 的 `release.versionId`，`verification.publicApiVisible` 改成 `true`，填上实际核对时间。
4. 与 GitHub Release v0.6.8、CurseForge 的版本号保持一致，以 `gradle.properties` 的 `version` 为准。
