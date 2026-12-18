# Fabric 26.4 / 26.4.1 移植 - Checkpoint

## Current Checkpoint

- Current todo: 本地适配验证结束
- Active slice: 收尾
- Completed todos:
- 移植 GUI、Mixin、依赖与 QA；完成同包双版本实测及旧版回归
- Evidence refs:
- 90-evidence.md
- Blocked on: none
- Next step: 正式发布前确认远端工作流并复核选装依赖

## Recent Checkpoint History

## Checkpoint Update

- Current todo: 对同一安装包做选装端点和旧版回归
- Active slice: 客户端与 ABI
- Completed todos:
- 两版无选装环境完成生存取存；核验依赖来源、渲染接口与配方书布局
- Evidence refs:
- STASHROUTE_RELEASE_ROUND_TRIP_PASS: withdrawn=1 deposited=1 (26.4、26.4.1)
- Blocked on: none
- Next step: 运行全部可用组合，核对 SHA、记录未测项并清理

## DriftCheckDraft

- Scope status: 26.4 / 26.4.1 本地 Fabric 适配，不发布。
- Compatibility status: 7 个精确客户端完成回归；两版使用同一 26.4 JAR。区分缺少选装、接口绑定和完整玩法。
- Retirement status: 旧版 GUI 仍由 26.1–26.3 使用；待上游 Baritone 正式支持并复测后替换社区版本。
- New risk signals:
- none
- Advisory decision: continue
