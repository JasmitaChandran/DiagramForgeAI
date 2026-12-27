package dev.diagramforge.knowledge;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.tika.Tika;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.*;

import javax.xml.stream.*;

final class Extraction {
    static final int LIMIT = 2 * 1024 * 1024;
    private static final int TEXT = 120000;
    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();
    private static final Pattern HEADING =
            Pattern.compile("^#{1,6}\\s+.+|^\\d+(?:\\.\\d+)*[.)]?\\s+\\p{L}.{0,120}$");

    record Section(Integer page, String heading, String text) {}

    static String extension(String name, byte[] bytes) {
        if (name == null
                || !name.matches("[^/\\\\\\p{Cntrl}]{1,190}\\.[a-zA-Z]{2,8}")
                || bytes.length == 0
                || bytes.length > LIMIT) throw new IllegalArgumentException();
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!Set.of("pdf", "docx", "txt", "md", "markdown", "json", "yaml", "yml").contains(ext))
            throw new IllegalArgumentException();
        boolean pdf =
                new String(bytes, 0, Math.min(bytes.length, 5), StandardCharsets.US_ASCII)
                        .equals("%PDF-");
        boolean zip =
                bytes.length > 3
                        && bytes[0] == 'P'
                        && bytes[1] == 'K'
                        && bytes[2] == 3
                        && bytes[3] == 4;
        if (ext.equals("pdf") != pdf || ext.equals("docx") != zip)
            throw new IllegalArgumentException();
        return ext;
    }

    // A short-lived JVM isolates parser memory, stack and CPU time from the HTTP server.
    static List<Section> isolated(String name, byte[] bytes) throws Exception {
        String ext = extension(name, bytes);
        Path input = Files.createTempFile("df-input-", "." + ext);
        Path output = Files.createTempFile("df-output-", ".json");
        try {
            Files.write(input, bytes);
            var cmd =
                    new ArrayList<>(
                            List.of(
                                    System.getProperty("java.home") + "/bin/java",
                                    "-Xmx80m",
                                    "-XX:ActiveProcessorCount=1",
                                    "-XX:+UseSerialGC",
                                    "-Djava.awt.headless=true"));
            String cp = System.getProperty("java.class.path");
            if (cp.endsWith(".jar") && !cp.contains(File.pathSeparator))
                cmd.addAll(List.of("-jar", cp));
            else cmd.addAll(List.of("-cp", cp, KnowledgeApplication.class.getName()));
            cmd.addAll(List.of("--extract", output.toString()));
            // File type is selected by a fixed whitelist, never pass uploaded names as arguments.
            var builder =
                    new ProcessBuilder(cmd)
                            .redirectInput(input.toFile())
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD);
            builder.environment().clear();
            builder.environment().put("INPUT_TYPE", ext);
            Process process = builder.start();
            try {
                if (!process.waitFor(18, TimeUnit.SECONDS)
                        || process.exitValue() != 0
                        || Files.size(output) > 1500000) throw new IOException();
            } finally {
                process.destroyForcibly();
            }
            return List.of(JSON.readValue(Files.readAllBytes(output), Section[].class));
        } finally {
            Files.deleteIfExists(input);
            Files.deleteIfExists(output);
        }
    }

    static void child(String output) {
        try {
            var sections = parse(System.getenv("INPUT_TYPE"), System.in.readNBytes(LIMIT + 1));
            Files.write(Path.of(output), JSON.writeValueAsBytes(sections));
        } catch (Exception invalid) {
            System.exit(1);
        }
    }

    static List<Section> parse(String ext, byte[] bytes) throws Exception {
        extension("file." + ext, bytes);
        String mime = new Tika().detect(bytes);
        List<Section> result = new ArrayList<>();
        switch (ext) {
            case "pdf" -> {
                if (!mime.equals("application/pdf")) throw new IOException();
                try (var pdf = Loader.loadPDF(bytes)) {
                    if (pdf.isEncrypted()
                            || pdf.getNumberOfPages() > 100
                            || pdf.getDocumentCatalog().getOpenAction() != null
                            || pdf.getDocumentCatalog().getNames() != null
                                    && (pdf.getDocumentCatalog().getNames().getJavaScript() != null
                                            || pdf.getDocumentCatalog()
                                                            .getNames()
                                                            .getEmbeddedFiles()
                                                    != null)) throw new IOException();
                    var stripper = new PDFTextStripper();
                    for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                        stripper.setStartPage(page);
                        stripper.setEndPage(page);
                        sections(stripper.getText(pdf), page, false, result);
                    }
                }
            }
            case "docx" -> {
                if (!mime.equals("application/zip")
                        && !mime.contains("officedocument")
                        && !mime.contains("ooxml")) throw new IOException();
                sections(docx(bytes), null, false, result);
            }
            default -> {
                if (bytes.length > TEXT * 4
                        || mime.equals("application/octet-stream")
                        || mime.startsWith("image/")
                        || mime.startsWith("audio/")) throw new IOException();
                String text =
                        StandardCharsets.UTF_8
                                .newDecoder()
                                .decode(ByteBuffer.wrap(bytes))
                                .toString()
                                .replaceFirst("^\uFEFF", "");
                if (text.length() > TEXT
                        || text.codePoints()
                                .anyMatch(
                                        c ->
                                                Character.isISOControl(c)
                                                        && !Character.isWhitespace(c)))
                    throw new IOException();
                if (ext.equals("json")) {
                    var tree = JSON.readTree(text);
                    if (!tree.has("openapi") && !tree.has("swagger")) throw new IOException();
                    // Use offsets into the original string so JSON excerpts retain whitespace and
                    // escaping.
                    try (var parser = JSON.createParser(text)) {
                        parser.nextToken();
                        String key;
                        while ((key = parser.nextName()) != null) {
                            int start =
                                    Math.toIntExact(parser.currentTokenLocation().getCharOffset());
                            parser.nextToken();
                            parser.skipChildren();
                            parser.finishToken();
                            int end = Math.toIntExact(parser.currentLocation().getCharOffset());
                            result.add(new Section(null, key, text.substring(start, end)));
                        }
                    }
                } else {
                    boolean yaml = ext.equals("yaml") || ext.equals("yml");
                    if (yaml) {
                        var options = new LoaderOptions();
                        options.setAllowDuplicateKeys(false);
                        options.setMaxAliasesForCollections(0);
                        options.setNestingDepthLimit(32);
                        options.setCodePointLimit(TEXT);
                        var parser = new Yaml(new SafeConstructor(options));
                        for (var event : parser.parse(new StringReader(text)))
                            if (event instanceof org.yaml.snakeyaml.events.AliasEvent)
                                throw new IOException();
                        Object tree = parser.load(text);
                        if (!(tree instanceof Map<?, ?> root)
                                || Collections.disjoint(
                                        root.keySet(), Set.of("openapi", "swagger", "services")))
                            throw new IOException();
                    }
                    sections(text, null, yaml, result);
                }
            }
        }
        if (result.isEmpty()
                || result.size() > 1000
                || result.stream().mapToInt(s -> s.text.length()).sum() > TEXT
                || result.stream()
                        .anyMatch(
                                s ->
                                        s.text.contains("\u0000")
                                                || s.heading.contains("\u0000")
                                                || s.heading.length() > 200))
            throw new IOException();
        return result;
    }

    private static void sections(String text, Integer page, boolean yaml, List<Section> result) {
        String heading = "";
        var body = new StringBuilder();
        for (String line : text.split("\\R")) {
            String s = line.strip();
            boolean header =
                    yaml
                            ? line.matches(" {0,4}[^#\\s].{0,150}:\\s*")
                            : HEADING.matcher(s).matches() || s.matches("[A-Z][A-Z 0-9_-]{3,90}");
            if (header) {
                if (!body.toString().isBlank())
                    result.add(new Section(page, heading, body.toString().strip()));
                body.setLength(0);
                heading = s.replaceFirst("^#+\\s*", "");
            }
            body.append(line).append('\n');
        }
        if (!body.toString().isBlank())
            result.add(new Section(page, heading, body.toString().strip()));
    }

    private static String docx(byte[] bytes) throws Exception {
        byte[] document = null;
        int total = 0;
        var seen = new HashSet<String>();
        try (var stream = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry e; (e = stream.getNextEntry()) != null; ) {
                String name = e.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (!seen.add(lower)
                        || seen.size() > 256
                        || name.startsWith("/")
                        || name.contains("..")
                        || name.contains("\\")
                        || lower.contains("embeddings/")
                        || lower.endsWith(".bin")
                        || name.indexOf(':') >= 0) throw new IOException();
                byte[] part = stream.readNBytes(2 * LIMIT + 1);
                total += part.length;
                if (part.length > 2 * LIMIT || total > 4 * LIMIT || total > bytes.length * 100L)
                    throw new IOException();
                if (name.equals("word/document.xml")) document = part;
            }
        }
        if (document == null || !seen.contains("[content_types].xml")) throw new IOException();
        var factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var reader = factory.createXMLStreamReader(new ByteArrayInputStream(document));
        var body = new StringBuilder();
        while (reader.hasNext()) {
            int token = reader.next();
            if (token == XMLStreamConstants.DTD || token == XMLStreamConstants.ENTITY_REFERENCE)
                throw new IOException();
            if (token == XMLStreamConstants.START_ELEMENT) {
                switch (reader.getLocalName()) {
                    case "pStyle" -> {
                        for (int i = 0; i < reader.getAttributeCount(); i++)
                            if (reader.getAttributeValue(i).matches("(?i)heading.*|title"))
                                body.append("# ");
                    }
                    case "t" -> body.append(reader.getElementText());
                    case "tab", "br" -> body.append(' ');
                }
            } else if (token == XMLStreamConstants.END_ELEMENT && reader.getLocalName().equals("p"))
                body.append('\n');
            if (body.length() > TEXT) throw new IOException();
        }
        reader.close();
        return body.toString();
    }
}
