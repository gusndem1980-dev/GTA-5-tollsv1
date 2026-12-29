# Project State — GTA 5 Tools

Updated: 2026-12-29
Branch: development/3d-studio
Release candidate: 1.2.0
Application ID: com.gusndem.gta5tools
Version code: 3

## Current status

The 1.2.0 release candidate includes completed 3D Studio milestones M1–M6.1 and the RPF browser sorting update. The maintainer reports device tests passed, including in-game checks, with no known regression.

The RPF browser's former clothing-category filter has been replaced by three file sorting choices:
- Name A–Z.
- File size, largest first.
- File size, smallest first.

Folders remain above files in every mode. Search and folder navigation remain available. Staged replacement and added-file sizes are used for sorting where applicable.

## 3D Studio scope

- Read-only YDR, YFT and YDD preview from supported loose/RPF sources.
- Bounded texture resolution and model information.
- Part selection/isolation, wireframe, camera presets and background choices.
- Safe linked companion YTD editing and preview reload.
- Embedded texture inventory, preview, export and supported replacement.
- Guarded in-place texture resolution/mipmap updates; unsupported layouts are rejected rather than guessed.
- Nested RPF save with persistent backup and restore.
- Ped outfit and texture-style selection.
- Opt-in auto rotation and viewport-only PNG capture through Android's document picker.

## Existing app modules

- RPF Editor and YTD/XML editing.
- OIV Installer and mod manager.
- Radio Studio and audio conversion workflows.
- 3D Studio.

## Validation record

Release-candidate CI on commit 50d1f7655b15f35f8cbc6156143d7b8fa9433c16 completed successfully:
- JVM unit tests.
- Android instrumentation-test compilation.
- Debug APK build and artifact upload.
- Signed Release APK build and artifact upload.

CI compiles Android instrumentation tests; it does not run them on a physical device. The maintainer separately reports the device and in-game regression passed.

The CI artifacts from that commit were built while the app version was still 1.1.0. A fresh 1.2.0 build is required after the version bump in this commit.

## Release gate

1. Verify CI for the 1.2.0 commit.
2. Verify signed APK and SHA-256 artifact.
3. Create the matching v1.2.0 tag to trigger the guarded release workflow.
4. Confirm the published GitHub Release assets.

No release tag is created by this state update.
