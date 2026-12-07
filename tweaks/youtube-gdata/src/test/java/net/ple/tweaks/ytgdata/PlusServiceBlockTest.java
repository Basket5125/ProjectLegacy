package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PlusServiceBlockTest {

    private static final String CLS = "com.google.android.gms.plus.service.PlusService";

    @Test
    void disabledWhenListedUnderDisabledComponents() {
        String out = "      disabledComponents:\n      " + CLS + "\n      enabledComponents:\n";
        assertEquals(PlusServiceBlock.State.DISABLED, PlusServiceBlock.parse(out));
    }

    @Test
    void enabledWhenListedUnderEnabledComponentsOrMissing() {
        assertEquals(PlusServiceBlock.State.ENABLED,
                PlusServiceBlock.parse("      disabledComponents:\n      enabledComponents:\n      " + CLS + "\n"));
        assertEquals(PlusServiceBlock.State.ENABLED, PlusServiceBlock.parse("      disabledComponents:\n"));
        assertEquals(PlusServiceBlock.State.ENABLED, PlusServiceBlock.parse(""));
        assertEquals(PlusServiceBlock.State.UNKNOWN, PlusServiceBlock.parse(null));
    }

    @Test
    void firstUserSectionWins() {
        String out = "disabledComponents:\n" + CLS + "\nenabledComponents:\n" + CLS + "\n";
        assertEquals(PlusServiceBlock.State.DISABLED, PlusServiceBlock.parse(out));
    }

    @Test
    void queryMatchesOnlyExactLines() {
        assertTrue(PlusServiceBlock.QUERY.startsWith("dumpsys package com.google.android.gms | grep -x"));
        assertTrue(PlusServiceBlock.QUERY.contains("' *com\\.google\\.android\\.gms\\.plus\\.service\\.PlusService'"));
        assertTrue(PlusServiceBlock.COMPONENT.endsWith("/" + CLS));
    }
}
