# Architecture — GTA 5 Tools

## Platform and application structure

- Android application built with Kotlin and Jetpack Compose.
- Android SDK compile/target API 37; minimum SDK 24.
- Application ID: com.gusndem.gta5tools.
- Main activity hosts app navigation and feature entry points.
- Dedicated activities host the RPF Editor, Radio Studio and OIV Installer.
- Android Storage Access Framework (SAF) is used for user-selected files and destinations; features should avoid broad storage permissions.

## Main source packages

### com.gusndem.gta5tools
Application entry point, preferences, editor activity and safe URI writing.

### com.gusndem.gta5tools.ui
Compose screens, dialogs, RPF browser/controller, model viewer screens, YTD editor and XML editor. UI state is kept separate from archive parsing and writing.

### com.gusndem.gta5tools.rpfeditor
RPF7 parsing/writing, crypto helpers, YTD/YDD/model parsing, embedded texture inspection and patching, bounded preview input, graphics safety guards, model inspection and file sorting.

### com.gusndem.gta5tools.oiv
OIV package parsing, target scanning, conflict policy, fast/nested install operations, backup/export, restore and mod manager history/policy.

### com.gusndem.gta5tools.radio
Radio Studio UI, audio decoding/encoding, AWC and RPF helpers, station metadata and audio pipeline.

## 3D preview pipeline

1. A loose model or selected RPF entry is resolved into a typed model input.
2. Parser and input guards validate format/version and enforce bounded read/resource limits.
3. Companion/embedded texture resolution is performed within documented search and memory budgets.
4. Model inspection data is normalized before it is passed to the OpenGL ES preview.
5. The GL view renders the model; camera, part selection, wireframe and background are view-only state.
6. Optional auto rotation uses elapsed frame time and is stopped when the preview is not active.
7. PNG capture copies only the GL viewport, previews the bitmap, then saves through SAF. It does not modify source model or RPF bytes.

Embedded texture edits use dedicated validation and backup/restore flows. Unsupported graphics layouts or pointer relationships are rejected; the implementation does not guess relocation or repack unknown RSC7 structures.

## Archive and OIV safety

- RPF parsing and writing are isolated from Compose presentation.
- Nested archive operations preserve explicit entry paths and are subject to writer validation.
- OIV installation validates targets and conflicts before writes, maintains recoverable backup state, and exposes restore/history operations.
- Fast install paths are guarded and retain safe fallback behavior where supported.
- Do not bypass encrypted/protected resource handling or infer that a blocked target is safe to modify.

## Build and release

- Gradle Kotlin DSL; JDK 21 in GitHub Actions.
- CI runs JVM unit tests, compiles Android instrumentation tests, builds Debug APK, and builds a signed Release APK when signing secrets are available.
- Instrumentation compilation is not equivalent to executing instrumentation tests on a device.
- Release workflow is tag-driven for future versions. The tag must match versionName; the workflow verifies the APK checksum before publishing.
- Keep application ID and existing release signing configuration stable for upgrade compatibility.
