package net.ple.tweaks.whatsapp;

/**
 * WhatsApp 2.11 only treats a chat as a group when its id has the old "creator-creation@g.us" form (it scans
 * {@code wa_contacts} for jids containing '-'). Groups made since 2014 are "number@g.us", so the bridge shows them
 * to the old app as "number-1@g.us" and maps them back on the way out.
 */
final class GroupIds {
    private static final String MARK = "-1" + FunXmppServer.GROUP_SUFFIX;

    private GroupIds() {
    }

    static String toOld(String jid) {
        if (jid == null || !jid.endsWith(FunXmppServer.GROUP_SUFFIX)) {
            return jid;
        }
        String user = jid.substring(0, jid.length() - FunXmppServer.GROUP_SUFFIX.length());
        return user.indexOf('-') >= 0 ? jid : user + MARK;
    }

    static String toNew(String jid) {
        if (jid == null || !jid.endsWith(MARK)) {
            return jid;
        }
        String user = jid.substring(0, jid.length() - MARK.length());
        return user.indexOf('-') >= 0 ? jid : user + FunXmppServer.GROUP_SUFFIX;
    }

    /** The id an earlier bridge version used for {@code oldJid}, or null when there was none. */
    static String legacy(String oldJid) {
        String fresh = toNew(oldJid);
        return fresh != null && !fresh.equals(oldJid) ? fresh : null;
    }
}
