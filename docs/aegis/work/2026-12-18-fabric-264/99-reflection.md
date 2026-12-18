# Fabric 26.4 / 26.4.1 移植 - Reflection

编译通过不能证明 Mixin 在真实客户端能应用；26.4 的配方书窄屏状态需要从组件获取。沿用分版本适配层，保留旧版实现，不改变仓储业务逻辑。仅在附近木桶取货会绕过寻路，因此社区版 Baritone 的回归还需验证远处起步、F8 中止、服务端位置和库存。待上游正式支持后，用相同场景复核再替换社区依赖。

Method Pack output does not grant completion authority.
