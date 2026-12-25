> [!NOTE]
> This module has been consolidated into **[HyperTweaks](https://github.com/comicchang/hyper-tweaks)** (a single modular HyperOS Xposed APK combining CarWith unlock, Search Plus, and NFC Cycle). Ongoing maintenance continues in `hyper-tweaks`. Do not run both modules simultaneously.

<div align="center">

<img src="docs/assets/icon.svg" width="84" height="84" alt="CarWithAllApps Icon" />

# carwith-all-apps (CarWithAllApps)

**Remove Xiaomi CarWith's cast allowlist so any installed launcher app can be cast to your vehicle head unit.**

[简体中文](README.md) | **English**

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE)
[![Scope: com.miui.carlink](https://img.shields.io/badge/Scope-com.miui.carlink-blue.svg)](docs/ARCHITECTURE.md)
[![Java 11](https://img.shields.io/badge/Java-11-orange.svg)](build.sh)
[![Offline CI](https://img.shields.io/badge/CI-Offline%20Hygiene-brightgreen.svg)](.github/workflows/ci.yml)

[Why This Exists](#why-this-exists) · [3-Step Quickstart](#3-step-quickstart) · [Offline Build](#offline-verification--build)

</div>

---

## Why This Exists

Xiaomi CarWith (`com.miui.carlink`) restricts head-unit casting to a short OEM allowlist. **CarWithAllApps** is a lightweight in-process Vector/Xposed module that removes those restrictions cleanly without APK repackaging or `system_server` hooks.

## Architecture

<p align="center">
  <img src="docs/assets/architecture-overview.svg" alt="CarWithAllApps Architecture" width="100%" />
</p>

## 3-Step Quickstart

1. Install `CarWithAllApps.apk` and enable it in Vector/LSPosed with scope **`com.miui.carlink` only**.
2. Open **CarWithAllApps**:
   - Leave all boxes unchecked (default) to allow **every** launcher app.
   - Or search and check specific apps using the live search bar and filter chips (`All / Allowed / Excluded`). Finance apps and stock-allowed apps are hidden automatically.
3. Force-stop CarWith (or reconnect your vehicle) to apply changes.

## Offline Verification & Build

```bash
make check
mkdir -p .envs/config && cp .env.example .envs/config/build.env
chmod 600 .envs/config/build.env
ALLOW_NEW_KEYSTORE=1 ./build.sh
```

## License & Disclaimer

Licensed under [Apache-2.0](LICENSE); see [NOTICE](NOTICE). Obey local traffic safety laws and only interact with extended apps when parked.
