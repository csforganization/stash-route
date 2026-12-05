# StashRoute 0.6.12 发布 - Checkpoint

## Current Checkpoint

- Current todo: 完成
- Active slice: 发布收尾完成
- Completed todos:
- 构建与本地 26.2 实测、三条构建线五个精确正式版远端兼容门禁、GitHub 发布与公开下载 SHA 校验均完成
- Evidence refs:
- https://github.com/csforganization/stash-route/actions/runs/47494636440
- https://github.com/csforganization/stash-route/releases/tag/v0.6.12
- Blocked on: none
- Next step: 无；社区平台暂不上传

## Recent Checkpoint History

## Checkpoint Update

- Current todo: 等待 GitHub 全版本兼容门禁
- Active slice: 等待 130d0eee7ee9f270157dc9c727cba8508c14a7fe 的远端门禁
- Completed todos:
- 确认 GitHub 唯一公开渠道；三份 JAR、社区资料、26.2 双客户端两组通过；已清理隔离目录
- Evidence refs:
- https://github.com/csforganization/stash-route/actions/runs/47494636440
- 后台监听任务 bash-5d58a04779644184
- Blocked on: none
- Next step: 门禁通过后下载三份 CI 产物，与本地和平台 metadata 逐个核对；创建并核对 GitHub 草稿才公开
## Checkpoint Update

- Current todo: 验证冻结提交的 GitHub 全版本 CI
- Active slice: 远端兼容门禁；门禁前不公开
- Completed todos:
- 三份 0.6.12 JAR、社区材料及本地 26.2 两组真实玩法通过
- Evidence refs:
- docs/modrinth/metadata-0.6.12.json
- 26.2 双客户端台账：大木桶扫 2/2 槽位无点击；缺料已知 0 次开箱、过期 2 次，均有服务端通过证据；游戏进程/Gradle 为 0，外层 gamescope 139
- Blocked on: none
- Next step: 推送当前发布提交触发 CI；核对该 SHA 的 aggregate 与 CI 成品后才能发布
