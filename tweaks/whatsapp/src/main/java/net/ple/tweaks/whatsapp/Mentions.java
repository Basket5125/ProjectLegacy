package net.ple.tweaks.whatsapp;

import java.io.ByteArrayOutputStream;
import java.text.Normalizer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.ple.tweaks.whatsapp.funxmpp.FunXmppWriter;

/**
 * Mentions in groups. A message carries them as "@" and a long number that means nothing to a reader; the old apps
 * know no mentions at all and show it as it is. So names go in on the way to the app, and numbers on the way out.
 */
final class Mentions {
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{L}\\p{N}_])@([0-9]{5,20})(?![\\p{L}\\p{N}_@])");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9](?:[ -]?[0-9]){5,18}");

    private Mentions() {
    }

    /** One member of a group. */
    static final class Person {
        /** As the engine writes it, without a device: "123@lid" or "48123@s.whatsapp.net". */
        final String jid;
        /** Name in the address book or the one the person chose; may be null. */
        final String name;
        /** Full international number, digits only, or null. */
        final String phone;

        Person(String jid, String name, String phone) {
            this.jid = jid;
            String n = name == null ? "" : name.replaceFirst("^[~@\\s]+", "").trim();
            this.name = n.length() == 0 || n.matches("[+0-9 .()-]+") ? null : n;
            this.phone = phone;
        }

        String user() {
            return jid.substring(0, jid.indexOf('@'));
        }
    }

    /** True if {@code text} mentions a number that {@code names} does not know. */
    static boolean unknown(String text, Map<String, String> names) {
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            if (!names.containsKey(m.group(1))) {
                return true;
            }
        }
        return false;
    }

    /** {@code text} with names for the numbers it mentions; {@code names} maps the number to what to show. */
    static String show(String text, Map<String, String> names) {
        Matcher m = NUMBER.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String name = names.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(name == null ? m.group() : "@" + name));
        }
        return m.appendTail(out).toString();
    }

    /**
     * The message (protobuf) for a text in which somebody is mentioned: "@" and a member's name, the first word of
     * it if only one member has that, or the phone number, with or without the country code. Null if nobody is.
     */
    static byte[] message(String text, List<Person> people) {
        StringBuilder out = new StringBuilder();
        Set<String> mentioned = new LinkedHashSet<String>();
        String folded = fold(text);
        int at = 0;
        while (at < text.length()) {
            if (text.charAt(at) == '@' && (at == 0 || !word(text.charAt(at - 1)))) {
                Object[] hit = find(text, folded, at + 1, people);
                if (hit != null) {
                    Person p = (Person) hit[0];
                    out.append('@').append(p.user());
                    mentioned.add(p.jid);
                    at = (Integer) hit[1];
                    continue;
                }
            }
            out.append(text.charAt(at++));
        }
        return mentioned.isEmpty() ? null : encode(out.toString(), mentioned);
    }

    /** Who is meant at {@code from}: {person, where the mention ends}; null when nobody or not clear who. */
    private static Object[] find(String text, String folded, int from, List<Person> people) {
        Person best = null;
        int length = 0;
        boolean twice = false;
        for (Person p : people) {
            if (p.name != null && p.name.length() >= length && folded.startsWith(fold(p.name), from)
                    && ends(text, from + p.name.length())) {
                twice = best != null && p.name.length() == length && !p.jid.equals(best.jid);
                best = p;
                length = p.name.length();
            }
        }
        if (best == null) {
            Matcher m = PHONE.matcher(text);
            if (m.find(from) && m.start() == from && ends(text, m.end())) {
                String digits = m.group().replaceAll("[^0-9]", "").replaceFirst("^0+", "");
                for (Person p : people) {
                    if (p.phone != null && (p.phone.equals(digits) || digits.length() >= 7 && p.phone.endsWith(digits))) {
                        twice |= best != null;
                        best = p;
                        length = m.end() - from;
                    }
                }
            }
        }
        if (best == null) {
            int end = from;
            while (end < text.length() && word(text.charAt(end))) {
                end++;
            }
            String first = folded.substring(from, end);
            for (Person p : people) {
                if (first.length() >= 2 && p.name != null && fold(p.name).split("[^\\p{L}\\p{N}_]", 2)[0].equals(first)) {
                    twice |= best != null;
                    best = p;
                    length = first.length();
                }
            }
        }
        return best == null || twice ? null : new Object[] {best, from + length};
    }

    private static boolean ends(String text, int at) {
        return at >= text.length() || !word(text.charAt(at));
    }

    private static boolean word(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /** Lower case without accents, character for character, so positions stay the same. */
    static String fold(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if (c == '\u0142') { // Polish l with a stroke does not decompose.
                c = 'l';
            } else if (c > 127 && !Character.isSurrogate(c)) {
                c = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
            }
            out.append(c);
        }
        return out.toString();
    }

    /** Message.extendedTextMessage (6) with text (1) and contextInfo (17), which lists the mentioned (15). */
    private static byte[] encode(String text, Collection<String> jids) {
        ByteArrayOutputStream context = new ByteArrayOutputStream();
        for (String jid : jids) {
            put(context, 15, FunXmppWriter.utf8(jid));
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        put(body, 1, FunXmppWriter.utf8(text));
        put(body, 17, context.toByteArray());
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        put(message, 6, body.toByteArray());
        return message.toByteArray();
    }

    private static void put(ByteArrayOutputStream out, int field, byte[] value) {
        for (int v : new int[] {field << 3 | 2, value.length}) {
            for (; v > 127; v >>>= 7) {
                out.write(v & 127 | 128);
            }
            out.write(v);
        }
        out.write(value, 0, value.length);
    }
}
