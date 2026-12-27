package com.gusndem.gta5tools.oiv;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

public class OivPackageTest {
    private File fixture(String content) throws Exception {
        File f = File.createTempFile("oiv-test", ".oiv");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(f))) {
            zip.putNextEntry(new ZipEntry("assembly.xml"));
            zip.write(content.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("content/Example.meta"));
            zip.write("TEST".getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
        }
        return f;
    }
    private String manifest(String content) {
        return "<package version=\"2.2\"><metadata><name>Test</name></metadata><content>" +
            content + "</content></package>";
    }
    @Test public void nestedAndCaseInsensitiveSource() throws Exception {
        File f = fixture(manifest("<archive path=\"update\\update.rpf\"><archive path=\"x64/data.rpf\">" +
                "<add source=\"example.meta\">data/test.meta</add></archive></archive>"));
        try {
            OivPackage p = OivPackage.read(f);
            assertEquals("Test", p.title);
            assertEquals(1, p.actions.size());
            assertEquals("update/update.rpf", p.actions.get(0).archives.get(0));
            assertEquals("x64/data.rpf", p.actions.get(0).archives.get(1));
            assertEquals("content/Example.meta", p.actions.get(0).source);
            assertTrue(p.actions.get(0).add);
            File extracted = File.createTempFile("oiv-extracted", ".bin");
            try (ZipFile zip = new ZipFile(f)) {
                OivPackage.extract(zip, p.actions.get(0), extracted);
                assertEquals(4, extracted.length());
            } finally { extracted.delete(); }
        } finally { f.delete(); }
    }
    @Test public void unsupportedIsExplicit() throws Exception {
        File f = fixture(manifest("<archive path=\"a.rpf\"><xml path=\"dlclist.xml\"/>" +
                "<delete>file.meta</delete><add source=\"example.meta\">file.dll</add></archive>"));
        try {
            OivPackage p = OivPackage.read(f);
            assertTrue(p.actions.isEmpty());
            assertEquals(3, p.unsupported.size());
        } finally { f.delete(); }
    }
    private void reject(String xml) throws Exception {
        File f = fixture(xml);
        try {
            try { OivPackage.read(f); fail("Unsafe/invalid package accepted"); }
            catch (IOException expected) { }
        } finally { f.delete(); }
    }
    @Test public void traversalRejected() throws Exception {
        reject(manifest("<archive path=\"../a.rpf\"><add source=\"example.meta\">a.meta</add></archive>"));
    }
    @Test public void dtdRejected() throws Exception {
        reject("<!DOCTYPE package [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>" + manifest(""));
    }
    @Test public void missingPayloadRejected() throws Exception {
        reject(manifest("<archive path=\"a.rpf\"><add source=\"missing.meta\">a.meta</add></archive>"));
    }
    @Test public void duplicateDestinationRejected() throws Exception {
        reject(manifest("<archive path=\"a.rpf\"><add source=\"example.meta\">a.meta</add>" +
                "<replace source=\"example.meta\">A.META</replace></archive>"));
    }
}
