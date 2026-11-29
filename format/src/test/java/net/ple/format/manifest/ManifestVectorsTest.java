package net.ple.format.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import net.ple.format.Issue;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Conformance vectors in {@code src/test/resources/manifests}: shared with {@code ple-cli} and any other
 * implementation of the format. Each {@code invalid/X.json} has {@code X.expected}: sorted lines
 * {@code SEVERITY code path}.
 */
class ManifestVectorsTest {

    static Path dir(String name) throws URISyntaxException {
        return Paths.get(ManifestVectorsTest.class.getResource("/manifests/" + name).toURI());
    }

    static Stream<Arguments> valid() throws Exception {
        return list(dir("valid"));
    }

    static Stream<Arguments> invalid() throws Exception {
        return list(dir("invalid"));
    }

    private static Stream<Arguments> list(Path dir) throws IOException {
        List<Arguments> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.toString().endsWith(".json")).sorted()
                    .forEach(p -> out.add(Arguments.of(p.getFileName().toString(), p)));
        }
        return out.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("valid")
    void validVectorsParseWithoutIssues(String name, Path file) throws IOException {
        ManifestParseResult r = ManifestParser.parse(Files.readAllBytes(file));
        assertEquals(Collections.emptyList(), r.issues(), name);
        assertNotNull(r.manifest(), name);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalid")
    void invalidVectorsReportExactlyTheExpectedIssues(String name, Path file) throws IOException {
        ManifestParseResult r = ManifestParser.parse(Files.readAllBytes(file));
        Path expectedFile = file.resolveSibling(name.replace(".json", ".expected"));
        List<String> expected = new ArrayList<>();
        for (String line : Files.readAllLines(expectedFile, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) {
                expected.add(line.trim());
            }
        }
        List<String> actual = new ArrayList<>();
        boolean anyError = false;
        for (Issue i : r.issues()) {
            actual.add(i.severity() + " " + i.code() + " " + i.path());
            anyError |= i.isError();
        }
        Collections.sort(actual);
        assertEquals(expected, actual, name + " issues: " + r.issues());
        if (anyError) {
            assertNull(r.manifest(), name + ": manifest must be null when there are errors");
        } else {
            assertNotNull(r.manifest(), name + ": warnings alone must not reject the manifest");
        }
        for (Issue i : r.issues()) {
            assertTrue(i.message().length() > 0, "empty message in " + name);
        }
    }
}
