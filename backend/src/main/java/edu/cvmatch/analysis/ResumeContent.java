package edu.cvmatch.analysis;

import edu.cvmatch.web.ApiException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Decides what the uploaded resume is by its bytes only. The file name, its
 * extension and the part's Content-Type are ignored: a PDF renamed to .txt is
 * still a PDF.
 *
 * <ol>
 *   <li>0 bytes -> 422 empty_file;</li>
 *   <li>a known binary signature (PDF, ZIP/DOCX/ODT, OLE/DOC, RTF, images, archives, executables),
 *       a NUL byte, invalid UTF-8 or binary control characters -> 415 unsupported_file;</li>
 *   <li>only whitespace (including NBSP and zero-width spaces) -> 422 empty_file;</li>
 *   <li>otherwise the decoded text (a leading UTF-8 BOM is dropped).</li>
 * </ol>
 */
final class ResumeContent {

    private record Signature(String format, int offset, byte[] magic) {
    }

    private static final List<Signature> BINARY_SIGNATURES = List.of(
            sig("PDF", 0, "%PDF-"),
            sig("ZIP/DOCX/ODT", 0, 0x50, 0x4B, 0x03, 0x04),
            sig("ZIP (empty)", 0, 0x50, 0x4B, 0x05, 0x06),
            sig("ZIP (spanned)", 0, 0x50, 0x4B, 0x07, 0x08),
            sig("OLE/DOC/XLS", 0, 0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1),
            sig("RTF", 0, "{\\rtf"),
            sig("PNG", 0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            sig("JPEG", 0, 0xFF, 0xD8, 0xFF),
            sig("GIF", 0, "GIF87a"),
            sig("GIF", 0, "GIF89a"),
            sig("RIFF (WEBP/WAV/AVI)", 0, "RIFF"),
            sig("GZIP", 0, 0x1F, 0x8B),
            sig("7Z", 0, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C),
            sig("RAR", 0, "Rar!"),
            sig("ELF", 0, 0x7F, 0x45, 0x4C, 0x46));

    private ResumeContent() {
    }

    static String extractText(byte[] bytes) {
        if (bytes.length == 0) {
            throw ApiException.emptyFile();
        }
        if (hasBinarySignature(bytes) || containsNul(bytes)) {
            throw ApiException.unsupportedFile();
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw ApiException.unsupportedFile();
        }
        if (!text.isEmpty() && text.charAt(0) == '﻿') {
            text = text.substring(1);
        }
        if (containsBinaryControl(text)) {
            throw ApiException.unsupportedFile();
        }
        if (isBlank(text)) {
            throw ApiException.emptyFile();
        }
        return text;
    }

    /** Blank in the Unicode sense: Java whitespace, space separators (NBSP, U+202F...) and zero-width marks. */
    static boolean isBlank(String text) {
        return text.codePoints().allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp)
                || cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0x2060 || cp == 0xFEFF);
    }

    static boolean containsNul(byte[] bytes) {
        for (byte b : bytes) {
            if (b == 0) {
                return true;
            }
        }
        return false;
    }

    /** C0/C1 controls other than tab, line feed, vertical tab, form feed and carriage return. */
    private static boolean containsBinaryControl(String text) {
        return text.chars().anyMatch(c -> (c < 0x20 && c != '\t' && c != '\n' && c != 0x0B && c != '\f' && c != '\r')
                || c == 0x7F || (c >= 0x80 && c <= 0x9F));
    }

    private static boolean hasBinarySignature(byte[] bytes) {
        for (Signature s : BINARY_SIGNATURES) {
            if (bytes.length >= s.offset() + s.magic().length && regionMatches(bytes, s.offset(), s.magic())) {
                return true;
            }
        }
        return false;
    }

    private static boolean regionMatches(byte[] bytes, int offset, byte[] magic) {
        for (int i = 0; i < magic.length; i++) {
            if (bytes[offset + i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private static Signature sig(String format, int offset, String ascii) {
        return new Signature(format, offset, ascii.getBytes(StandardCharsets.US_ASCII));
    }

    private static Signature sig(String format, int offset, int... values) {
        byte[] magic = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            magic[i] = (byte) values[i];
        }
        return new Signature(format, offset, magic);
    }
}
