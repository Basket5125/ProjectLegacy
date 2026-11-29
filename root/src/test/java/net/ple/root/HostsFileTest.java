package net.ple.root;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HostsFileTest {

    private static final String STOCK = "127.0.0.1\t\t    localhost\n";

    private static Map<String, String> entries(String... hostIp) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < hostIp.length; i += 2) {
            m.put(hostIp[i], hostIp[i + 1]);
        }
        return m;
    }

    @Test
    void appendsBlockExactlyAsSpecified() {
        String out = HostsFile.apply(STOCK, entries("api.pinterest.com", "127.80.0.1"));
        assertEquals(STOCK
                + "# >>> P:Le managed — do not edit\n"
                + "127.80.0.1 api.pinterest.com\n"
                + "# <<< P:Le managed\n", out);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "127.0.0.1 localhost\n", "127.0.0.1 localhost", "a\r\nb\r\n", "a\r\nb",
        "\n\n", "# comment only", "x\n\n\n"})
    void removeRestoresOriginalBytes(String original) {
        String applied = HostsFile.apply(original, entries("a.example.com", "127.80.0.1", "b.example.com", "127.80.0.2"));
        assertTrue(HostsFile.hasManagedBlock(applied));
        assertEquals(original, HostsFile.remove(applied));
    }

    @Test
    void applyIsIdempotentAndReplaces() {
        String once = HostsFile.apply(STOCK, entries("a.example.com", "127.80.0.1"));
        assertEquals(once, HostsFile.apply(once, entries("a.example.com", "127.80.0.1")));
        String replaced = HostsFile.apply(once, entries("b.example.com", "127.80.0.2"));
        assertEquals(entries("b.example.com", "127.80.0.2"), HostsFile.managedEntries(replaced));
        assertEquals(STOCK, HostsFile.remove(replaced));
    }

    @Test
    void keepsCrlfLineEndings() {
        String crlf = "127.0.0.1 localhost\r\n";
        String out = HostsFile.apply(crlf, entries("a.example.com", "127.80.0.1"));
        assertFalse(out.replace("\r\n", "").contains("\n"), "only CRLF line breaks expected: " + out);
    }

    @Test
    void preservesUserLinesAroundBlock() {
        String withBlock = HostsFile.apply("1.2.3.4 a\n", entries("x.example.com", "127.80.0.1"));
        String userEdited = "0.0.0.0 ads\n" + withBlock + "5.6.7.8 later\n";
        assertEquals("0.0.0.0 ads\n1.2.3.4 a\n5.6.7.8 later\n", HostsFile.remove(userEdited));
    }

    @Test
    void repairsHalfWrittenBlock() {
        String broken = STOCK + HostsFile.BEGIN + "\n127.80.0.1 a.example.com\n127.80.0";
        assertEquals(STOCK, HostsFile.remove(broken));
        assertFalse(HostsFile.hasManagedBlock(HostsFile.apply(broken, entries())));
    }

    @Test
    void removesStrayEndMarkerAndDuplicateBlocks() {
        assertEquals(STOCK, HostsFile.remove(STOCK + HostsFile.END + "\n"));
        String twice = HostsFile.apply(STOCK, entries("a.example.com", "127.80.0.1"))
                + HostsFile.BEGIN + "\n127.80.0.9 z.example.com\n" + HostsFile.END + "\n";
        assertEquals(STOCK, HostsFile.remove(twice));
    }

    @Test
    void emptyEntriesRemoveBlock() {
        String once = HostsFile.apply(STOCK, entries("a.example.com", "127.80.0.1"));
        assertEquals(STOCK, HostsFile.apply(once, entries()));
    }

    @Test
    void rejectsInjection() {
        assertThrows(IllegalArgumentException.class,
                () -> HostsFile.apply(STOCK, entries("a.example.com\n1.1.1.1 bank.com", "127.80.0.1")));
        assertThrows(IllegalArgumentException.class, () -> HostsFile.apply(STOCK, entries("a b", "127.80.0.1")));
        assertThrows(IllegalArgumentException.class, () -> HostsFile.apply(STOCK, entries("a#b", "127.80.0.1")));
        assertThrows(IllegalArgumentException.class, () -> HostsFile.apply(STOCK, entries("", "127.80.0.1")));
    }

    @Test
    void parsesManagedEntriesWithAliases() {
        String text = STOCK + HostsFile.BEGIN + "\n127.80.0.1 a.example.com b.example.com\n" + HostsFile.END + "\n";
        assertEquals(entries("a.example.com", "127.80.0.1", "b.example.com", "127.80.0.1"),
                HostsFile.managedEntries(text));
    }
}
