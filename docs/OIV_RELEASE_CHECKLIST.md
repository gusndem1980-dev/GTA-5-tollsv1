# OIV Installer — RC1 validation checklist

Status: RC1 accepted for v1.1.0 by the maintainer on 2026-12-28.
Version 1.1.0 (versionCode 2) is prepared for signed publication after final CI.
Application ID and signing configuration remain unchanged. RPF compaction is deferred.

Final RC1 device report: all requested final manual checks passed; no bugs found.
This report covers the Install/Manager UI and guide, install/restore/export,
oldest-permanent/newer-restore sequence, persisted game root/history, and existing
RPF/YTD/audio-tool regression. Individual edge-case test executions and binary
hash comparisons were not separately reported. Android instrumentation tests
are compiled and executed on an API 34 emulator in CI.

## Changes in RC1

- Separate Install OIV and Mod Manager tabs, a bilingual guide, a compact target
  preview (six entries by default; blocked/conflicting entries prioritized),
  an explicit BLOCKED count, and shorter manager controls.
- Read-only target checks reject addition beneath an existing file, file versus
  directory collisions, and simultaneous replacement of a nested archive and
  its contents. Existing staging safeguards remain in place.
- Exclude OIV private journals, original backups, history, and saved game-root
  preference from Android Auto Backup and device-transfer rules; do not
  attempt to migrate recovery state to a different SAF tree. Export original
  ZIPs and retain a separately copied complete original RPF before clearing
  app data, uninstalling, or migrating. No change to permissions, signing,
  fast engine, restore logic, or other tools' backup preferences.
- CI must run JVM tests, compile and run Android instrumentation tests on an
  emulator, build debug and verify signed release APK. Emulator execution does
  not replace device testing.

## Existing device evidence (user-reported)

| Capability | Prior results |
| --- | --- |
| Original-only export, full backup/restore | Passed |
| Fast direct install/restore | 0.88 s / 0.22 s; 1.45 → 1.48 → 1.45 GB |
| Fast nested install/restore | 0.89 s / 0.4 s; in-game changes confirmed |
| Layer A/B | 0.5 s / 1 s install; 0.38 s / 0.11 s restore; 1.45 → 1.49 → 1.45 GB; earlier mod remains after newer restore |
| Target check | Missing ADD allowed, missing REPLACE blocked; conflict warning observed |
| Mod Manager | Details, sizes, dates, history after close, Restore All passed |
| Saved root and permanence | Root remembered, backup deleted, displayed RPF unchanged, mod visible in game |

Rounded file sizes and visual behavior do not prove binary equality.
Prior checks do not substitute for RC1 regression testing.

## RC1 release gates

Use disposable game data and keep complete originals. Do not test intentional
archive corruption, interrupted physical writes or revocation of an active
root on the only working game copy.

- [x] RC1 CI unit tests, instrumentation APK compilation, debug and signed release builds passed ([run 52215886648](https://github.com/gusndem1980-dev/GTA-5-tollsv1/actions/runs/52215886648)). Signing config and permissions unchanged. Final v1.1.0 CI must pass before publishing.
- [ ] Device upgrade from preceding signed development build without
  uninstalling. Existing root, backups/history readable. Install tab,
  Mod Manager tab, long preview expansion, guide, scrolling, dark/light
  and Indonesian/English labels work; no UI clipping.
- [ ] Select OIV, inspect missing REPLACE (blocked), ADD (allowed), existing
  ADD (REPLACE), duplicate/conflicting paths and malformed parent (blocked).
  Check does not change original archive. Install an ADD on a disposable
  RPF and verify its presence/removal with restore.
- [ ] Install/restore one direct and one nested compatible package in Fast
  mode; verify time, exact byte sizes if possible, game content. Test
  full/modified-only mode and safe fallback with suitable test packages.
- [ ] Install A then overlapping B; verify newer wins, warning shown, restore
  B then A in order, independent ZIPs and Restore All; verify game content.
- [ ] On disposable copy, install A then overlapping B; export A and B;
  make oldest A permanent; restore B; verify that the A state remains
  and cannot be automatically restored to vanilla. Newer-first permanence
  must be disabled. Compare file bytes/hashes if available.
- [ ] Restart app, saved game root and history persist; choose another root
  only when active transactions are resolved; inaccessible root prompts
  reselection rather than game writes. Pending backup cleanup stays visible.
- [ ] Regression: RPF editor, YTD editor/converter, radio audio converter,
  backup/export and other existing dashboard tools open and perform a
  representative operation on disposable data.
- [ ] Run Android synthetic instrumentation tests on an emulator/device
  (`bash gradlew connectedDebugAndroidTest` with an authorized test device)
  to verify recovery, unknown archive refusal and exact synthetic bytes.
  Do not claim tested if only assembled. Document any unavailable test.
- [x] Maintainer approved release readiness, version bump, merge and tagged public release after final manual checks. Release notes: [v1.1.0](releases/v1.1.0.md).
- [ ] Verify final v1.1.0 signed build, SHA-256 checksum, tag and public release assets.

## Residual limits

No import of ZIP backups into the installer, arbitrary out-of-order uninstall,
compaction, PC-format conversion, encrypted RPF support, or conflict tracking
for permanent mods. Fast mode can grow RPF temporarily or permanently;
storage growth after permanent additions can justify revisiting compaction.
Restore refuses unrecognized archive states and must retain the recovery
journal. Modified-files restore restores content/flags, not necessarily
original archive layout. Close game and other editors before writes.
