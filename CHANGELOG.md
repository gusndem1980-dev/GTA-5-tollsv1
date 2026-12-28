# Changelog

## 1.1.0 — 2026-12-28

Release approved by the maintainer; final build and publication are gated by CI.

### Added
- OIV Installer with direct and nested RPF7 OPEN/NONE ADD/REPLACE operations.
- Full and modified-files backup, Fast Install / Fast Restore, ZIP export, verified recovery.
- Multiple mod layers, target validation/conflict checks, Mod Manager, Restore All, permanent mod option, remembered SAF game root.
- Bilingual guide, separate Install/Manager tabs and compact target preview.

### Safety and validation
- Block unsafe target collisions and unknown recovery states; retain journals for recovery.
- Exclude OIV backups/history and root URI from Android automatic backup/device transfer.
- Keep original app ID and signing configuration; versionCode 2.
- RC1 CI passed, device regression reported passed, instrumentation runtime not independently executed.
- RPF compaction and ZIP import remain deferred; see [release notes](docs/releases/v1.1.0.md) and [installer documentation](docs/OIV_INSTALLER.md).

## 1.0.0
- Initial stable release: nested RPF7 Editor, YTD texture editing/conversion, Radio Studio, backups, verified saving and bilingual UI.
