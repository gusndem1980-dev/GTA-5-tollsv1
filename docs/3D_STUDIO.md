# 3D Studio — v1.2.0 development

Branch: `development/3d-studio`, based on released v1.1.0. Version/signing remain unchanged during milestone testing. OIV Installer, radio, texture writing and RPF writing are not changed by M1.

## M1 — model inputs and read-only YDR preview

- The existing YFT and YDD viewers remain accessible. Explicit model type prevents YDR and YDD (both RSC7 version 165) from sharing the wrong root interpretation; YFT uses version 162.
- Open a standalone YDR drawable from the 3D tab or RPF entry actions. Only preview/extract is exposed on a YDR model screen; no embedded texture or mesh writing.
- For RPF YDR, load embedded supported textures and same-directory YTDs with matching model names, including high-detail aliases; arbitrary shared dictionary resolution is deferred.
- Open **one loose YFT/YDD/YDR** plus up to 16 explicitly selected YTDs via the system multi-file picker. Independent read-only preview — no temporary RPF construction and no writes to any selected file, archive, or active OIV journal.
- New preview paths limit combined input data to 64 MiB, declared inflated segments to 96 MiB, retained decoded pixels and geometry each to 48 MiB; oversized individual mips are omitted. These are initial conservative safeguards, not a guarantee against every OOM; preview resolution/format support depends on existing renderer/decoder. Unsupported texture formats may appear untextured. Missing texture count is shown where known.
- Existing RPF vehicle/ped workflows preserve their legacy texture-discovery behavior. No global GPU or archive-engine rewrite.

## M2 — texture resolution, memory and model information

- M1 device gate: user reports all tests passed; advance to M2.
- YDR from RPF: named companion/embedded textures first. If a shader's diffuse reference remains unresolved, inspect up to 24 additional direct YTD candidates, sorted by name affinity and proximity. Other directories and already-open parent archives are considered only for related names; unrelated dictionaries may be inspected in the model's own directory.
- Match actual texture names case-insensitively and retain only dictionaries that contain a missing supported reference. Stop once all requested names are found or the shared M1 budget is exhausted (64 MiB input, 96 MiB declared valid resources, including named companions and scanned valid dictionaries). Malformed bytes read are also counted toward the fallback read limit. No new recursive nested RPF scan, no full game-root scan, no writes.
- Static YDR preview decodes selected shader textures rather than unrelated textures from shared dictionaries. Vehicle/ped discovery and decode behavior stay unchanged. GL uploads reuse one temporary direct buffer across textures and geometry, and recreated EGL contexts forget stale object names. Texture mipmap/filter behavior is otherwise preserved. Actual RAM/GPU usage and rendering quality need measurement on device.
- Info button displays source, format, initial visible/loaded parts, preview vertices/triangles, detected YTD texture count, decoded textures, fallback scan counts for RPF YDR, missing names (first 30), and geometry/ARGB pixel data sizes. Data sizes are not device heap/VRAM measurements; counts include generated preview geometry and loaded outfit variants.
- Device test: a YDR with a non-matching companion filename in its own directory; a YDR with missing texture; a known embedded/paired YDR; loose models; compare YFT/YDD/livery/outfits with M1. Open/close several models and background/foreground the app. Confirm Info counts and file sizes unchanged. CI adds resolver ordering/early-stop/limit tests and synthetic triangle statistics.

## M3 — viewport inspection (read-only)

