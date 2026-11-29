package net.ple.format.pkg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PathRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"manifest.json", "classes.dex", "assets/a/b/c.txt", "_x", "a-b.c_d", "icon.png", "9.9"})
    void accepts(String path) {
        assertTrue(PathRules.isValid(path), PathRules.problem(path));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/abs", "a//b", "a/", "./a", "a/./b", "../a", "a/..", "a\\b", ".hidden", "-x",
        "a b", "a:b", "a*b", "ąę", "a\u0000b", "assets/.git"})
    void rejects(String path) {
        assertFalse(PathRules.isValid(path), path);
    }

    @Test
    void rejectsTooLong() {
        assertFalse(PathRules.isValid("a".repeat(256)));
        assertTrue(PathRules.isValid("a".repeat(255)));
    }

    @Test
    void findsCaseCollisions() {
        assertArrayEquals(new String[] {"assets/A.png", "assets/a.PNG"},
                PathRules.caseCollision(List.of("assets/A.png", "x", "assets/a.PNG")));
        assertNull(PathRules.caseCollision(List.of("a", "b", "a")));
    }
}
