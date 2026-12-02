# StashRoute — Modrinth 发布清单（0.6.6）

上传需要用你自己的 Modrinth 账号完成。0.6.6 发布准备阶段于 2026-12-03 检查：匿名公开 API 返回 HTTP 404；维护者此前记录项目仍在审核。第 1.2 节后的文件校验值对应本轮 0.6.6 候选产物。

## 0. 现状

- Project ID：`U8I9wFLG`
- 0.5.2 版本 ID：`m1Wg1UVR`（历史记录；0.6.6 上传后才有新 ID，需回填 `metadata.json`）
- 状态：**审核中**（维护者确认）

匿名 API 目前返回 404；此前维护者确认项目仍在审核。等待页面公开后再执行下方发布字段核对。

## 1. 通过审核后核对

### 1.1 确认项目可见

先确认页面能打开：<https://modrinth.com/mod/stashroute>。项目未过审前这段会 404，属预期。

### 1.2 上传 0.6.6

项目页 → **Versions** → **Create version**，然后按下表填写。

| 字段 | 值 |
| --- | --- |
| Version name / number | `StashRoute 0.6.6` / `0.6.6` |
| Channel | Release |
| Loaders / Game versions | 只勾 Fabric / 只勾 26.2 |
| Changelog | `changelog-0.6.6.md` 全文 |
| File | `build/libs/stashroute-0.6.6.jar`（不要传 `-sources.jar`） |
| Dependencies | 必选 `P7dR8mSH`（Fabric API）；可选 `NcUtCpym`、`1bokaNcj`、`EnPUzSTg` |

文件校验：大小 `656549` 字节，SHA-1 `82552ac8e3efb2edaf95e14c86dfe853dabe941e`，SHA-256 `c2796de3c1aaa88309c078a801c4548a991adedbeb9c77f8022f30e80bfb4d85`，`fabric.mod.json` 内版本 `0.6.6`、字节码 Java 25。

### 1.3 上传后自查脚本

把版本号写死成 0.6.6，直接按版本号取，避免依赖旧的版本 ID：

```sh
python3 - <<'PY'
import json, urllib.request
def get(u):
    r = urllib.request.Request(u, headers={'User-Agent': 'stashroute-check/1.0'})
    return json.load(urllib.request.urlopen(r, timeout=20))
p = get('https://api.modrinth.com/v2/project/U8I9wFLG')
vers = get('https://api.modrinth.com/v2/project/U8I9wFLG/version')
v = next(x for x in vers if x['version_number'] == '0.6.6')
print('slug      :', p['slug'])
print('summary   :', p['summary'], f"({len(p['summary'])} chars)")
print('categories:', p['categories'])
print('side      : client=%s server=%s' % (p['client_side'], p['server_side']))
print('license   :', p['license']['id'])
print('version   :', v['version_number'], v['version_type'], v['loaders'], v['game_versions'])
print('deps      :', [(d.get('project_id'), d['dependency_type']) for d in v['dependencies']])
for f in v['files']:
    print('file      :', f['filename'], f['size'])
    print('            sha1  =', f['hashes']['sha1'])
    print('            want  = 82552ac8e3efb2edaf95e14c86dfe853dabe941e (656549 bytes)')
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
| version | `0.6.6`、`release`、`["fabric"]`、`["26.2"]` |
| deps | 必须有 `P7dR8mSH`（Fabric API，required）；可选 `NcUtCpym`、`1bokaNcj`、`EnPUzSTg` |
| file | 只有 `stashroute-0.6.6.jar`，大小与本地一致 |

下载后自行比对 SHA-256：`sha256sum stashroute-0.6.6.jar`，应为 `c2796de3c1aaa88309c078a801c4548a991adedbeb9c77f8022f30e80bfb4d85`。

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

1. 0.6.6 未上传时匿名 API 查询不到版本是预期情况；先确认项目过审并公开，再运行以下脚本。，逐项对照。
2. 用 Modrinth App 或 Prism 装一次：应只拉 `stashroute-0.6.6.jar`；缺 Baritone 时启动报依赖错误是预期行为。
3. 把新版本 ID 回填 `metadata.json` 的 `release.versionId`，`verification.publicApiVisible` 改成 `true`，填上实际核对时间。
4. 与 GitHub Release v0.6.6、CurseForge 的版本号保持一致，以 `gradle.properties` 的 `version` 为准。
