# OIV Installer — experimental first implementation

A new dashboard tool, implemented independently against GTA 5 Tools' existing RPF7 reader/writer.
It does not import StefanT's source, game assets, encryption keys, native hooks, or overlay.

## Workflow
1. Close the game. Choose an OIV (ZIP with root assembly.xml), and select the game root via SAF.
2. Review declared actions. Unsupported actions block installation; missing targets and malformed data fail during staging.
3. Confirm. The app resolves exact archive paths (case-insensitive, x64 to android fallback only), extracts payloads to controlled temporary files, rebuilds nested archives from inside out, and validates the rebuilt RPF metadata.
4. All top-level archives are backed up and staged before the first write. Original and rebuilt SHA-256 digests and destination URIs are journaled. Existing SafeUriWriter verifies each write and has its own recovery backup.
5. Export original backup to a new ZIP through the system save dialog. Contains only the original top-level RPF archives under `originals/` (OIV-declared paths, which may differ from Android aliases) and `SHA256SUMS.txt`. The original SHA-256 hashes are checked while writing and the complete ZIP is read back and verified. Export does not alter the game or consume the internal backup. The ZIP is for manual recovery; importing it into the installer is not yet supported.
6. Restore is available across app restarts with persistent SAF grants. It refuses to overwrite archives whose hashes differ from both the installed and original files.

## Limits / testing
- One active OIV installation backup at a time. Restore before installing a second package. Export the original backups before uninstalling or clearing app data. Private backups remain available for automatic Restore until restored.
- Only add/replace within existing RPF7 NONE/OPEN archives (including nested archives). Add may create an internal file; replace requires an existing target. No entire RPF replacement, new top-level archive, direct loose-file operation, script, XML edit, text edit, delete, or multi-OIV wrapper workflow.
- No automatic conversion of PC assets. Unsupported or encrypted entry targets fail closed. No game-specific overlay.
- Rebuild rather than TOC append: temporary disk usage may exceed multiple times the archive size, and the RPF7 writer's format limits apply. The package/payload staging limit is 4 GiB. Preview shows declared targets, not a validated dry run; validation occurs during staging before original writes.
- If the app terminates during a physical write, restore may refuse an unknown hash to avoid overwriting external changes. Keep the private backup; do not clear app data. A provider without seek/truncate support cannot be written safely.
- JUnit parser tests cover nested paths, case-insensitive payload lookup, unsupported operations, path traversal, DTD, missing files and duplicate destinations. Export tests cover original bytes, checksum manifests, complete ZIP SHA-256, corruption, unsafe paths and duplicate paths. Android/SAF integration and in-game tests are mandatory before release. Test on disposable copies of game archives, not a live installation.
- An interrupted or failed export may leave an incomplete ZIP in the selected destination; delete it and retry. Internal backups remain intact.
- Future: transaction import, support multiple backups + conflict detection, ZIP containing OIV packages, XML/text operations, performance benchmark of controlled append/TOC journaling.
