package com.gusndem.gta5tools.oiv;

import org.junit.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import static org.junit.Assert.*;

public class OivBackupExportTest {
    private static String hash(byte[] bytes) throws Exception {
        StringBuilder s = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
            s.append(String.format(Locale.ROOT, "%02x", b & 255));
        return s.toString();
    }

    @Test public void exportsOnlyOriginalsAndChecksum() throws Exception {
        File a = File.createTempFile("original-a-", ".rpf");
        File b = File.createTempFile("original-b-", ".rpf");
        try {
            byte[] first = {55, 70, 80, 82, 1, 2, 3};
            byte[] second = {55, 70, 80, 82, 4, 5, 6};
            Files.write(a.toPath(), first);
            Files.write(b.toPath(), second);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            String zipHash = OivBackupExport.write(output, Arrays.asList(
                    new OivBackupExport.Entry("update/update.rpf", a, hash(first)),
                    new OivBackupExport.Entry("x64/data.rpf", b, hash(second))), message -> {});
            byte[] zipped = output.toByteArray();
            assertEquals(hash(zipped), zipHash);
            Map<String, byte[]> entries = new LinkedHashMap<>();
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipped))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    OivPackage.copyBounded(zip, bytes, 1024 * 1024);
                    entries.put(entry.getName(), bytes.toByteArray());
                }
            }
            assertEquals(3, entries.size());
            assertArrayEquals(first, entries.get("originals/update/update.rpf"));
            assertArrayEquals(second, entries.get("originals/x64/data.rpf"));
            String sums = new String(entries.get("SHA256SUMS.txt"), StandardCharsets.UTF_8);
            assertEquals(hash(first) + "  originals/update/update.rpf\n" +
                    hash(second) + "  originals/x64/data.rpf\n", sums);
            assertArrayEquals(first, Files.readAllBytes(a.toPath()));
            assertArrayEquals(second, Files.readAllBytes(b.toPath()));
        } finally {
            a.delete();
            b.delete();
        }
    }

    @Test public void rejectsCorruptedOriginalAndUnsafePath() throws Exception {
        File original = File.createTempFile("original-", ".rpf");
        try {
            byte[] bytes = {1, 2, 3};
            Files.write(original.toPath(), bytes);
            for (OivBackupExport.Entry entry : Arrays.asList(
                    new OivBackupExport.Entry("data.rpf", original, hash(new byte[]{4})),
                    new OivBackupExport.Entry("../data.rpf", original, hash(bytes)))) {
                try {
                    OivBackupExport.write(new ByteArrayOutputStream(),
                            Collections.singletonList(entry), message -> {});
                    fail("Invalid backup entry accepted");
                } catch (IOException expected) {
                    assertArrayEquals(bytes, Files.readAllBytes(original.toPath()));
                }
            }
        } finally {
            original.delete();
        }
    }

    @Test public void rejectsCaseInsensitiveDuplicatePaths() throws Exception {
        File original = File.createTempFile("original-", ".rpf");
        try {
            byte[] bytes = {1, 2, 3};
            Files.write(original.toPath(), bytes);
            try {
                OivBackupExport.write(new ByteArrayOutputStream(), Arrays.asList(
                        new OivBackupExport.Entry("update.rpf", original, hash(bytes)),
                        new OivBackupExport.Entry("UPDATE.RPF", original, hash(bytes))), message -> {});
                fail("Ambiguous paths accepted");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("Invalid backup entry"));
            }
        } finally {
            original.delete();
        }
    }

    @Test public void modifiedBackupExportsOriginalFileAndRestoreManifest() throws Exception {
        File original = File.createTempFile("original-entry-", ".bin");
        try {
            byte[] bytes = "old file only".getBytes(StandardCharsets.UTF_8);
            Files.write(original.toPath(), bytes);
            String manifest = "{\"mode\":\"modified\",\"delete\":[\"new.txt\"]}";
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            String zipHash = OivBackupExport.writeModified(output,
                    Collections.singletonList(new OivBackupExport.Entry(
                            "update.rpf/inner.rpf/data/original.txt", original, hash(bytes))),
                    manifest, message -> {});
            assertEquals(hash(output.toByteArray()), zipHash);
            Map<String, byte[]> entries = unzip(output.toByteArray());
            assertEquals(3, entries.size());
            assertArrayEquals(bytes, entries.get("originals/update.rpf/inner.rpf/data/original.txt"));
            assertEquals(manifest, new String(entries.get("RESTORE_MANIFEST.json"), StandardCharsets.UTF_8));
            assertTrue(new String(entries.get("SHA256SUMS.txt"), StandardCharsets.UTF_8)
                    .contains(hash(manifest.getBytes(StandardCharsets.UTF_8)) + "  RESTORE_MANIFEST.json"));
        } finally { original.delete(); }
    }

    @Test public void addOnlyBackupHasManifestWithoutOriginalPayloads() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        String manifest = "{\"deletions\":[\"new.txt\"]}";
        OivBackupExport.writeModified(output, Collections.emptyList(), manifest, message -> {});
        Map<String, byte[]> entries = unzip(output.toByteArray());
        assertEquals(2, entries.size());
        assertArrayEquals(manifest.getBytes(StandardCharsets.UTF_8), entries.get("RESTORE_MANIFEST.json"));
        try {
            OivBackupExport.write(new ByteArrayOutputStream(), Collections.emptyList(), message -> {});
            fail("Empty full archive backup accepted");
        } catch (IOException expected) { }
    }

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                OivPackage.copyBounded(zip, bytes, 1024 * 1024);
                entries.put(entry.getName(), bytes.toByteArray());
            }
        }
        return entries;
    }
}
