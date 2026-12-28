# 3D Studio — v1.2.0 development

Branch: `development/3d-studio`, based on released v1.1.0. Version/signing remain unchanged during milestone testing. OIV Installer, radio, texture writing and RPF writing are not changed by M1.

## M1 — model inputs and read-only YDR preview

- The existing YFT and YDD viewers remain accessible. Explicit model type prevents YDR and YDD (both RSC7 version 165) from sharing the wrong root interpretation; YFT uses version 162.
- Open a standalone YDR drawable from the 3D tab or RPF entry actions. Only preview/extract is exposed on a YDR model screen; no embedded texture or mesh writing.
- For RPF YDR, load embedded supported textures and same-directory YTDs with matching model names, including high-detail aliases; arbitrary shared dictionary resolution is deferred.
- Open **one loose YFT/YDD/YDR** plus up to 16 explicitly selected YTDs via the system multi-file picker. Independent read-only preview — no temporary RPF construction and no writes to any selected file, archive, or active OIV journal.
- New preview paths limit combined input data to 64 MiB, declared inflated segments to 96 MiB, retained decoded pixels and geometry each to 48 MiB; oversized individual mips are omitted. These are initial conservative safeguards, not a guarantee against every OOM; preview resolution/format support depends on existing renderer/decoder. Unsupported texture formats may appear untextured. Missing texture count is shown where known.
- Existing RPF vehicle/ped workflows preserve their legacy texture-discovery behavior. No global GPU or archive-engine rewrite.

## Test gates
- CI: JVM tests include input selection, extension/version validation, bounded reads, declared size checks, and a synthetic triangle YDR parse (including invalid index and wrong type). Instrumentation APK compilation is not runtime testing.
- Device: open a known-good YFT and YDD from an RPF; verify previous behavior. Open a YDR embedded-texture prop and a YDR + named YTD from RPF. Open loose YDR alone and loose YFT/YDD with YTD using the picker. Check rotation/zoom, close and switch models repeatedly. Confirm no file length/hash changes in preview. Invalid/multiple model selection should fail without changing active archive state.
- Real-world different shader/vertex layouts may not render perfectly; verify on user-owned compatible model samples. No mesh editing, YDR embedded writes, live texture editing or arbitrary LOD/animation support claimed.

## Roadmap
1. M1 — model inputs/YDR (implementation, pending device verification).
2. M2 — texture resolver and memory/GPU improvements; model statistics.
3. M3 — part selection, wireframe, camera/background.
4. M4 — safe integration with existing YTD editor and preview refresh.
5. M5 — verified embedded YDR texture editing, if feasible.
6. M6 — preview customization and final regression, version bump and release after approval.
