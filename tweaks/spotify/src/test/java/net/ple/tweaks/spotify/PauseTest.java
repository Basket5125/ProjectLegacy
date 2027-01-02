package net.ple.tweaks.spotify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PauseTest {
    @Test
    void growsUntilAnAnswerComes() {
        Pause p = new Pause();
        assertEquals(0, p.left(1000));
        assertTrue(p.refused(1000));
        assertEquals(60000, p.left(1000));
        assertEquals(0, p.left(61000));
        assertFalse(p.refused(61000));
        assertEquals(120000, p.left(61000));
        for (int i = 0; i < 10; i++) {
            p.refused(0);
        }
        assertEquals(30 * 60000, p.left(0));
        p.answered();
        assertEquals(0, p.left(0));
        assertTrue(p.refused(0));
    }

    @Test
    void anAgeLimitIsNoRefusal() {
        assertTrue(Pause.isRefusal("LOGIN_REQUIRED", "Sign in to confirm you\u2019re not a bot"));
        assertFalse(Pause.isRefusal("LOGIN_REQUIRED", "Sign in to confirm your age"));
        assertFalse(Pause.isRefusal("UNPLAYABLE", "This video is not available"));
    }
}
