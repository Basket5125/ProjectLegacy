package net.ple.tweaks.touchwiz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AppsTest {
    @Test
    void openedCountsAppsAndNotTheirScreens() {
        String dump = "Date: 20261228\n  flipboard.app: 2 times, 10322 ms\n    flipboard.activities.Main: 2 starts\n"
                + "  com.sec.chaton: 0 times, 0 ms\n";
        assertEquals(new LinkedHashSet<String>(Arrays.asList("flipboard.app")), Apps.opened(dump));
    }

    @Test
    void widgetsAreThoseOnAHomeScreen() {
        String dump = "User: 0\n  Providers:\n    [0] provider com.sec.pcw/.Widget:\n  AppWidgetIds:\n"
                + "      hostId=1024 launcher/10008\n      provider=com.android.email/.provider.WidgetProvider\n  Hosts:\n";
        assertEquals(new LinkedHashSet<String>(Arrays.asList("com.android.email")), Apps.widgets(dump));
        assertEquals("com.a.b", Apps.widgets("Widgets:\n provider=ComponentInfo{com.a.b/c.D}").iterator().next());
    }

    @Test
    void statesSkipOtherLines() {
        assertEquals(1, Apps.states("WARNING: linker\ncom.a.b 3\nnot a state\n").size());
    }

    @Test
    void everyNameIsListedOnceAndSafeInAShell() {
        Set<String> seen = new HashSet<String>();
        for (String[] group : Apps.GROUPS.values()) {
            for (String name : group) {
                assertTrue(seen.add(name), name);
                assertTrue(name.matches("[A-Za-z0-9_.]+(/[A-Za-z0-9_.]+)?"), name);
            }
        }
    }
}
