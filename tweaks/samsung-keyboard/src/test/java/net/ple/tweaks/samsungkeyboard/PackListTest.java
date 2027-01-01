package net.ple.tweaks.samsungkeyboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class PackListTest {

    private static final String TSV = "pl\tPL\tPolski\tqwerty\tabc\t12\nhe\tIL\tעברית\tqwerty\tdef\t34\n";

    private static PackList list() throws Exception {
        return PackList.read(new ByteArrayInputStream(TSV.getBytes("UTF-8")));
    }

    @Test
    void listHasWhatTheKeyboardReads() throws Exception {
        JSONArray a = new JSONArray(list().json("http://h/p/", false));
        assertEquals(2, a.length());
        JSONObject o = a.getJSONObject(1);
        assertEquals("he", o.getString("language"));
        assertEquals("IL", o.getString("country"));
        assertEquals("עברית", o.getString("name"));
        assertEquals("http://h/p/he_IL.zip", o.getString("archive"));
        assertEquals("def", o.getString("sha1"));
    }

    @Test
    void packsOnThePhoneAreReplacedOnlyOnRequest() throws Exception {
        // Samsung's packs have version 0 or more and the keyboard updates to a higher one.
        assertTrue(new JSONArray(list().json("", false)).getJSONObject(0).getInt("version") < 0);
        assertTrue(new JSONArray(list().json("", true)).getJSONObject(0).getInt("version") > 100);
    }

    @Test
    void unknownFilesAreNotServed() throws Exception {
        assertNotNull(list().find("pl_PL.zip"));
        assertNull(list().find("../pl_PL.zip"));
        assertNull(list().find("xx_XX.zip"));
    }

    /** Runs only when tools/build_packs.py has made the packs. */
    @Test
    void builtPacksMatchTheirList() throws Exception {
        File assets = new File("assets");
        assumeTrue(new File(assets, "packs.tsv").exists());
        PackList built = PackList.read(new FileInputStream(new File(assets, "packs.tsv")));
        assertEquals(25, built.packs.size());
        for (PackList.Pack p : built.packs) {
            File f = new File(assets, "packs/" + p.file());
            assertEquals(p.size, f.length(), p.file());
            assertEquals(p.sha1, SamsungKeyboardTweak.sha1(Files.readAllBytes(f.toPath())), p.file());
            ZipFile zip = new ZipFile(f);
            try {
                byte[] config = zip.getInputStream(zip.getEntry(".config")).readAllBytes();
                JSONArray models = new JSONObject(new String(config, "UTF-8")).getJSONArray("models");
                for (int i = 0; i < models.length(); i++) {
                    assertNotNull(zip.getEntry(models.getJSONObject(i).getString("path")), p.file());
                }
            } finally {
                zip.close();
            }
        }
    }
}
