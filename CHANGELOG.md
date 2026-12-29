# Changelog

## 1.2.0 — 2026-12-29

### Added
- 3D Studio expansion for YDR, YFT and YDD preview, model part inspection, camera presets, backgrounds, wireframe, and companion YTD workflow.
- Embedded texture inventory, preview/export/replacement, guarded resolution and mipmap updates, and nested RPF backup/restore support.
- Ped outfit and texture-style selection, optional auto rotation, and viewport-only PNG capture with preview and SAF save.
- RPF browser sorting by name A–Z, largest-to-smallest size, and smallest-to-largest size; folders remain first and search remains available.

### Validation
- Maintainer reports M1–M6.1 device regression and the new RPF sorting UI passed; in-game behavior remained normal.
- CI unit tests, Android instrumentation-test compilation, Debug APK build, and signed Release APK build passed on the release-candidate commit.
- Android instrumentation tests are compiled by CI but are not run on a hosted device; final device checks were performed by the maintainer.
- VersionCode 3; application ID and signing configuration unchanged.

## 1.1.0 — 2026-12-28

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
