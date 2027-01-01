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
        /** A photo the old app can download, or null for a text (or a media placeholder). */
        Media media;
        /** The id of its row: the old app's own one for a message sent there, so that the row stays as it is. */
        String rowId;
        /** Sent by the user and read by the other person. */
        boolean read;

        Msg(String id, boolean mine, String text, long realSeconds, String participant) {
            this.id = id;
            this.rowId = id;
            this.mine = mine;
            this.text = text;
            this.realSeconds = realSeconds;
            this.participant = participant;
        }
    }

    /** One finished call as the engine's {@code /calls} returns it. */
    static final class Call {
        /** Two records of one outgoing call are at most this far apart: the app and the engine name it differently. */
        static final long SAME_CALL_MS = 120 * 1000L;

        final String id;
        final String jid;
        final boolean mine;
        final long realSeconds;
        /** Seconds talked; 0 makes an incoming call a missed one. */
        final long duration;
        final boolean endedByMe;

        private Call(String id, String jid, boolean mine, long realSeconds, long duration, boolean endedByMe) {
            this.id = id;
            this.jid = jid;
            this.mine = mine;
            this.realSeconds = realSeconds;
            this.duration = duration;
            this.endedByMe = endedByMe;
        }

        /** The call in {@code c} with the person {@code jid}, or null if it is incomplete or still going on. */
        static Call from(Object c, String jid) {
            String id = Json.string(c, "id");
            String state = Json.string(c, "state");
            long ts = Json.number(c, "ts");
            if (id == null || jid == null || ts <= 0 || state == null || "ringing".equals(state)
                    || "calling".equals(state) || "connecting".equals(state) || "active".equals(state)) {
                return null;
            }
            long connected = Json.number(c, "connected");
            long ended = Json.number(c, "ended");
            if (connected > 0 && ended <= 0) {
                return null;
            }
            long duration = 0;
            if (connected > 0) {
                duration = Math.max(1, ended - connected);
            } else if ("answered_elsewhere".equals(state)) {
                duration = 1; // Its length stays on the other device; 0 would show the call as missed.
            }
            String reason = Json.string(c, "reason");
            return new Call(id, jid, "outgoing".equals(Json.string(c, "direction")), ts, duration,
                    reason != null && reason.startsWith("local"));
        }
    }

    private HistoryImport() {
    }

    /**
     * Adds calls to the call log of 2.12, which keeps them as messages of type 8. Calls the app logged itself are
     * left alone, except that one answered on another device is no longer a missed one. Returns the number added.
     */
    private static int addCalls(SQLiteDatabase db, List<Call> calls, long offsetSeconds) {
        int added = 0;
        for (Call call : calls) {
            long at = (call.realSeconds - offsetSeconds) * 1000L;
            String key = "call:" + call.id;
            if (call.mine) {
                Cursor c = db.rawQuery("SELECT 1 FROM messages WHERE key_remote_jid=? AND key_from_me=1 "
                        + "AND media_wa_type='8' AND timestamp BETWEEN ? AND ? LIMIT 1", new String[] {call.jid,
                        Long.toString(at - Call.SAME_CALL_MS), Long.toString(at + Call.SAME_CALL_MS)});
                try {
                    if (c.moveToFirst()) {
                        continue;
                    }
                } finally {
                    c.close();
                }
            }
            ContentValues v = new ContentValues();
            v.put("key_remote_jid", call.jid);
            v.put("key_from_me", call.mine ? 1 : 0);
            v.put("key_id", key);
            v.put("status", 6);
            v.put("needs_push", 0);
            v.put("timestamp", at);
            v.put("media_wa_type", "8");
            v.put("media_size", call.endedByMe ? 1 : 0);
            v.put("media_duration", call.duration);
            v.put("origin", 0);
            v.put("latitude", 0.0);
            v.put("longitude", 0.0);
            v.put("received_timestamp", at);
            v.put("send_timestamp", -1);
            v.put("receipt_server_timestamp", -1);
            v.put("receipt_device_timestamp", -1);
            if (db.insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE) > 0) {
                added++;
            } else if (call.duration > 0) {
                ContentValues answered = new ContentValues();
                answered.put("media_duration", call.duration);
                db.update("messages", answered, "key_remote_jid=? AND key_from_me=? AND key_id=? AND media_duration=0",
                        new String[] {call.jid, call.mine ? "1" : "0", key});
            }
        }
        return added;
    }

    /** Puts a chat that only gained calls in time order; its entry in the chat list, if any, follows. */
    private static void settleCalls(SQLiteDatabase db, String jid) {
        if (reorder(db, jid)) {
            db.execSQL("UPDATE chat_list SET message_table_id = (SELECT _id FROM messages WHERE key_remote_jid=? "
                    + "ORDER BY timestamp DESC, _id DESC LIMIT 1) WHERE key_remote_jid=?", new Object[] {jid, jid});
        }
    }

    /** Shell lines copying {@code db} and its WAL side files (when present) to {@code to}, readable by us. */
    private static final String PREFS = "/data/data/" + OldAppSetup.PACKAGE
            + "/shared_prefs/" + OldAppSetup.PACKAGE + "_preferences.xml";

    /**
     * 2.11 keeps each group's members in its preferences ("pa-&lt;group&gt;": comma-separated jids). Members stored
     * under their LID by earlier versions are switched to the person's number. True if the file changed.
     */
    static boolean fixMembers(File prefs, Map<String, String> lidPhones) throws IOException {
        if (lidPhones.isEmpty()) {
            return false;
        }
        byte[] raw = new byte[(int) prefs.length()];
        java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(prefs));
        try {
            in.readFully(raw);
        } finally {
            in.close();
        }
        String xml = new String(raw, "UTF-8");
        StringBuilder out = new StringBuilder(xml.length());
        boolean changed = false;
        int i = 0;
        while (true) {
            int start = xml.indexOf("<string name=\"pa-", i);
            if (start < 0) {
                break;
            }
            int open = xml.indexOf('>', start);
            int close = open < 0 ? -1 : xml.indexOf("</string>", open);
            if (close < 0) {
                break;
            }
            out.append(xml, i, open + 1);
            String[] jids = xml.substring(open + 1, close).split(",");
            for (int k = 0; k < jids.length; k++) {
                String pn = lidPhones.get(jids[k]);
                if (pn != null) {
                    jids[k] = pn;
                    changed = true;
                }
                out.append(k == 0 ? "" : ",").append(jids[k]);
            }
            i = close;
        }
        out.append(xml.substring(i));
        if (!changed) {
            return false;
        }
        java.io.FileOutputStream w = new java.io.FileOutputStream(prefs);
        try {
            w.write(out.toString().getBytes("UTF-8"));
        } finally {
            w.close();
        }
        return true;
    }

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
    private static void updateContacts(File file, Map<String, String> subjects, Map<String, String[]> groupInfo,
            Map<String, String> names, Map<String, String> lidPhones, String selfJid) {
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
                // 2.11 keeps a group's owner in number and its creation time (ms) in phone_label; without them
                // the info screen says "created: unknown". Values the app wrote itself are kept.
                for (Map.Entry<String, String[]> g : groupInfo.entrySet()) {
                    String[] info = g.getValue();
                    if (info[1] == null) {
                        continue;
                    }
                    ContentValues meta = new ContentValues();
                    meta.put("phone_label", info[1]);
                    db.update("wa_contacts", meta, "jid=? AND (phone_label IS NULL OR phone_label='')",
                            new String[] {g.getKey()});
                    meta = new ContentValues();
                    meta.put("number", info[0] != null ? info[0] : selfJid);
                    db.update("wa_contacts", meta, "jid=? AND (number IS NULL OR number='')", new String[] {g.getKey()});
                }
                for (String lid : lidPhones.keySet()) {
                    db.delete("wa_contacts", "jid=? AND raw_contact_id IS NULL", new String[] {lid});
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
    /** An image served by the tweak: where it lives, its size and SHA-256 (base64), and a small JPEG preview. */
    static final class Media {
        final String url;
        final String name;
        final long size;
        final String hash;
        final byte[] thumb;
        /** Where the old app finds the file already downloaded (its own storage path), or null. */
        String localPath;

        Media(String url, String name, long size, String hash, byte[] thumb) {
            this.url = url;
            this.name = name;
            this.size = size;
            this.hash = hash;
            this.thumb = thumb;
        }

        void into(ContentValues v) {
            v.putNull("data");
            v.put("media_url", url);
            v.put("media_mime_type", "image/jpeg");
            v.put("media_wa_type", "1");
            v.put("media_size", size);
            v.put("media_name", name);
            v.put("media_hash", hash);
            v.put("raw_data", thumb);
            v.put("media_size", size);
            v.put("thumb_image", mediaData(size, localPath));
        }

        /**
         * A Java-serialized {@code com.whatsapp.MediaData} for a not yet downloaded file: 2.11 keeps one per media
         * row (column {@code thumb_image}) and its image row crashes without it. Fields in serialization order
         * (primitives by name, then objects); the transient ones are not written.
         */
        static byte[] mediaData(long fileSize, String path) {
            try {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                java.io.DataOutputStream o = new java.io.DataOutputStream(b);
                o.writeShort(0xACED);
                o.writeShort(5);
                o.writeByte(0x73); // TC_OBJECT
                o.writeByte(0x72); // TC_CLASSDESC
                o.writeUTF("com.whatsapp.MediaData");
                o.writeLong(-3211751283609594L);
                o.writeByte(0x02); // SC_SERIALIZABLE
                String[][] fields = {{"Z", "autodownloadRetryEnabled"}, {"I", "faceX"}, {"I", "faceY"},
                    {"J", "fileSize"}, {"J", "progress"}, {"Z", "transcoded"}, {"Z", "transferred"},
                    {"J", "trimFrom"}, {"J", "trimTo"}};
                o.writeShort(fields.length + 1);
                for (String[] f : fields) {
                    o.writeByte(f[0].charAt(0));
                    o.writeUTF(f[1]);
                }
                o.writeByte('L');
                o.writeUTF("file");
                o.writeByte(0x74); // TC_STRING
                o.writeUTF("Ljava/io/File;");
                o.writeByte(0x78); // TC_ENDBLOCKDATA
                o.writeByte(0x70); // no superclass
                o.writeBoolean(false); // autodownloadRetryEnabled
                o.writeInt(0); // faceX
                o.writeInt(0); // faceY
                o.writeLong(fileSize);
                o.writeLong(0); // progress
                o.writeBoolean(false); // transcoded
                o.writeBoolean(path != null); // transferred
                o.writeLong(0); // trimFrom
                o.writeLong(0); // trimTo
                if (path == null) {
                    o.writeByte(0x70); // file = null
                } else { // java.io.File: field "path", then its writeObject's separator char
                    o.writeByte(0x73);
                    o.writeByte(0x72);
                    o.writeUTF("java.io.File");
                    o.writeLong(301077366599181567L);
                    o.writeByte(0x03); // SC_SERIALIZABLE | SC_WRITE_METHOD
                    o.writeShort(1);
                    o.writeByte('L');
                    o.writeUTF("path");
                    o.writeByte(0x74);
                    o.writeUTF("Ljava/lang/String;");
                    o.writeByte(0x78);
                    o.writeByte(0x70);
                    o.writeByte(0x74);
                    o.writeUTF(path);
                    o.writeByte(0x77); // TC_BLOCKDATA
                    o.writeByte(2);
                    o.writeChar('/');
                    o.writeByte(0x78);
                }
                o.flush();
                return b.toByteArray();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** Texts stored before the numbers they mention had names, also those the server no longer returns. */
    private static void nameMentions(SQLiteDatabase db, Map<String, String> names) {
        Cursor c = db.rawQuery("SELECT _id, data FROM messages WHERE status<>6 "
                + "AND media_wa_type='0' AND data LIKE '%@%'", null);
        try {
            while (c.moveToNext()) {
                String text = c.getString(1);
                String named = Mentions.show(text, names);
                if (!named.equals(text)) {
                    ContentValues v = new ContentValues();
                    v.put("data", named);
                    db.update("messages", v, "_id=?", new String[] {Long.toString(c.getLong(0))});
                }
            }
        } finally {
            c.close();
        }
    }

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
     * The server's history is the truth: within the time span it returned for a chat, rows it does not know
     * (stray local copies, failed sends) are removed. App notices (status 6) stay.
     */
    static int dropUnknown(SQLiteDatabase db, String jid, List<Msg> server, java.util.Set<String> ids,
            long offsetSeconds) {
        if (server.isEmpty()) {
            return 0;
        }
        long from = Long.MAX_VALUE;
        long to = Long.MIN_VALUE;
        for (Msg m : server) {
            long t = (m.realSeconds - offsetSeconds) * 1000L;
            from = Math.min(from, t);
            to = Math.max(to, t);
        }
        int dropped = 0;
        Cursor c = db.rawQuery("SELECT _id, key_id FROM messages WHERE key_remote_jid=? AND status<>6 "
                + "AND timestamp BETWEEN ? AND ?", new String[] {jid, Long.toString(from), Long.toString(to)});
        try {
            while (c.moveToNext()) {
                if (!ids.contains(c.getString(1))) {
                    dropped += db.delete("messages", "_id=?", new String[] {Long.toString(c.getLong(0))});
                }
            }
        } finally {
            c.close();
        }
        return dropped;
    }

    /**
     * Until 0.4.1 the app was never told how many people get a group message, and showed it as read after the first
     * receipt. Fills the number in from the group's members and sets the ticks by the receipts the app has.
     */
    private static void settleGroupTicks(SQLiteDatabase db) {
        if (!hasColumn(db, "messages", "recipient_count") || !hasColumn(db, "receipts", "read_device_timestamp")) {
            return; // 2.11 shows no such ticks.
        }
        String mine = "key_from_me=1 AND key_remote_jid LIKE '%@g.us' AND ";
        String others = "((SELECT COUNT(*) FROM group_participants g WHERE g.gjid=messages.key_remote_jid)-1)";
        String readers = "(SELECT COUNT(*) FROM receipts r WHERE r.key_remote_jid=messages.key_remote_jid "
                + "AND r.key_id=messages.key_id AND r.read_device_timestamp>0)";
        db.execSQL("UPDATE messages SET recipient_count=" + others + " WHERE " + mine
                + "status IN (4,5,8,13) AND COALESCE(recipient_count,0)<=0 AND " + others + ">0");
        db.execSQL("UPDATE messages SET status=5 WHERE " + mine + "status IN (8,13) AND " + readers + "<recipient_count");
        db.execSQL("UPDATE messages SET status=13 WHERE " + mine + "status IN (4,5) AND recipient_count>0 AND "
                + readers + ">=recipient_count");
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            while (c.moveToNext()) {
                if (column.equals(c.getString(1))) {
                    return true;
                }
            }
            return false;
        } finally {
            c.close();
        }
    }

    /** See {@link OldAppSetup#staleWeeks}; returns the weeks moved. */
    static long shiftStale(SQLiteDatabase db, long offsetSeconds) {
        long appNow = (System.currentTimeMillis() / 1000 - offsetSeconds) * 1000L;
        Cursor c = db.rawQuery("SELECT MAX(timestamp) FROM messages", null);
        long newest;
        try {
            newest = c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
        long weeks = OldAppSetup.staleWeeks(newest, appNow);
        if (weeks > 0) {
            long ms = weeks * 7 * OldAppSetup.DAY * 1000L;
            db.execSQL("UPDATE messages SET timestamp = timestamp - " + ms + " WHERE timestamp > 0");
            db.execSQL("UPDATE messages SET received_timestamp = received_timestamp - " + ms
                    + " WHERE received_timestamp > 0");
        }
        return weeks;
    }

    /**
     * WhatsApp 2.11 shows a chat in row order ({@code _id}), not by time. Rows imported after newer live ones
     * land at the end, so a chat whose row order differs from its time order is rewritten in time order.
     * Returns true if the chat was rewritten.
     */
    static boolean reorder(SQLiteDatabase db, String jid) {
        Cursor bad = db.rawQuery("SELECT 1 FROM messages a WHERE a.key_remote_jid=? AND EXISTS (SELECT 1 FROM "
                + "messages b WHERE b.key_remote_jid=a.key_remote_jid AND b._id < a._id AND b.timestamp > a.timestamp) "
                + "LIMIT 1", new String[] {jid});
        try {
            if (!bad.moveToFirst()) {
                return false;
            }
        } finally {
            bad.close();
        }
        StringBuilder cols = new StringBuilder();
        Cursor info = db.rawQuery("PRAGMA table_info(messages)", null);
        try {
            while (info.moveToNext()) {
                String name = info.getString(1);
                if (!"_id".equals(name)) {
                    cols.append(cols.length() > 0 ? "," : "").append('"').append(name).append('"');
                }
            }
        } finally {
            info.close();
        }
        db.execSQL("DROP TABLE IF EXISTS temp.ple_reorder");
        db.execSQL("CREATE TEMP TABLE ple_reorder AS SELECT * FROM messages WHERE key_remote_jid=?", new Object[] {jid});
        db.delete("messages", "key_remote_jid=?", new String[] {jid});
        db.execSQL("INSERT INTO messages (" + cols + ") SELECT " + cols
                + " FROM temp.ple_reorder ORDER BY timestamp, _id");
        db.execSQL("DROP TABLE temp.ple_reorder");
        return true;
    }

    /**
     * Moves every stored message {@code ms} forward. Needed once when WhatsApp 2.11 is updated to 2.12: the newer
     * app lives in 2015, so rows stored on the 2014 clock would look a year older than they are. The app is stopped
     * first and must not run before this is done. Returns false when there is no database yet.
     */
    static boolean moveTimes(RootAccess root, File work, long ms) throws IOException {
        File copy = new File(work, "msgstore.db");
        clean(copy);
        try {
            RootAccess.Result r = root.run(OldAppSetup.subshell("am force-stop " + OldAppSetup.PACKAGE + "\n"
                    + "[ -f " + DB + " ] || exit 3\n" + fetch(DB, copy) + "|| exit 6\n"), TIMEOUT);
            if (r.exitCode == 3) {
                return false;
            }
            if (r.exitCode != 0) {
                throw new IOException("cannot copy msgstore.db (exit " + r.exitCode + ")");
            }
            SQLiteDatabase db = openFlat(copy);
            try {
                db.beginTransaction();
                try {
                    for (String c : new String[] {"timestamp", "received_timestamp", "send_timestamp",
                        "receipt_server_timestamp", "receipt_device_timestamp"}) {
                        db.execSQL("UPDATE messages SET " + c + " = " + c + " + " + ms + " WHERE " + c + " > 0");
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            } finally {
                db.close();
            }
            r = root.run(OldAppSetup.subshell("set -- $(ls -l " + DB + "); O=$2\n"
                    + "am force-stop " + OldAppSetup.PACKAGE + "\n"
                    + "cat '" + copy.getAbsolutePath() + "' > " + DB + " || exit 6\n"
                    + OldAppSetup.removeFiles(DB + "-journal", DB + "-wal", DB + "-shm")
                    + "chown $O:$O " + DB + " && chmod 660 " + DB + "\n"), TIMEOUT);
            if (r.exitCode != 0) {
                throw new IOException("cannot write msgstore.db back (exit " + r.exitCode + ")");
            }
            return true;
        } finally {
            clean(copy);
        }
    }

    /**
     * Writes {@code chats} (jid to messages, oldest first) into the app's database. Returns the number of rows
     * inserted, calls included. {@code offsetSeconds} is the app's clock shift.
     */
    static int run(RootAccess root, File work, Map<String, List<Msg>> chats, Map<String, String> subjects,
            Map<String, String[]> groupInfo, Map<String, String> names, Map<String, String> lidPhones,
            Map<String, String> mentionNames, List<Call> calls, String selfJid, long offsetSeconds) throws IOException {
        File copy = new File(work, "msgstore.db");
        File contacts = new File(work, "wa.db");
        File prefs = new File(work, "prefs.xml");
        prefs.delete();
        clean(copy);
        clean(contacts);
        // wa.db runs in WAL mode: committed rows may still sit in wa.db-wal, so the side files travel with it.
        RootAccess.Result r = root.run(OldAppSetup.subshell("am force-stop " + OldAppSetup.PACKAGE + "\n"
                + "[ -f " + DB + " ] || exit 3\n"
                + fetch(DB, copy) + "|| exit 6\n"
                + "if [ -f " + CONTACTS_DB + " ]; then " + fetch(CONTACTS_DB, contacts) + "; fi\n"
                + "if [ -f " + PREFS + " ]; then cat " + PREFS + " > '" + prefs.getAbsolutePath() + "' && chmod 666 '"
                + prefs.getAbsolutePath() + "'; fi\n"), TIMEOUT);
        if (r.exitCode == 3) {
            throw new IOException("WhatsApp has no msgstore.db yet: open it once, then the history is copied");
        }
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
                // Rows stored before the clock shift changed (a window jump, or PLE's data cleared) carry the old
                // shift and sit in the app's future: a chat then ends on them, new messages sort above them and
                // the chat stays at the top of the list. Move them back by the whole weeks the shift changed.
                shiftStale(db, offsetSeconds);
                settleGroupTicks(db);
                // The app's own "subject" notice rows without an author crash ConversationRowDivider.
                db.delete("messages", "key_remote_jid LIKE '%@g.us' AND key_from_me=1 AND status=6 "
                        + "AND remote_resource IS NULL", null);
                // Earlier versions filed group members under their LID ("lid@s.whatsapp.net"): move them to the
                // person's number, so tapping a sender opens the real contact.
                for (Map.Entry<String, String> l : lidPhones.entrySet()) {
                    ContentValues v = new ContentValues();
                    v.put("remote_resource", l.getValue());
                    db.update("messages", v, "remote_resource=?", new String[] {l.getKey()});
                }
                // A group list sync makes 2.11 add "subject" and "added" notices stamped with the current time,
                // which lifts every group to the top of the chat list. Date them just before the group's first
                // message (or the oldest stored message for an empty group).
                db.execSQL("UPDATE messages SET timestamp = COALESCE((SELECT MIN(r.timestamp) FROM messages r "
                        + "WHERE r.key_remote_jid = messages.key_remote_jid AND r.status <> 6 AND r.timestamp > 0), "
                        + "(SELECT MIN(timestamp) FROM messages WHERE timestamp > 0)) - 1000 "
                        + "WHERE key_remote_jid LIKE '%@g.us' AND status = 6 AND key_from_me = 1 "
                        + "AND timestamp > COALESCE((SELECT MAX(r.timestamp) FROM messages r "
                        + "WHERE r.key_remote_jid = messages.key_remote_jid AND r.status <> 6), 0)");
                db.execSQL("UPDATE chat_list SET message_table_id = (SELECT _id FROM messages "
                        + "WHERE messages.key_remote_jid = chat_list.key_remote_jid "
                        + "ORDER BY timestamp DESC, _id DESC LIMIT 1) WHERE key_remote_jid LIKE '%@g.us' "
                        + "AND EXISTS (SELECT 1 FROM messages WHERE messages.key_remote_jid = chat_list.key_remote_jid)");
                // Groups the linked device gave no date for are dated by their oldest stored message.
                Cursor first = db.rawQuery("SELECT key_remote_jid, MIN(timestamp) FROM messages "
                        + "WHERE key_remote_jid LIKE '%@g.us' AND timestamp > 0 GROUP BY key_remote_jid", null);
                try {
                    while (first.moveToNext()) {
                        String[] info = groupInfo.get(first.getString(0));
                        if (info == null) {
                            groupInfo.put(first.getString(0), new String[] {null, Long.toString(first.getLong(1))});
                        } else if (info[1] == null) {
                            info[1] = Long.toString(first.getLong(1));
                        }
                    }
                } finally {
                    first.close();
                }
                inserted += addCalls(db, calls, offsetSeconds);
                for (Call call : calls) {
                    if (!chats.containsKey(call.jid)) {
                        settleCalls(db, call.jid);
                    }
                }
                for (Map.Entry<String, List<Msg>> chat : chats.entrySet()) {
                    String jid = chat.getKey();
                    long last = -1;
                    java.util.Set<String> linkedIds = new java.util.HashSet<String>();
                    for (Msg m : chat.getValue()) {
                        linkedIds.add(m.rowId);
                    }
                    for (Msg m : chat.getValue()) {
                        long appMillis = (m.realSeconds - offsetSeconds) * 1000L;
                        if (m.mine) {
                            dropLocalCopy(db, jid, m, appMillis, linkedIds);
                        }
                        ContentValues v = new ContentValues();
                        v.put("key_remote_jid", jid);
                        v.put("key_from_me", m.mine ? 1 : 0);
                        v.put("key_id", m.rowId);
                        v.put("status", !m.mine ? 0 : m.read ? 13 : 5); // Received, read, delivered.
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
                        if (m.media != null) {
                            m.media.into(v);
                        }
                        long row = db.insertWithOnConflict("messages", null, v, SQLiteDatabase.CONFLICT_IGNORE);
                        if (row > 0) {
                            inserted++;
                        } else {
                            // The server's time wins: rows stored live may carry the shifted or arrival time.
                            ContentValues time = new ContentValues();
                            time.put("timestamp", appMillis);
                            time.put("received_timestamp", appMillis);
                            db.update("messages", time, "key_remote_jid=? AND key_from_me=? AND key_id=?",
                                    new String[] {jid, m.mine ? "1" : "0", m.rowId});
                        }
                        if (row <= 0 && m.media != null) {
                            // Imported earlier as a "[Photo]" placeholder: turn it into the image.
                            ContentValues up = new ContentValues();
                            m.media.into(up);
                            db.update("messages", up, "key_remote_jid=? AND key_from_me=? AND key_id=? AND (media_url IS NULL OR media_url LIKE 'http%://e1.whatsapp.net/ple/%')",
                                    new String[] {jid, m.mine ? "1" : "0", m.rowId});
                        }
                    }
                    dropUnknown(db, jid, chat.getValue(), linkedIds, offsetSeconds);
                    reorder(db, jid);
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
                nameMentions(db, mentionNames);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } finally {
            db.close();
        }
        boolean haveContacts = contacts.isFile() && contacts.length() > 0;
        if (haveContacts) {
            updateContacts(contacts, subjects, groupInfo, names, lidPhones, selfJid);
        }
        boolean prefsChanged = prefs.isFile() && fixMembers(prefs, lidPhones);
        r = root.run(OldAppSetup.subshell("[ -d /data/data/" + OldAppSetup.PACKAGE + " ] || exit 3\n"
                + "set -- $(ls -l " + DB + "); O=$2\n"
                + "am force-stop " + OldAppSetup.PACKAGE + "\n"
                + "cat '" + copy.getAbsolutePath() + "' > " + DB + " || exit 6\n"
                + OldAppSetup.removeFiles(DB + "-journal", DB + "-wal", DB + "-shm")
                + "chown $O:$O " + DB + " && chmod 660 " + DB + "\n"
                + (haveContacts ? "cat '" + contacts.getAbsolutePath() + "' > " + CONTACTS_DB + " || exit 6\n"
                        + OldAppSetup.removeFiles(CONTACTS_DB + "-journal", CONTACTS_DB + "-wal", CONTACTS_DB + "-shm")
                        + "chown $O:$O " + CONTACTS_DB + " && chmod 660 " + CONTACTS_DB + "\n" : "")
                + (prefsChanged ? "cat '" + prefs.getAbsolutePath() + "' > " + PREFS + " || exit 6\n"
                        + "chown $O:$O " + PREFS + " && chmod 660 " + PREFS + "\n" : "")), TIMEOUT);
        prefs.delete();
        clean(copy);
        clean(contacts);
        if (r.exitCode != 0) {
            throw new IOException("cannot write msgstore.db back (exit " + r.exitCode + ")");
        }
        return inserted;
    }
}
