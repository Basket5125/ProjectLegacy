package net.ple.tweaks.whatsapp;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import net.ple.sdk.RootAccess;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Copies recent chat history from the linked device into WhatsApp 2.11's own {@code databases/msgstore.db}.
 * The 2014 protocol cannot replay messages sent from another device, so the rows are written directly:
 * the app is stopped, its database copied to PLE's data folder, rows inserted (the unique key
 * {@code (key_remote_jid, key_from_me, key_id)} makes re-imports no-ops), and the file copied back.
 * One-to-one chats and groups; media become short text placeholders. Group subjects and the names of people
 * who are not in the phone's contacts go into {@code wa.db} so the old app can show them.
 */
final class HistoryImport {

    static final String DB = "/data/data/" + OldAppSetup.PACKAGE + "/databases/msgstore.db";
    static final String CONTACTS_DB = "/data/data/" + OldAppSetup.PACKAGE + "/databases/wa.db";
    private static final long TIMEOUT = 30000L;
    /** Own messages with the same text this close in time are the same message. */
    static final long DUPLICATE_WINDOW_MS = 2 * 3600 * 1000L;

    /** One message as the engine's {@code /messages} returns it. */
    static final class Msg {
        final String id;
        final boolean mine;
        final String text;
        final long realSeconds;
        /** Group messages: the sender's old-style jid; null in one-to-one chats. */
        final String participant;

        Msg(String id, boolean mine, String text, long realSeconds, String participant) {
            this.id = id;
            this.mine = mine;
            this.text = text;
            this.realSeconds = realSeconds;
            this.participant = participant;
        }
    }

    private HistoryImport() {
    }

    /** Shell lines copying {@code db} and its WAL side files (when present) to {@code to}, readable by us. */
    private static String fetch(String db, File to) {
        String t = to.getAbsolutePath();
        return "{ cat " + db + " > '" + t + "' && chmod 666 '" + t + "'"
                + " && for x in -wal -shm; do if [ -f " + db + "$x ]; then cat " + db + "$x > '" + t + "'$x"
                + " && chmod 666 '" + t + "'$x; fi; done; } ";
    }

    private static void clean(File db) {
        for (String x : new String[] {"", "-journal", "-wal", "-shm"}) {
            new File(db.getPath() + x).delete();
        }
    }

    /**
     * Opens a copied database, folding any WAL content into the main file and switching to a rollback journal,
     * so the single file written back is complete; the app's stale -wal/-shm are removed on write-back.
     */
    private static SQLiteDatabase openFlat(File file) {
        SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
        Cursor c = db.rawQuery("PRAGMA journal_mode=DELETE", null);
        try {
            c.moveToFirst();
        } finally {
            c.close();
        }
        return db;
    }

