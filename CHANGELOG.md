# Changelog

## [2.0.0] - 2026-12-11
### Added
- Standalone open-source repository packaging with bilingual plain-language `README.md` / `README.en.md`, SVG architecture overview, `Makefile`, offline CI, and hygiene tests.
- Redesigned dark rounded-card UI in `ConfigActivity` with status pill, 3-step onboarding card, live search bar, `全部 / 已允许 / 已排除` filter chips, and real app icons.

## [1.1.0] - 2026-11-02
### Added
- `DefaultAllowProvider` snapshot reporter to hide stock-allowed apps from the checklist and filter banking/finance apps automatically.
- Keystore regeneration protection (`ALLOW_NEW_KEYSTORE=1`) in `build.sh`.

## [1.0.0] - 2026-10-24
### Added
- Initial 10-hook Vector/Xposed module lifting `com.miui.carlink` (4.0.20 / 4.0.23) cast whitelist, blacklists, and fullscreen gate.
