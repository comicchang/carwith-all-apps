# Contributing

Thank you for helping improve CarWithAllApps!

## Local Verification

```bash
make check
```

To build the APK locally:

```bash
mkdir -p .envs/config && cp .env.example .envs/config/build.env
chmod 600 .envs/config/build.env
# Edit .envs/config/build.env with your local AOSP prebuilts and Android build-tools
ALLOW_NEW_KEYSTORE=1 ./build.sh
```

## Guidelines

- Keep `stubs/` strictly compile-time only (never packaged into `classes.dex`).
- When adapting to a newer `com.miui.carlink` version, document verified obfuscated class/method mappings in `docs/ARCHITECTURE.md`.
- Keep `make check` passing with zero personal paths or binary leaks.
