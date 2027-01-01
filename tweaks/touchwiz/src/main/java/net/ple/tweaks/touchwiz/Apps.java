package net.ple.tweaks.touchwiz;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What can be turned off, by the setting that decides it, and what must stay. */
final class Apps {
    /** Keeps counting the running apps for as long as the screen is on. Only this part is turned off. */
    static final String MONITOR = "com.sec.android.app.controlpanel/com.sec.android.app.controlpanel.service.ControlPanelRemoteService";

    static final Map<String, String[]> GROUPS = new LinkedHashMap<String, String[]>();

    static {
        GROUPS.put("closed", new String[] {
            "com.sec.chaton", "com.coolots.chaton", // ChatON and its calls
            "com.vlingo.midas", // S Voice
            "com.sec.everglades", "com.sec.everglades.update", "com.samsung.everglades.video", "com.sec.readershub", // Samsung Hub
            "com.sec.android.app.gamehub", "com.sec.msc.learninghub",
            "com.samsung.groupcast", // Group Play
            "com.sec.pcw", "com.sec.pcw.device", "com.sec.msc.nts.android.proxy", // Samsung Link
            "com.sec.android.widgetapp.ap.yahoonews", "com.sec.android.widgetapp.ap.yahoostock.stockclock",
            "com.samsung.android.tripwidget", "com.samsung.android.service.travel",
            "com.samsung.android.widgetapp.briefing4x2",
            "com.sec.android.app.sns3", "com.blurb.checkout"});
        GROUPS.put("updates", new String[] {
            "com.LocalFota", "com.sec.android.fotaclient", "com.sec.android.fwupgrade", "com.wssyncmldm", "com.policydm"});
        GROUPS.put("knox", new String[] {
            "com.sec.knox.app.container", "com.sec.knox.containeragent", "com.sec.knox.eventsmanager",
            "com.sec.knox.seandroid", "com.sec.knox.store", "com.samsung.klmsagent", "com.sec.esdk.elm", "com.fixmo.isa"});
        GROUPS.put("adverts", new String[] {
            "flipboard.app", "com.tripadvisor.tripadvisor", "com.ekioskreader.android.pdfviewer",
            "pl.presspublica.rzeczpospolita", "com.skycash.beta", "de.worldiety.photiety.cewe.smartphoto.fotojoker",
            "com.sec.android.widget.samsungapps", "com.sec.android.app.sbrowsertry", "com.sec.android.preloadinstaller",
            "com.samsung.pickuptutorial", "com.sec.android.motions.settings.airmotiontutorial",
            "com.sec.android.app.interactivekeyguardtutorial", "com.samsung.helphub", "com.sec.android.widgetapp.webmanual"});
        GROUPS.put("sharing", new String[] {
            "com.sec.allsharecastplayer", "com.sec.android.allshare.service.controlshare",
            "com.sec.android.allshare.service.fileshare", "com.sec.android.allshare.service.mediashare",
            "com.sec.android.nearby.mediaserver", "com.sec.android.app.mediasync"});
        GROUPS.put("gestures", new String[] {
            "com.samsung.android.app.gestureservice", "com.sec.android.app.GlanceView", "com.sec.android.pagebuddynotisvc"});
        GROUPS.put("cloud", new String[] {
            "com.sec.android.sCloudBackupApp", "com.sec.android.sCloudBackupProvider", "com.sec.android.sCloudRelayData",
            "com.sec.android.sCloudSync", "com.sec.android.sCloudSyncCalendar", "com.sec.android.sCloudSyncContacts",
            "com.sec.android.sCloudSyncSBrowser", "com.sec.android.sCloudSyncSNote", "com.sec.android.scloud.quota",
            "com.sec.android.cloudagent", "com.sec.android.cloudagent.dropboxoobe", "com.sec.spp.push"});
        GROUPS.put("monitor", new String[] {MONITOR});
    }

    private Apps() {
    }

    static String packageOf(String name) {
        int slash = name.indexOf('/');
        return slash < 0 ? name : name.substring(0, slash);
    }

    static Set<String> words(String s) {
        Set<String> out = new LinkedHashSet<String>(Arrays.asList((s == null ? "" : s).trim().split("[,;\\s]+")));
        out.remove("");
        return out;
    }

    static String join(Collection<String> names) {
        StringBuilder s = new StringBuilder();
        for (String n : names) {
            s.append(s.length() > 0 ? " " : "").append(n);
        }
        return s.toString();
    }

    private static final Pattern OPENED = Pattern.compile("(?m)^\\s*([A-Za-z0-9_.]+): (\\d+) times");

    /** Apps opened in the last days, from "dumpsys usagestats". */
    static Set<String> opened(String usage) {
        Set<String> out = new LinkedHashSet<String>();
        for (Matcher m = OPENED.matcher(usage); m.find();) {
            if (!m.group(2).equals("0")) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /** Apps with a widget on a home screen, from "dumpsys appwidget". */
    static Set<String> widgets(String dump) {
        Set<String> out = new LinkedHashSet<String>();
        // First come all widgets that could be added, then those that were.
        int from = dump.indexOf("AppWidgetIds:");
        if (from < 0) {
            from = dump.indexOf("Widgets:");
        }
        if (from >= 0) {
            for (Matcher m = Pattern.compile("provider=\\S*?\\{?([A-Za-z0-9_.]+)/").matcher(dump.substring(from)); m.find();) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /** "NAME NUMBER" lines of Phone. */
    static Map<String, Integer> states(String out) {
        Map<String, Integer> states = new LinkedHashMap<String, Integer>();
        for (String line : out.split("\n")) {
            String[] w = line.trim().split(" ");
            if (w.length == 2 && w[1].matches("\\d+")) {
                states.put(w[0], Integer.valueOf(w[1]));
            }
        }
        return states;
    }
}
