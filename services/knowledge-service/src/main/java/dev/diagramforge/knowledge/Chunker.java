package dev.diagramforge.knowledge;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;

@Component
class Chunker {
    // At most one WordPiece per normalized character. Leave room for BERT special tokens.
    static final int WINDOW = 256;
    static final int LENGTH = WINDOW - 32;
    private final int overlap;
    private static final Pattern INJECTION =
            Pattern.compile(
                    "(?is)ignore\\s+(all\\s+)?(previous|prior|above|system|earlier)|disregard.{0,32}instructions"
                        + "|(system|developer|assistant)\\s*:|<\\|.{0,120}\\|>|reveal.{0,50}(prompt|secret|key)|override.{0,30}instructions");

    Chunker(@Value("${CHUNK_OVERLAP:32}") int overlap) {
        if (overlap < 0 || overlap > LENGTH / 3)
            throw new IllegalArgumentException("Invalid overlap");
        this.overlap = overlap;
    }

    static String hash(byte[] raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    record Chunk(
            UUID id, Integer page, String section, String body, String hash, boolean suspect) {}

    List<Chunk> split(UUID document, List<Extraction.Section> sections) {
        List<Chunk> chunks = new ArrayList<>();
        for (var section : sections) {
            String text = section.text();
            boolean suspect =
                    INJECTION
                            .matcher(
                                    java.text.Normalizer.normalize(
                                                    section.heading() + "\n" + text,
                                                    java.text.Normalizer.Form.NFKC)
                                            .replaceAll("\\p{Cf}", ""))
                            .find();
            int start = 0;
            while (start < text.length()) {
                int end = Math.min(start + LENGTH, text.length());
                if (end < text.length()) {
                    for (String boundary : List.of("\n\n", "\n", ". ", "; ", " ")) {
                        int index = text.lastIndexOf(boundary, end - boundary.length());
                        if (index > start + LENGTH / 2) {
                            end = index + boundary.length();
                            break;
                        }
                    }
                    if (Character.isLowSurrogate(text.charAt(end))) end--;
                }
                String body = text.substring(start, end).strip();
                if (!body.isEmpty()) {
                    String hash = hash(body.getBytes(StandardCharsets.UTF_8));
                    UUID id =
                            UUID.nameUUIDFromBytes(
                                    (document + ":" + chunks.size() + ":" + hash)
                                            .getBytes(StandardCharsets.UTF_8));
                    chunks.add(
                            new Chunk(id, section.page(), section.heading(), body, hash, suspect));
                    if (chunks.size() > 800) throw new IllegalArgumentException("Chunk limit");
                }
                if (end == text.length()) break;
                start = end - overlap;
                if (Character.isLowSurrogate(text.charAt(start))) start++;
            }
        }
        if (chunks.isEmpty()) throw new IllegalArgumentException("No text");
        return chunks;
    }
}
