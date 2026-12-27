package com.gusndem.gta5tools.oiv;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Export verified original archives or original modified entries, never OIV replacement payloads. */
public final class OivBackupExport {
    private OivBackupExport() {}

    public static final class Entry {
        public final String path, hash;
        public final File file;
        public Entry(String path, File file, String hash) {
            this.path = path;
            this.file = file;
            this.hash = hash;
        }
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            result.append(Character.forDigit((b >>> 4) & 15, 16));
            result.append(Character.forDigit(b & 15, 16));
        }
        return result.toString();
    }

    /** Owns and closes output. Returns SHA-256 of complete ZIP for read-back verification. */
    public static String write(OutputStream output, List<Entry> entries, Consumer<String> progress)
            throws IOException {
        return writeZip(output, entries, null, progress);
    }

    /** Modified-files export includes a restore manifest, even for an add-only package. */
    public static String writeModified(OutputStream output, List<Entry> entries, String manifest,
            Consumer<String> progress) throws IOException {
        Objects.requireNonNull(manifest, "Restore manifest");
        return writeZip(output, entries, manifest, progress);
    }

    private static String writeZip(OutputStream output, List<Entry> entries, String manifest,
            Consumer<String> progress) throws IOException {
        MessageDigest zipHash = sha256();
        try (ZipOutputStream zip = new ZipOutputStream(new DigestOutputStream(output, zipHash))) {
            if (manifest == null && entries.isEmpty()) throw new IOException("No original backups");
            Set<String> paths = new HashSet<>();
            for (Entry entry : entries) {
                String normalized = OivPackage.path(entry.path);
                if (!normalized.equals(entry.path) ||
                        (manifest == null && !normalized.toLowerCase(Locale.ROOT).endsWith(".rpf")) ||
                        !paths.add(normalized.toLowerCase(Locale.ROOT)) ||
                        !entry.hash.matches("[0-9a-f]{64}") || !entry.file.isFile())
                    throw new IOException("Invalid backup entry: " + entry.path);
            }
            // Archives usually contain compressed assets; avoid spending CPU on compression.
            zip.setLevel(0);
            byte[] buffer = new byte[512 * 1024];
            StringBuilder sums = new StringBuilder();
            int index = 0;
            for (Entry entry : entries) {
                progress.accept("Exporting " + (++index) + "/" + entries.size() + ": " + entry.path);
                MessageDigest originalHash = sha256();
                String name = "originals/" + entry.path;
                zip.putNextEntry(new ZipEntry(name));
                try (InputStream in = new FileInputStream(entry.file)) {
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        if (n == 0) continue;
                        originalHash.update(buffer, 0, n);
                        zip.write(buffer, 0, n);
                    }
                }
                if (!hex(originalHash.digest()).equals(entry.hash))
                    throw new IOException("Original backup integrity mismatch: " + entry.path);
                zip.closeEntry();
                sums.append(entry.hash).append("  ").append(name).append('\n');
            }
            if (manifest != null) {
                byte[] json = manifest.getBytes(StandardCharsets.UTF_8);
                zip.putNextEntry(new ZipEntry("RESTORE_MANIFEST.json"));
                zip.write(json);
                zip.closeEntry();
                sums.append(hex(sha256().digest(json))).append("  RESTORE_MANIFEST.json\n");
            }
            zip.putNextEntry(new ZipEntry("SHA256SUMS.txt"));
            zip.write(sums.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return hex(zipHash.digest());
    }
}
