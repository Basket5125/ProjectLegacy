package net.ple.format.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class VersionRangeTest {

    @ParameterizedTest(name = "{1} in \"{0}\" -> {2}")
    @CsvSource(delimiter = ';', value = {
        ">=1.0.0 <2.0.0      ; 1.0.0          ; true",
        ">=1.0.0 <2.0.0      ; 1.9.99         ; true",
        ">=1.0.0 <2.0.0      ; 2.0.0          ; false",
        ">=1.0.0 <2.0.0      ; 0.9.9          ; false",
        "1.2.3               ; 1.2.3+build    ; true",
        "=1.2.3              ; 1.2.4          ; false",
        ">1.2.3              ; 1.2.3          ; false",
        "<=1.2.3             ; 1.2.3          ; true",
        "*                   ; 0.0.1          ; true",
        "*                   ; 1.0.0-rc.1     ; false",
        "^1.2.3              ; 1.9.0          ; true",
        "^1.2.3              ; 2.0.0          ; false",
        "^1.2.3              ; 1.2.2          ; false",
        "^0.2.3              ; 0.2.9          ; true",
        "^0.2.3              ; 0.3.0          ; false",
        "^0.0.3              ; 0.0.3          ; true",
        "^0.0.3              ; 0.0.4          ; false",
        "~1.2.3              ; 1.2.9          ; true",
        "~1.2.3              ; 1.3.0          ; false",
        "1.0.0 || >=3.0.0    ; 1.0.0          ; true",
        "1.0.0 || >=3.0.0    ; 2.0.0          ; false",
        "1.0.0 || >=3.0.0    ; 3.1.0          ; true",
        // Prerelease rule (npm): only when a comparator in the same set has a prerelease on the same core.
        ">=1.3.0-beta.1 <2.0.0 ; 1.3.0-beta.2 ; true",
        ">=1.3.0-beta.1 <2.0.0 ; 1.3.0-alpha  ; false",
        ">=1.3.0-beta.1 <2.0.0 ; 1.4.0-beta.1 ; false",
        ">=1.0.0 <2.0.0      ; 1.3.0-beta.2   ; false",
        "^1.2.3-beta.2       ; 1.2.3-beta.3   ; true",
        "^1.2.3-beta.2       ; 1.2.3          ; true",
        "^1.2.3-beta.2       ; 1.2.4-beta.1   ; false",
        ">=1.0.0 || >=1.3.0-rc.1 ; 1.3.0-rc.2 ; true",
    })
    void matches(String range, String version, boolean expected) {
        assertEquals(expected, VersionRange.parse(range.trim()).isSatisfiedBy(Version.parse(version.trim())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "||", "1.0.0 ||", "|| 1.0.0", ">=", ">= 1.0.0", "~>1.0.0", "!=1.0.0",
        "1.0", ">=1.0.0 <2", "^", "x"})
    void rejectsInvalid(String text) {
        assertThrows(VersionFormatException.class, () -> VersionRange.parse(text));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {">=1.0.0 <2 ; 10", "~>1.0.0 ; 1", "1.0.0 || !1 ; 9"})
    void reportsErrorPosition(String text, int position) {
        VersionFormatException e = assertThrows(VersionFormatException.class, () -> VersionRange.parse(text.trim()));
        assertEquals(position, e.position());
    }

    @org.junit.jupiter.api.Test
    void keepsOriginalText() {
        assertEquals(">=1.0.0 <2.0.0", VersionRange.parse(">=1.0.0 <2.0.0").toString());
    }
}
