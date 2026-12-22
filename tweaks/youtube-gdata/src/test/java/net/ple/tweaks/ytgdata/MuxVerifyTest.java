package net.ple.tweaks.ytgdata;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class MuxVerifyTest {

    @Test
    void fragmentedPlansAreRefused() {
        Mp4Mux.Plan plan = new Mp4Mux.Plan();
        plan.classic = false;
        IOException e = assertThrows(IOException.class, () -> Mp4Mux.verify(plan));
        assertTrue(e.getMessage().contains("fragmented"));
    }

    @Test
    void planWithoutVideoIsRefused() {
        Mp4Mux.Plan plan = new Mp4Mux.Plan();
        plan.classic = true;
        plan.init = new byte[] {0, 0, 0, 8, 'm', 'o', 'o', 'v'};
        plan.pieces.add(new Mp4Mux.Piece(2, "mem:x", 0, 100, 0));
        IOException e = assertThrows(IOException.class, () -> Mp4Mux.verify(plan));
        assertTrue(e.getMessage().contains("no video"), e.getMessage());
    }
}
