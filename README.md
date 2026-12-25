> [!NOTE]
> 本项目已合并至统一 HyperOS 轻量增强模块 **[HyperTweaks](https://github.com/comicchang/hyper-tweaks)**（单 APK 集成 CarWith 投屏解锁、全局搜索增强与 NFC 门禁轮询，按需勾选作用域即可独立生效）。后续新功能与维护均在 `hyper-tweaks` 进行，请勿与本旧模块同时启用以免重复 Hook。

<div align="center">

<img src="docs/assets/icon.svg" width="84" height="84" alt="CarWithAllApps Icon" />

# carwith-all-apps（CarWith 投屏解锁）

**解除小米 CarWith 投屏应用白名单，让手机里任意桌面应用都能投屏到车机**

**简体中文** | [English](README.en.md)

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE)
[![Scope: com.miui.carlink](https://img.shields.io/badge/Scope-com.miui.carlink-blue.svg)](docs/ARCHITECTURE.md)
[![Java 11](https://img.shields.io/badge/Java-11-orange.svg)](build.sh)
[![Offline CI](https://img.shields.io/badge/CI-Offline%20Hygiene-brightgreen.svg)](.github/workflows/ci.yml)

[解决什么问题](#解决什么问题) · [三步上手](#三步上手) · [功能亮点](#功能亮点) · [常见问题](#常见问题-faq) · [离线构建](#离线验证与构建)

</div>

---

## 解决什么问题

小米 CarWith 默认只允许白名单里有限的几个 App 投屏到车机，很多常用的导航、播客、办公或工具 App 根本找不到入口。

**CarWithAllApps** 是一个只作用于 CarWith 进程（`com.miui.carlink`）的轻量级 Vector / Xposed 模块：

- **不用修改原厂安装包、不用 hook `system_server`**，卸载或关闭开关立即恢复原状。
- **自带直观深色配置界面**：默认全部放行，也可以按应用精确勾选，自动隐藏银行金融 App 和系统原本就允许的应用，列表清清爽爽。

## 工作原理

<p align="center">
  <img src="docs/assets/architecture-overview.svg" alt="CarWithAllApps 架构图" width="100%" />
</p>

更详细的 10 处 Hook 点与版本映射见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

## 三步上手

1. **安装并激活模块**：安装 `CarWithAllApps.apk`，在 Vector 或 LSPosed 管理器里启用「CarWithAllApps」，作用域**只勾选 CarWith（`com.miui.carlink`）**。
2. **按需选择要投屏的应用**：打开桌面图标「CarWithAllApps」：
   - **默认状态（全部不勾）**：放开手机上所有桌面应用，都可以投屏到车机。
   - **只想放行少数几个应用**：直接用顶部搜索框（支持应用名和包名）或「全部 / 已允许 / 已排除」标签筛选，点一下整行打勾即可。
   - **临时停用**：关掉顶部的总开关，马上回落到 CarWith 官方原始白名单。
3. **重启 CarWith 生效**：每次修改配置后，在系统设置里强行停止 CarWith（或断开车机重新连接）即可生效。

## 功能亮点

- **零配置开箱即用**：总开关默认开启、列表不勾选即代表全部放行。
- **自动过滤干扰项**：自动隐藏金融/银行类敏感应用；模块激活运行一次后会自动上报 CarWith 原始白名单快照，把系统本来就支持的应用折叠掉。
- **搜索与分组筛选**：内置实时搜索栏与「全部 / 已允许 / 已排除」胶囊标签，每个应用带真实桌面图标，应用再多也能一秒找到。
- **签名防误覆盖保护**：`build.sh` 默认拒绝静默重新生成密钥，防止二次编译后无法覆盖安装。

## 常见问题 FAQ

**为什么勾完应用后车机上还没立刻显示？**
CarWith 只在启动初始化白名单时读取配置，改完设置后需要强行停止 CarWith（或重新连接车机）才会重新加载。

**支持哪些 CarWith 版本？**
已在 CarWith `4.0.20-20260923` 与 `4.0.23-20261016` 核对并验证。如果未来 CarWith 大版本升级导致混淆名变动，未命中的 Hook 会安全跳过并在 `logcat` 中记录 `CarWithAllApps` 日志，不会导致闪退。

**行车时安全吗？**
请严格遵守当地交通法规，仅在驻车或安全合规场景下在车机屏幕使用扩展应用。

## 目录结构

| 路径 | 用途 |
|---|---|
| `src/com/ooxxcc/carwithallapps/MainHook.java` | 核心 Hook（合成白名单条目、解除云控黑名单与全屏限制） |
| `src/com/ooxxcc/carwithallapps/ConfigActivity.java` | 深色卡片配置界面（总开关、搜索、筛选、应用图标列表） |
| `src/com/ooxxcc/carwithallapps/DefaultAllowProvider.java` | 原始白名单快照接收器（用于界面自动折叠原生已允许应用） |
| `stubs/` | 仅编译期使用的 Xposed API 桩（不会打进 APK） |
| `build.sh` & `inject_dex.py` | 纯命令行可复现构建链 |
| `tests/test_repo_hygiene.py` | 脱敏、二进制白名单与 `inject_dex.py` 自动化门禁 |

## 离线验证与构建

```bash
# 1. 运行离线卫生、脱敏与单元测试
make check

# 2. 本地编译 APK（需配置 AOSP prebuilts 与 Android build-tools）
mkdir -p .envs/config && cp .env.example .envs/config/build.env
chmod 600 .envs/config/build.env
ALLOW_NEW_KEYSTORE=1 ./build.sh
```

## 开源协议与免责声明

本项目采用 [Apache-2.0](LICENSE) 开源协议，详见 [NOTICE](NOTICE)。不分发任何厂商专有 APK、签名私钥或用户数据；请仅在安全合法前提下使用车机投屏功能。