- M2 field feedback: user reports a large YFT opened from RPF stutters slightly during loading, but its 3D rendering is normal; other YFTs load normally. No confirmed regression or load-time measurement. User approved continuing without speculative quality reduction.
- Model parts list uses real loaded geometry indices, texture names and optional ped component labels. Tap to highlight; isolate shows just that part. Clear selection restores all visible geometry. When changing an outfit, a no-longer-visible selection is cleared.
- Textured view remains the default. Wireframe is GL_LINES based on the three edges of each valid triangle. Shared edges are not deduplicated, and rear-facing edges may be visible. Line index buffers are created lazily only on demand, with at most 24 MiB of line-index data; larger models can isolate a smaller part. Switching back frees line buffers. Failed GPU allocation returns to textured preview with a notification.
- View menu provides original orbit reset, front/rear/left/right/top camera presets and four backgrounds. Presets reset zoom; top view avoids the singular pole. Vehicle axis labels follow GTA's +Y forward convention. Pinch and drag remain; pointer-up transition resets the drag origin.
- New display settings are session-local, reset on opening another model. They do not modify model bytes, renderer texture decoding rules, archive writing or OIV. No mesh editing or exact game part names in M3.
- Device gate: compare normal rendering with M2; select, highlight, isolate and clear a part; toggle wireframe and return to textured; verify camera presets, backgrounds, reset, pinch-to-drag, repeated reopen and outfit/livery controls. Test a large model and confirm no added initial wireframe allocations. Unit tests cover edge conversion/unsigned indices, invalid triangles, outfit-aware selection, wire memory bounds, camera presets.

## M4 — linked companion YTD editing and safe preview reload

- M3 device gate: user confirms all features operate normally.
- RPF YFT/YDD/YDR may open an external, same-directory, named companion YTD directly from 3D Studio. If multiple named aliases exist, choose the dictionary explicitly. Only unique, unencrypted resource entries qualify. A highlighted part can prefill the search for its base texture name if present in the chosen dictionary; this is not proof that the part actually renders that specific dictionary (shared/embedded/variant textures may differ). Unmatched requests display the full dictionary with a notice.
- Loose model preview and embedded YDR textures remain read-only. Arbitrary shared/parent dictionary editing is not exposed via the linked viewer.
- The old decoded model is released before YTD editing. Retain only the root URI string, nested entry paths, model type/path, companion path and optional texture name. On close, discard confirmation remains mandatory for unsaved changes; successful saves are staged via the existing verified YTD writer. Export to a separate file does not clear the unsaved-to-RPF flag during a linked session.
- Return automatically reopens the model using its exact path and *fresh* current TOC entry, after staging or completed auto-rebuild. Refresh the 3D list too. Block linked saves/return if identity changes, source becomes ambiguous, target/ancestor has pending deletion/rename, or automatic rebuild fails. Wait for running save/rebuild before closing. No new RPF write/rebuild algorithm, permissions, auto-save consent, or OIV change.
- Model camera, inspection and color/livery/outfit selection reset upon reopening, avoiding model retention or stale geometry/texture indices. This is a full refresh, not a live incremental GPU texture update.
- Device gate: save changed texture with auto-rebuild off (preview reflects staged bytes while RPF untouched until manual save); repeat with auto-rebuild accepted at top level and nested RPF; close without save and verify original/last saved texture; export separately and verify discard confirmation; test YDR external companion, multiple aliases, and missing companion. Verify YTD Editor standalone, normal RPF editing and OIV are unchanged. Unit tests verify path identity, fresh entry resolution, alias eligibility, pending-path checks and exact filter matching.

## M5.1 — embedded texture inventory (read-only)

- M4 device gate: maintainer reports all tests passed, all features as expected, no deficiencies found.
- Info → View embedded textures lists texture dictionary metadata for YFT primary drawable, YDR root drawable and all parsed YDD drawables, from loose files and open RPF entries. Counts exclude external YTDs and shader placeholders. Duplicate references to the same texture object/dictionary are counted once; distinct objects with the same name are retained.
- Metadata is collected from already inflated resource segments, with bounded pointer/array/name reads and no texture pixel copies, extra decompression, or changes to texture rendering. Invalid pointers/limits produce an incomplete indicator. Unknown formats or unsupported payload layouts remain visible with status; a valid graphics byte range is not a verified decode or permission to replace.
- YFT additional fragment/child drawables and nonstandard layout are not covered. Preview/export/replace are not part of M5.1. No writes or changes to M4 linked YTD, OIV or RPF engine.
- Maintainer sample (read-only offline inspection): DLC contains two nested archives, 261 YFTs, one YTD, and 12 primary-drawable embedded texture dictionaries in tuning YFT files; these are useful device cases. No sample assets committed.
- Device gate: Info → View embedded textures for a known tuning livery YFT, a vehicle YFT with only external YTD, a YDR and a YDD with embedded textures if available, and loose/model-in-nested-RPF cases. Verify name, dimensions, format, mips, count and zero-state; normal preview and M4 workflow unchanged.

