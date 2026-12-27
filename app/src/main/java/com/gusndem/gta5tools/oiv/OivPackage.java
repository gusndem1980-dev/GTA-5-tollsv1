package com.gusndem.gta5tools.oiv;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.xml.sax.SAXException;

/** Independent, fail-closed parser for the supported OIV archive operations. */
public final class OivPackage {
    private static final long MAX_XML = 1024 * 1024;
    public static final long MAX_PAYLOAD = 4L * 1024 * 1024 * 1024;
    private static final int MAX_OPERATIONS = 10000;

    public static final class Action {
        public final List<String> archives;
        public final String target, source;
        public final boolean add;
        Action(List<String> archives, String target, String source, boolean add) {
            this.archives = Collections.unmodifiableList(new ArrayList<>(archives));
            this.target = target; this.source = source; this.add = add;
        }
        public String destination() { StringBuilder s = new StringBuilder(); for (String a : archives) s.append(a).append(" → "); return s.append(target).toString(); }
    }
    public final String title;
    public final List<Action> actions;
    public final List<String> unsupported;

    private OivPackage(String title, List<Action> actions, List<String> unsupported) {
        this.title = title;
        this.actions = Collections.unmodifiableList(actions);
        this.unsupported = Collections.unmodifiableList(unsupported);
    }

    static String path(String raw) throws IOException {
        String p = raw.trim().replace('\\', '/');
        // OIV manifests sometimes use one leading separator, relative to the archive root.
        if (p.startsWith("/") && !p.startsWith("//")) p = p.substring(1);
        if (p.isEmpty() || p.length() > 2048 || p.indexOf(':') >= 0 || p.indexOf(0) >= 0)
            throw new IOException("Invalid OIV path: " + raw);
        for (String s : p.split("/", -1)) {
            if (s.isEmpty() || s.equals(".") || s.equals("..") || !s.equals(s.trim()))
                throw new IOException("Invalid OIV path: " + raw);
            for (int i = 0; i < s.length(); i++) if (Character.isISOControl(s.charAt(i)))
                throw new IOException("Invalid control character in OIV path");
        }
        return p;
    }