    /**
     * Group subjects (as WhatsApp users, so groups list by name) and names of people not in the phone's contacts
     * ({@code wa_name}, not a WhatsApp user, so they stay out of the contact picker).
     */
    private static void updateContacts(File file, Map<String, String> subjects, Map<String, String> names) {
        SQLiteDatabase db = openFlat(file);
        try {
            db.beginTransaction();
            try {
                for (String g : subjects.keySet()) {
                    String legacy = GroupIds.legacy(g);
                    if (legacy != null) {
                        db.delete("wa_contacts", "jid=?", new String[] {legacy});
                    }
                }
                for (Map.Entry<String, String> g : subjects.entrySet()) {
                    ContentValues v = new ContentValues();
                    v.put("display_name", g.getValue());
                    if (db.update("wa_contacts", v, "jid=?", new String[] {g.getKey()}) == 0) {
                        v.put("jid", g.getKey());
                        v.put("is_whatsapp_user", 1);
                        v.put("unseen_msg_count", 0);
                        db.insert("wa_contacts", null, v);
                    }
                }
                for (Map.Entry<String, String> n : names.entrySet()) {
                    ContentValues v = new ContentValues();
                    v.put("wa_name", n.getValue());
                    // 2.11 labels group senders by display_name only; people outside the phone book (and LIDs)
                    // get the name their group shows, prefixed like WhatsApp marks push names.
                    ContentValues named = new ContentValues(v);
                    named.put("display_name", "~" + n.getValue());
                    if (db.update("wa_contacts", named, "jid=? AND raw_contact_id IS NULL", new String[] {n.getKey()}) > 0
                            || db.update("wa_contacts", v, "jid=?", new String[] {n.getKey()}) > 0) {
                        continue;
                    }
                    named.put("jid", n.getKey());
                    named.put("is_whatsapp_user", 0);
                    named.put("unseen_msg_count", 0);
                    db.insert("wa_contacts", null, named);
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } finally {
            db.close();
        }
    }

    /**
     * A message typed in the old app comes back from the linked device under another id. Deletes the old app's
     * own copy (same text, within {@link #DUPLICATE_WINDOW_MS}; its time may predate a clock-shift correction),
     * but never a row that is itself a linked-device message, so repeated texts ("ok", "ok") all survive.
     */
    private static void dropLocalCopy(SQLiteDatabase db, String jid, Msg m, long appMillis,
            java.util.Set<String> linkedIds) {
        Cursor c = db.rawQuery("SELECT _id, key_id FROM messages WHERE key_remote_jid=? AND key_from_me=1 "
                + "AND data=? AND timestamp BETWEEN ? AND ?", new String[] {jid, m.text,
                Long.toString(appMillis - DUPLICATE_WINDOW_MS), Long.toString(appMillis + DUPLICATE_WINDOW_MS)});
        try {
            while (c.moveToNext()) {
                if (!linkedIds.contains(c.getString(1))) {
                    db.delete("messages", "_id=?", new String[] {Long.toString(c.getLong(0))});
                    return; // one local copy per linked message
                }
            }
        } finally {
            c.close();
        }
    }

    /** Text stored for a message: its text, or a placeholder for media the old app cannot show. */
    static String textOf(Map<?, ?> m) {
        Object t = m.get("text");
        String text = t instanceof String ? ((String) t).trim() : "";
        if (text.length() > 0) {
            return text;
        }
        if (Boolean.TRUE.equals(m.get("photo"))) {
            return "[Photo]";
        }
        if (Boolean.TRUE.equals(m.get("video"))) {
            return "[Video]";
        }
        if (Boolean.TRUE.equals(m.get("audio"))) {
            return "[Voice message]";
        }
        return null;
    }

    /**
     * Writes {@code chats} (jid to messages, oldest first) into the app's database. Returns the number of rows
     * inserted. {@code offsetSeconds} is the app's clock shift.
     */
    static int run(RootAccess root, File work, Map<String, List<Msg>> chats, Map<String, String> subjects,
            Map<String, String> names, long offsetSeconds) throws IOException {
        File copy = new File(work, "msgstore.db");
        File contacts = new File(work, "wa.db");
        clean(copy);
        clean(contacts);
        // wa.db runs in WAL mode: committed rows may still sit in wa.db-wal, so the side files travel with it.
        RootAccess.Result r = root.run("am force-stop " + OldAppSetup.PACKAGE + "\n"
                + "[ -f " + DB + " ] || exit 3\n"
                + fetch(DB, copy) + "|| exit 6\n"
                + "if [ -f " + CONTACTS_DB + " ]; then " + fetch(CONTACTS_DB, contacts) + "; fi\n", TIMEOUT);
        if (r.exitCode != 0) {
            throw new IOException("cannot copy msgstore.db (exit " + r.exitCode + ")");
        }
        int inserted = 0;
        SQLiteDatabase db = openFlat(copy);
        try {
            db.beginTransaction();
            try {
                for (String jid : chats.keySet()) {
                    String legacy = GroupIds.legacy(jid);
                    if (legacy != null) { // Rows from 0.1.20-0.1.21 that used the new-style group id.
                        db.execSQL("UPDATE OR IGNORE messages SET key_remote_jid=? WHERE key_remote_jid=?",
                                new Object[] {jid, legacy});
                        db.delete("messages", "key_remote_jid=?", new String[] {legacy});
                        db.delete("chat_list", "key_remote_jid=?", new String[] {legacy});
                    }
                }
                for (Map.Entry<String, List<Msg>> chat : chats.entrySet()) {
                    String jid = chat.getKey();
                    long last = -1;
                    java.util.Set<String> linkedIds = new java.util.HashSet<String>();
                    for (Msg m : chat.getValue()) {
                        linkedIds.add(m.id);
                    }
                    for (Msg m : chat.getValue()) {
                        long appMillis = (m.realSeconds - offsetSeconds) * 1000L;
                        if (m.mine) {
                            dropLocalCopy(db, jid, m, appMillis, linkedIds);
                        }
                        ContentValues v = new ContentValues();
                        v.put("key_remote_jid", jid);
                        v.put("key_from_me", m.mine ? 1 : 0);
                        v.put("key_id", m.id);
                        v.put("status", m.mine ? 5 : 0); // 5 = delivered, 0 = received
                        v.put("needs_push", 0);
                        v.put("data", m.text);
                        if (m.participant != null && !m.mine) {
                            v.put("remote_resource", m.participant);
                        }
                        v.put("timestamp", appMillis);
                        v.put("media_wa_type", "0");
                        v.put("media_size", 0);
                        v.put("media_duration", 0);
                        v.put("origin", 0);
                        v.put("latitude", 0.0);
                        v.put("longitude", 0.0);
                        v.put("received_timestamp", appMillis);
                        v.put("send_timestamp", -1);
                        v.put("receipt_server_timestamp", -1);
                        v.put("receipt_device_timestamp", -1);
                        long row = db.insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE);
                        if (row > 0) {
                            inserted++;
                        }
                    }
                    Cursor c = db.rawQuery("SELECT _id FROM messages WHERE key_remote_jid=? "
                            + "ORDER BY timestamp DESC, _id DESC LIMIT 1", new String[] {jid});
                    try {
                        if (c.moveToFirst()) {
                            last = c.getLong(0);
                        }
                    } finally {
                        c.close();
                    }
                    if (last > 0) {
                        ContentValues cl = new ContentValues();
                        cl.put("message_table_id", last);
                        if (subjects.containsKey(jid)) {
                            cl.put("subject", subjects.get(jid));
                        }
                        if (db.update("chat_list", cl, "key_remote_jid=?", new String[] {jid}) == 0) {
                            cl.put("key_remote_jid", jid);
                            db.insert("chat_list", null, cl);
                        }
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } finally {
            db.close();
        }
        boolean haveContacts = contacts.isFile() && contacts.length() > 0;
        if (haveContacts) {
            updateContacts(contacts, subjects, names);
        }
        r = root.run("[ -d /data/data/" + OldAppSetup.PACKAGE + " ] || exit 3\n"
                + "set -- $(ls -l " + DB + "); O=$2\n"
                + "am force-stop " + OldAppSetup.PACKAGE + "\n"
                + "cat '" + copy.getAbsolutePath() + "' > " + DB + " || exit 6\n"
                + "rm -f " + DB + "-journal " + DB + "-wal " + DB + "-shm\n"
                + "chown $O:$O " + DB + " && chmod 660 " + DB + "\n"
                + (haveContacts ? "cat '" + contacts.getAbsolutePath() + "' > " + CONTACTS_DB + " || exit 6\n"
                        + "rm -f " + CONTACTS_DB + "-journal " + CONTACTS_DB + "-wal " + CONTACTS_DB + "-shm\n"
                        + "chown $O:$O " + CONTACTS_DB + " && chmod 660 " + CONTACTS_DB + "\n" : ""), TIMEOUT);
        clean(copy);
        clean(contacts);
        if (r.exitCode != 0) {
            throw new IOException("cannot write msgstore.db back (exit " + r.exitCode + ")");
        }
        return inserted;
    }
}
