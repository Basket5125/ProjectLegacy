package net.ple.tweaks.hello;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HelloLegacyTweakTest {

    @Test
    void escapesJsonStrings() {
        assertEquals("\"a\\\"b\\\\c\\u000a\\u2028\"", HelloLegacyTweak.jsonString("a\"b\\c\n "));
    }
}