    public static OivPackage read(File file) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            Map<String, ZipEntry> entries = new HashMap<>();
            Enumeration<? extends ZipEntry> all = zip.entries();
            while (all.hasMoreElements()) {
                ZipEntry e = all.nextElement();
                if (e.isDirectory()) continue;
                String name = path(e.getName()).toLowerCase(Locale.ROOT);
                if (entries.put(name, e) != null) throw new IOException("Ambiguous ZIP entry: " + name);
                if (entries.size() > 100000) throw new IOException("Too many ZIP entries");
            }
            ZipEntry xml = entries.get("assembly.xml");
            if (xml == null || xml.getSize() < 0 || xml.getSize() > MAX_XML)
                throw new IOException("Missing or oversized assembly.xml");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = zip.getInputStream(xml)) { copyBounded(input, bytes, MAX_XML); }
            String xmlText = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
            if (xmlText.indexOf(0) >= 0 || xmlText.contains("<!DOCTYPE") || xmlText.contains("<!ENTITY"))
                throw new IOException("DTD/entity declarations are not supported");
            Document doc;
            try {
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setNamespaceAware(false);
                // Android and JVM XML implementations differ; additionally reject DTD before parsing
                // and deny resolution of any external entity.
                try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); }
                catch (Exception ignored) {}
                javax.xml.parsers.DocumentBuilder builder = factory.newDocumentBuilder();
                builder.setEntityResolver((publicId, systemId) -> { throw new SAXException("External entities disabled"); });
                doc = builder.parse(new org.xml.sax.InputSource(new StringReader(xmlText.replaceFirst("^\uFEFF", ""))));
            } catch (Exception e) { throw new IOException("Invalid assembly.xml", e); }
            Element root = doc.getDocumentElement();
            if (!root.getTagName().equalsIgnoreCase("package")) throw new IOException("Expected package root");
            Element metadata = child(root, "metadata");
            Element name = metadata == null ? null : child(metadata, "name");
            String title = name == null ? file.getName() : name.getTextContent().trim();
            Element content = child(root, "content");
            if (content == null) throw new IOException("Missing OIV content");
            List<Action> actions = new ArrayList<>();
            List<String> unsupported = new ArrayList<>();
            walk(content, Collections.emptyList(), entries, actions, unsupported, 0);
            long bytesNeeded = 0;
            Set<String> destinations = new HashSet<>();
            for (Action action : actions) {
                if (!destinations.add(action.destination().toLowerCase(Locale.ROOT)))
                    throw new IOException("Duplicate destination: " + action.destination());
                long size = zip.getEntry(action.source).getSize();
                if (size < 0 || size > MAX_PAYLOAD - bytesNeeded)
                    throw new IOException("OIV payload exceeds 4 GiB staging limit");
                bytesNeeded += size;
            }
            return new OivPackage(title.isEmpty() ? file.getName() : title, actions, unsupported);
        }
    }

    private static Element child(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && ((Element)n).getTagName().equalsIgnoreCase(name)) return (Element)n;
        return null;
    }

    private static void walk(Element parent, List<String> archives, Map<String, ZipEntry> entries,
            List<Action> actions, List<String> unsupported, int depth) throws IOException {
        if (depth > 12) throw new IOException("OIV nested archive limit exceeded");
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            if (actions.size() + unsupported.size() >= MAX_OPERATIONS) throw new IOException("Too many OIV operations");
            Element e = (Element)n;
            String tag = e.getTagName().toLowerCase(Locale.ROOT);
            if (tag.equals("archive")) {
                String target = path(e.getAttribute("path"));
                if (!target.toLowerCase(Locale.ROOT).endsWith(".rpf")) throw new IOException("Invalid archive path: " + target);
                List<String> chain = new ArrayList<>(archives); chain.add(target);
                walk(e, chain, entries, actions, unsupported, depth + 1);
            } else if (tag.equals("add") || tag.equals("replace")) {
                String dest = path(e.getTextContent());
                String ext = dest.substring(dest.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                if (archives.isEmpty() || Arrays.asList("asi","dll","lua","exe","cs","vb","rpf").contains(ext)) {
                    unsupported.add(tag + ": " + dest);
                    continue;
                }
                String src = path(e.getAttribute("source")).toLowerCase(Locale.ROOT);
                ZipEntry plain = entries.get(src), prefixed = entries.get("content/" + src);
                if (plain != null && prefixed != null) throw new IOException("Ambiguous payload: " + src);
                ZipEntry entry = plain == null ? prefixed : plain;
                if (entry == null) throw new IOException("Missing payload: " + src);
                actions.add(new Action(archives, dest, entry.getName(), tag.equals("add")));
            } else {
                unsupported.add(tag + (e.hasAttribute("path") ? ": " + e.getAttribute("path") : ""));
            }
        }
    }

    /** Copy only to a caller-chosen staging file, never to a ZIP-supplied filesystem path. */
    public static void extract(ZipFile zip, Action action, File output) throws IOException {
        ZipEntry entry = zip.getEntry(action.source);
        if (entry == null || entry.getSize() < 0 || entry.getSize() > MAX_PAYLOAD)
            throw new IOException("Invalid payload");
        try (InputStream in = zip.getInputStream(entry); OutputStream out = new FileOutputStream(output)) {
            long size = copyBounded(in, out, entry.getSize());
            if (size != entry.getSize()) throw new IOException("Payload length mismatch");
        }
    }

    public static long copyBounded(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[256 * 1024];
        long size = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (n > limit - size) throw new IOException("Input exceeds staging limit");
            out.write(buffer, 0, n); size += n;
        }
        return size;
    }
}
