# StashRoute — Modrinth 发布清单（0.5.2）

上传需要用你自己的 Modrinth 账号完成。下面是 2026-12-01 的实际状态。

## 0. 现状

- Project ID：`U8I9wFLG`
- Version ID：`m1Wg1UVR`
- 状态：**审核中**（维护者确认）

审核期间 Modrinth 的公开 API 对未通过的项目一律返回 404，搜索也搜不到，所以现在无法从外部核对任何字段——这不是 ID 写错，也不用重传。

## 1. 通过审核后核对（可直接粘贴）

先确认页面能打开：`https://modrinth.com/mod/<slug>`。然后在本机跑这段，把输出和下表对照：

```sh
python3 - <<'PY'
import json, urllib.request
def get(u):
    r = urllib.request.Request(u, headers={'User-Agent': 'stashroute-check/1.0'})
    return json.load(urllib.request.urlopen(r, timeout=20))
p = get('https://api.modrinth.com/v2/project/U8I9wFLG')
v = get('https://api.modrinth.com/v2/version/m1Wg1UVR')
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
    print('            want  = 6aa71f5db6f6133d8fb9251a2d5a05508a594b8b (387061 bytes)')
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
| version | `0.5.2`、`release`、`["fabric"]`、`["26.2"]` |
| deps | 必须有 `P7dR8mSH`（Fabric API，required）；可选 `NcUtCpym`、`1bokaNcj`、`EnPUzSTg` |
| file | 只有 `stashroute-0.5.2.jar`，大小与本地一致 |

下载后自行比对 SHA-256：`sha256sum stashroute-0.5.2.jar`，应为 `9197f45f050359d303e68e7cea8dee3272cb72f5b1584e145d2c4025f7e4ae44`。

## 2. 上传时各字段该填什么（留作重发/升版参考）

| 字段 | 值 |
| --- | --- |
| Project type | Mod |
| Name / Slug | `StashRoute` / `stashroute` |
| Summary | 见上表（≤256 字符） |
| Description | `description.md`（Modrinth 用标准 Markdown，表格可渲染） |
| Environment | Client **Required**，Server **Unsupported** |
| License | MIT |
| Source / Issues | `https://github.com/csforganization/stash-route` / `/issues` |
| Version name / number | `StashRoute 0.5.2` / `0.5.2` |
| Channel | Release |
| Loaders / Game versions | 只勾 Fabric / 只勾 26.2 |
| Changelog | `changelog-0.5.2.md` 全文 |
| File | `build/libs/stashroute-0.5.2.jar`（不要传 `-sources.jar`） |

## 3. 依赖红线（审核后重点看这两条）

- **Baritone 不能作为依赖绑定**：Modrinth 上没有 Baritone 项目（`/project/baritone` 404）。它是硬依赖，缺了 Fabric 会阻止启动，只能靠简介里的 GitHub 链接。简介这段不能删。
- **Quick Shulker 不能加**：本项目要求 3.1.0（MoRanpcy 的 GitHub 分支），Modrinth 上两个同名项目最高只到 `1.0.2` / `1.4.0-1.20`，加了会误导玩家。
- 允许加的可选依赖只有三个 Xaero 项目，项目 ID 已在 `metadata.json` 里。

## 4. 图库

| 图片 | 建议标题 |
| --- | --- |
| `docs/images/banner-16x9.png` | StashRoute — 26.2 Fabric client-side warehouse（设为 Featured） |
| `docs/images/warehouse-panel.png` | Warehouse panel with stock cache and transfer queue |
| `docs/images/container-markers.png` | Container outlines, HUD and classification rule |
| `docs/images/map-region.png` | Drawing a warehouse region on the Xaero world map |
| `docs/images/batch-classification.png` | Batch classification rule selection |

通过审核后从外部 API 看不到图库内容，只能人工在页面上看一遍标题和顺序。

## 5. 收尾

1. 通过审核后跑第 1 节的脚本，逐项对照。
2. 用 Modrinth App 或 Prism 装一次：应只拉 `stashroute-0.5.2.jar`；缺 Baritone 时启动报依赖错误是预期行为。
3. 把 `metadata.json` 的 `verification.publicApiVisible` 改成 `true`，填上实际核对时间。
4. 与 GitHub Release v0.5.2、CurseForge 的版本号保持一致，以 `gradle.properties` 的 `version` 为准。
