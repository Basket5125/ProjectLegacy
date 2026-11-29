package net.ple.format.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class VersionTest {

    @Test
    void parsesAllParts() {
        Version v = Version.parse("1.20.3-beta.11+exp.sha.5114f85");
        assertEquals(1, v.major());
        assertEquals(20, v.minor());
        assertEquals(3, v.patch());
        assertEquals(List.of("beta", "11"), v.prerelease());
        assertEquals("exp.sha.5114f85", v.build());
        assertEquals("1.20.3-beta.11+exp.sha.5114f85", v.toString());
    }

    @Test
    void ordersPerSemVerSpecExample() {
        // SemVer 2.0.0 §11 example chain.
        List<String> expected = List.of("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
                "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.1", "1.1.0", "2.0.0", "10.0.0");
        List<Version> shuffled = new ArrayList<>();
        for (String s : expected) {
            shuffled.add(Version.parse(s));
        }
        Collections.reverse(shuffled);
        Collections.sort(shuffled);
        List<String> actual = new ArrayList<>();
        for (Version v : shuffled) {
            actual.add(v.toString());
        }
        assertEquals(expected, actual);
    }

    @Test
    void buildMetadataIgnoredForEquality() {
        assertEquals(Version.parse("1.2.3+a"), Version.parse("1.2.3+b"));
        assertEquals(Version.parse("1.2.3+a").hashCode(), Version.parse("1.2.3").hashCode());
    }

    @Test
    void largeNumericIdentifiersCompareNumerically() {
        assertTrue(Version.parse("1.0.0-99999999999").compareTo(Version.parse("1.0.0-100000000000")) < 0);
        assertTrue(Version.parse("999999999999999.0.0").compareTo(Version.parse("2.0.0")) > 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "1.2", "1.2.3.4", "01.2.3", "1.02.3", "1.2.03", "1.2.3-", "1.2.3-01",
        "1.2.3-a..b", "1.2.3+", "1.2.3+a..b", "v1.2.3", " 1.2.3", "1.2.3 ", "1.2.3-ä", "-1.2.3",
        "1234567890123456.0.0"})
    void rejectsInvalid(String text) {
        assertThrows(VersionFormatException.class, () -> Version.parse(text));
    }

    @ParameterizedTest
    @CsvSource({"1.2.x,4", "1.2.3-beta_1,10", "01.0.0,0"})
    void reportsErrorPosition(String text, int position) {
        VersionFormatException e = assertThrows(VersionFormatException.class, () -> Version.parse(text));
        assertEquals(position, e.position());
    }
}
