# OIV Installer — RC1 validation checklist

Status: release candidate on `development/oiv-installer`. Not published or merged.
Version and application signing remain unchanged for upgrade testing. Proposed
public version: 1.1.0 after approval. RPF compaction is deferred.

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
- CI must run JVM tests, compile Android instrumentation APK, build debug and
  verify signed release APK. Instrumentation compilation is not execution.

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

- [ ] CI unit tests, instrumentation APK compilation, debug and signed release
  builds succeed. Verify APK signing identity and no new broad permissions.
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
- [ ] User confirms release-ready and approves version bump, merge and
  tagged public release; update release notes with supported OIV scope,
  limitations and tested evidence. Never publish before approval.

## Residual limits

No import of ZIP backups into the installer, arbitrary out-of-order uninstall,
compaction, PC-format conversion, encrypted RPF support, or conflict tracking
for permanent mods. Fast mode can grow RPF temporarily or permanently;
storage growth after permanent additions can justify revisiting compaction.
Restore refuses unrecognized archive states and must retain the recovery
journal. Modified-files restore restores content/flags, not necessarily
original archive layout. Close game and other editors before writes.
