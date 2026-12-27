# OIV Installer — experimental first implementation

A new dashboard tool, implemented independently against GTA 5 Tools' existing RPF7 reader/writer.
It does not import StefanT's source, game assets, encryption keys, native hooks, or overlay.

## Workflow
1. Close the game. Choose an OIV (ZIP with root assembly.xml), and select the game root via SAF.
2. Review declared actions. Unsupported actions block installation; missing targets and malformed data fail during staging.
3. Select **Full archive (recommended)** or **Modified files only**. Confirm. The app resolves exact archive paths (case-insensitive, x64 to android fallback only), extracts payloads to controlled temporary files, rebuilds nested archives from inside out, and validates the rebuilt RPF metadata.
4. All top-level archives are backed up and staged before the first write. Original and rebuilt SHA-256 digests and destination URIs are journaled. Existing SafeUriWriter verifies each write and has its own recovery backup.
5. Export original backup to a new ZIP through the system save dialog. In full mode, contains only original top-level RPF archives under `originals/` (OIV-declared paths, which may differ from Android aliases) and `SHA256SUMS.txt`. The original SHA-256 hashes are checked while writing and the complete ZIP is read back and verified. Export does not alter the game or consume the internal backup. The ZIP is for manual recovery; importing it into the installer is not yet supported.
6. Restore is available across app restarts with persistent SAF grants. It refuses to overwrite archives whose hashes do not match known transaction states.

## Backup modes

- Full archive: retains the original top-level RPF(s); restore is byte-identical. Existing backups made by older versions remain compatible.
- Modified files only: extracts original replaced entries (including nested RPF paths), records original flags and SHA-256, and records all newly added files and directories. The installer rehearses the inverse rebuild on staged installed copies, checks original entry contents/flags and restored path sets, and records the SHA-256 of each tested restored RPF. Full originals remain available for rollback until all installation writes succeed and the modified-files journal is committed atomically; only then are they deleted. Interrupted cleanup can leave extra full copies in private storage.
- Restore in modified-files mode stages and verifies every inverse rebuild against the rehearsed hash before writing. A retry recognizes already-restored archives. Any unrecognized current archive hash stops restore; unrelated edits are not overwritten. Original file data/flags and directory structure are restored, not necessarily the original RPF layout/compression/bytes. Updating the rebuild engine may change the rehearsed hash; keep the compatible app and a full manual backup for important archives.
- Modified-files export contains only original extracted files under `originals/<top archive>/<nested archives>/<entry>`, `RESTORE_MANIFEST.json` (including add-only operations) and `SHA256SUMS.txt`. No game URIs or replacement payloads are exported. Import is not implemented. Full-archive ZIP format remains unchanged.
- Modified-files mode saves persistent backup space, not peak staging space. It performs an extra rebuild and verification during install, and a rebuild during restore. It fails before changing any original if the inverse cannot be verified. Prefer full mode for critical archives, unsupported resources, or faster restore.

## Limits / testing
- One active OIV installation backup at a time. Restore before installing a second package. Export the original backups before uninstalling or clearing app data. Private backups remain available for automatic Restore until restored.
- Only add/replace within existing RPF7 NONE/OPEN archives (including nested archives). Add may create an internal file; replace requires an existing target. No entire RPF replacement, new top-level archive, direct loose-file operation, script, XML edit, text edit, delete, or multi-OIV wrapper workflow.
- No automatic conversion of PC assets. Unsupported or encrypted entry targets fail closed. No game-specific overlay.
- Rebuild rather than TOC append: temporary disk usage may exceed multiple times the archive size, and the RPF7 writer's format limits apply. The package/payload staging limit is 4 GiB. Preview shows declared targets, not a validated dry run; validation occurs during staging before original writes.
- If the app terminates during a physical write, restore may refuse an unknown hash to avoid overwriting external changes. Keep the private backup; do not clear app data. A provider without seek/truncate support cannot be written safely.
- JUnit parser tests cover nested paths, case-insensitive payload lookup, unsupported operations, path traversal, DTD, missing files and duplicate destinations. Export tests cover original bytes, checksum manifests, complete ZIP SHA-256, corruption, unsafe paths and duplicate paths. An Android instrumented synthetic RPF test covers nested restore, added directories, deterministic inverse and corrupted backup. Run it on a device/emulator; Android/SAF integration and in-game tests are mandatory before release. Test on disposable copies of game archives, not a live installation.
- An interrupted or failed export may leave an incomplete ZIP in the selected destination; delete it and retry. Internal backups remain intact.
- Future: transaction import, support multiple backups + conflict detection, ZIP containing OIV packages, XML/text operations, performance benchmark of controlled append/TOC journaling.
