# 聚合仓储 — 简介（MC百科条目用）

百科条目的「简介」是列表页和详情页标题下方那一行文字，和正文（`intro-zh.md`）不是一回事。参考同站条目，一行长度大约 20~80 汉字，短于一行的信息密度最合适。

## A. 主用（64 字）

> 面向 Minecraft 26.2 Fabric 的纯客户端仓库管理：容器分类、区域库存缓存、排队存取，Baritone 带路。

## B. 短版（38 字，列表位窄时用）

> Minecraft 26.2 Fabric 纯客户端仓库管理与自动存取模组。

## C. 长版（81 字，字数上限宽松时用）

> Minecraft 26.2 / Fabric 的纯客户端仓库管理模组：给箱子和潜影盒分类，按区域缓存库存，排队存取并由 Baritone 导航，服务器无需安装。

## 英文对照（CurseForge / Modrinth 已在用，保持三处一致）

> Client-side warehouse catalogue and confirmed container transfers for Minecraft 26.2 Fabric, with Baritone navigation.

## 写简介时守住的三条

1. **先写版本和平台**：`26.2 Fabric` 必须在简介里，用户第一眼看的就是能不能装。
2. **不写"自动开箱"**：模组只做正常交互和真实菜单读取，写成开箱会让人以为是外挂，也容易被审核挑。
3. **不写"全自动整理"**：存取要玩家在面板里排队并确认，说成全自动是夸大。
