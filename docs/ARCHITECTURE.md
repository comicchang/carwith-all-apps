# CarWithAllApps 架构与原理说明

## 1. 为什么 CarWith 默认不能投屏所有应用？

小米 CarWith（`com.miui.carlink`）的投屏应用限制全部位于 CarWith 自身进程内，系统侧 `system_server` 并没有按目标 App 包名拦截（唯一硬校验按发起方身份放行 `com.miui.carlink`）：

- **应用白名单管理（`CarThirdAppsMgr` / 混淆名 `d0`）**：通过云控与内置白名单维护可投屏应用列表，并过滤未在白名单内的桌面应用。
- **黑名单与版本限制**：云控可按包名或版本号拉黑部分应用。
- **全屏资格门控**：部分非列表内应用即使投屏，也会受限于 16 个包名的全屏白名单。

## 2. 模块如何工作（零改包、无需 hook system_server）

1. **合成白名单条目**：扫描已安装的桌面应用，按照 CarWith 自身的通用窗口投屏模板（`castType=2, appMode=7, applicationType=other, versionCode=0`）生成合成条目并合并进白名单。
2. **解除云控黑名单与全屏限制**：在应用进程内放行版本黑名单、云控黑名单与全屏资格判断。
3. **跨进程配置与原生快照折叠**：
   - `ConfigActivity` 将总开关与勾选列表写入 `SharedPreferences("config")`，Hook 端经 `XSharedPreferences` 读取。
   - Hook 端通过 `DefaultAllowProvider` 异步上报一份“未注入前的 CarWith 原始白名单”快照，使设置界面可以自动折叠系统原本就允许的应用，只展示真正需要你决定的第三方应用。

## 3. 兼容边界

- 当前 Hook 的混淆类名/方法名已针对 **CarWith `4.0.20-20260923` 与 `4.0.23-20261016`** 核对通过。
- 如果未来 CarWith 大版本升级导致混淆映射变化，部分 Hook 会安全跳过并在 `logcat` 输出 `CarWithAllApps` 日志，不会破坏 CarWith 基础功能，按日志更新对应方法签名即可。