## M5.2 — embedded texture preview and export

- M5.1 YFT device feedback: embedded texture info appears. A livery YFT shows a plane under wireframe/textured mode. Read-only examination confirmed the primary drawable of this sample contains 4 vertices, 6 indices/2 triangles at each of the three populated LODs; this is expected for a livery carrier. Textured color does not establish that the embedded pixel data rendered correctly. YDD/YDR field cases remain to be checked.
- Info → View embedded textures → select texture opens a 2D view of that exact dictionary entry (not a rendered shader, livery override, or external YTD). One on-demand preview up to 1024 pixels on the longest side, checkerboard alpha background, pinch/drag or zoom controls (100–400%). Renderer and 3D livery selection remain unchanged.
- Use original validated graphics slice only: no resource writes, no global model/texture loading changes. Retain at most one already allocated graphics segment of up to 64 MiB while a model is open; larger segments or unsupported mip layouts show metadata only. No retention for models without in-range embedded entries.
- PNG exports full mip0, straight RGBA, through streamed scanlines/block rows and bounded compressed chunks (limit 16,777,216 pixels). DDS streams the header and original mip chain for supported formats including recognized opaque block formats; custom FourCC interoperability depends on the receiving tool. Decode/PNG disabled for unsupported formats. Unknown/invalid entries cannot be exported. SAF CreateDocument writes a separate output; selected archive/loose source URIs are rejected. No edit, save, replace or RPF rebuild in this milestone.
- Unit coverage: exact graphics slice, invalid/out-of-range and absent payload, DDS original chain and equality with existing DDS writer, PNG alpha/row order and DXT partial block edges, unsupported format/size gates. Device cases: open tuning YFT with a 4K DXT5 livery and inspect/zoom 2D; export PNG (4096×4096) and DDS (13 mip levels); reopen and compare; repeat YDR/YDD if samples are available, loose/nested RPF and close/reopen. Confirm archive/model remains unchanged and M4 companion YTD editing still works.

## Test gates
- CI: JVM tests include input selection, extension/version validation, bounded reads, declared size checks, and a synthetic triangle YDR parse (including invalid index and wrong type). Instrumentation APK compilation is not runtime testing.
- Device: open a known-good YFT and YDD from an RPF; verify previous behavior. Open a YDR embedded-texture prop and a YDR + named YTD from RPF. Open loose YDR alone and loose YFT/YDD with YTD using the picker. Check rotation/zoom, close and switch models repeatedly. Confirm no file length/hash changes in preview. Invalid/multiple model selection should fail without changing active archive state.
- Real-world different shader/vertex layouts may not render perfectly; verify on user-owned compatible model samples. No mesh editing, YDR embedded writes, live texture editing or arbitrary LOD/animation support claimed.

## Roadmap
1. M1 — model inputs/YDR (user reports all device tests normal).
2. M2 — bounded shared YTD fallback, preview upload buffer reuse and model information (CI passed; user approved continuation, with large YFT load stutter noted).
3. M3 — part selection, wireframe, camera/background (user reports all features working normally).
4. M4 — safe integration with existing YTD editor and preview refresh (device tests passed).
5. M5 — embedded texture editing in stages: M5.1 inventory for YFT/YDR/YDD; M5.2 preview/export; M5.3 same-layout YFT replace; M5.4 YDR/YDD replace; M5.5 nested RPF save/backup/restore; M5.6 resolution changes only if safely supported.
6. M6 — preview customization and final regression, version bump and release after approval.
