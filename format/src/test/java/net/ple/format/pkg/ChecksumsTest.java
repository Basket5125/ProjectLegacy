package net.ple.format.pkg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.ple.format.FormatException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ChecksumsTest {

    private static final String A = "a".repeat(64);
    private static final String B = "b".repeat(64);
    private static final String CANONICAL = A + "  classes.dex\n" + B + "  manifest.json\n";

    @Test
    void parsesAndRendersCanonicalForm() throws Exception {
        Checksums c = Checksums.parse(CANONICAL.getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("classes.dex", "manifest.json"), c.paths());
        assertEquals(A, c.sha256("classes.dex"));
        assertArrayEquals(CANONICAL.getBytes(StandardCharsets.UTF_8), c.render());
    }

    @Test
    void ofSortsByPath() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("manifest.json", B);
        m.put("assets/z", A);
        m.put("classes.dex", A);
        assertEquals(List.of("assets/z", "classes.dex", "manifest.json"), Checksums.of(m).paths());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",                                                       // empty
        "BBBB",                                                   // garbage
        "UNSORTED",                                               // paths out of order
        "UPPERHEX",                                               // upper-case digest
        "CRLF",                                                   // CR LF endings
        "NO_TRAILING_LF",
        "ONE_SPACE",
        "THREE_SPACES",
        "DUPLICATE",
        "LISTS_SIGNATURE",
        "BLANK_LINE",
        "BOM",
        "SHORT_DIGEST",
        "TAB",
    })
    void rejectsNonCanonical(String variant) {
        String text;
        switch (variant) {
            case "UNSORTED" -> text = B + "  manifest.json\n" + A + "  classes.dex\n";
            case "UPPERHEX" -> text = A.toUpperCase() + "  classes.dex\n";
            case "CRLF" -> text = CANONICAL.replace("\n", "\r\n");
            case "NO_TRAILING_LF" -> text = CANONICAL.substring(0, CANONICAL.length() - 1);
            case "ONE_SPACE" -> text = A + " classes.dex\n";
            case "THREE_SPACES" -> text = A + "   classes.dex\n";
            case "DUPLICATE" -> text = A + "  classes.dex\n" + A + "  classes.dex\n";
            case "LISTS_SIGNATURE" -> text = A + "  SIGNATURE\n";
            case "BLANK_LINE" -> text = A + "  classes.dex\n\n";
            case "BOM" -> text = "﻿" + CANONICAL;
            case "SHORT_DIGEST" -> text = "abc  classes.dex\n";
            case "TAB" -> text = A + "\tclasses.dex\n";
            default -> text = variant;
        }
        FormatException e = assertThrows(FormatException.class,
                () -> Checksums.parse(text.getBytes(StandardCharsets.UTF_8)));
        assertEquals("checksums-not-canonical", e.code(), e.getMessage());
    }

    @Test
    void rejectsInvalidPathWithItsOwnCode() {
        FormatException e = assertThrows(FormatException.class,
                () -> Checksums.parse((A + "  ../x\n").getBytes(StandardCharsets.UTF_8)));
        assertEquals("invalid-path", e.code());
    }

    @Test
    void rejectsCaseCollision() {
        String text = A + "  A.txt\n" + B + "  a.txt\n";
        FormatException e = assertThrows(FormatException.class,
                () -> Checksums.parse(text.getBytes(StandardCharsets.UTF_8)));
        assertEquals("case-collision", e.code());
    }

    @Test
    void rejectsOversizedFile() {
        byte[] big = new byte[PackageLayout.MAX_CHECKSUMS_BYTES + 1];
        assertEquals("entry-too-large", assertThrows(FormatException.class, () -> Checksums.parse(big)).code());
    }

    @Test
    void ofRejectsBadInput() {
        assertThrows(IllegalArgumentException.class, () -> Checksums.of(Map.of("CHECKSUMS", A)));
        assertThrows(IllegalArgumentException.class, () -> Checksums.of(Map.of("x/../y", A)));
        assertThrows(IllegalArgumentException.class, () -> Checksums.of(Map.of("x", "ABC")));
    }
}
