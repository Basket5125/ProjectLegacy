package net.ple.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ListLogsUpdateTest {

    @Test
    void comparesVersions() {
        assertTrue(SelfUpdate.compare("0.1.5", "0.1.4") > 0);
        assertTrue(SelfUpdate.compare("0.1.10", "0.1.9") > 0);
        assertEquals(0, SelfUpdate.compare("0.2", "0.2.0"));
        assertTrue(SelfUpdate.compare("0.1.4", "0.1.4-dev") > 0);
        assertTrue(SelfUpdate.compare("0.1.3", "0.1.4") < 0);
    }

    @Test
    void readsTheLatestRelease() {
        SelfUpdate.Release r = SelfUpdate.parse("{\"tag_name\":\"v0.1.5\",\"assets\":["
                + "{\"browser_download_url\":\"https://x/PLE-0.1.5.apk\"},"
                + "{\"browser_download_url\":\"https://x/ple-cli-0.1.5.zip\"},"
                + "{\"browser_download_url\":\"https://x/SHA256SUMS.txt\"}]}");
        assertEquals("0.1.5", r.version);
        assertEquals("https://x/ple-cli-0.1.5.zip", r.zip);
        assertEquals("https://x/SHA256SUMS.txt", r.sums);
        assertNull(SelfUpdate.parse("{\"message\":\"Not Found\"}"));
    }

    @Test
    void formatsAndFiltersLogLines() throws Exception {
        LogsCommand.Formatter f = new LogsCommand.Formatter(false);
        String line = "17:20:09.743 W/PLe     (27440): [net.ple.youtube-gdata] InnertubeEndpoint: Dropped 1 entry";
        String shown = f.format(line, null, 0);
        assertTrue(shown.startsWith("17:20:09.743 W youtube-gdata"), shown);
        assertTrue(shown.endsWith("InnertubeEndpoint: Dropped 1 entry"), shown);
        assertEquals(shown, f.format(line, "youtube", 0));
        assertNull(f.format(line, "whatsapp", 0));
        assertNull(f.format(line, null, LogsCommand.level("error")));
        assertEquals(shown, f.format(line, null, LogsCommand.level("warn")));
        String engine = "17:20:09.743 I/PLe     (27440): [engine] INSTALL_FILE: installed";
        assertTrue(f.format(engine, null, 0).contains("engine"));
        assertNull(f.format(engine, null, LogsCommand.level("w")));
    }

    @Test
    void readsTheProviderRows() {
        List<ListCommand.Row> rows = ListCommand.parseProvider(
                "Row: 0 status=ok, id=net.ple.youtube-gdata, name=YouTube (GData) Revival, version=0.5.5, "
                + "state=ENABLED, targets=com.google.android.youtube, error=\n"
                + "Row: 1 status=ok, id=net.ple.vine, name=Vine Revival, version=0.0.1, state=FAILED, "
                + "targets=co.vine.android, error=boom\n");
        assertEquals(2, rows.size());
        assertEquals("YouTube (GData) Revival", rows.get(0).name);
        assertEquals("0.5.5", rows.get(0).version);
        assertEquals("com.google.android.youtube", rows.get(0).targets);
        assertEquals("FAILED", rows.get(1).state);
        assertEquals("boom", rows.get(1).error);
    }
}
