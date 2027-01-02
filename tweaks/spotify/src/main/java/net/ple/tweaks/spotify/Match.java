package net.ple.tweaks.spotify;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Finds the recording of a Spotify song among songs of YouTube Music. */
final class Match {
    static final int GOOD = 6;
    static final int FAIR = 3;
    /** What a title says about a picture or the kind of upload; songs of an album have none of it. */
    private static final java.util.regex.Pattern NOTE = java.util.regex.Pattern.compile(
            "\\b(official|video|videoclip|clip|visuali[sz]er|lyrics?|audio|mv|hd|hq|4k|teledysk|remix|live|cover|karaoke|"
            + "instrumental|acoustic|sped|slowed|nightcore|reverb|edit|version|mix)\\b");
    /** Words that make another recording of the same song. */
    private static final String[] KINDS = {"live", "remix", "cover", "karaoke", "instrumental", "acoustic", "sped",
        "slowed", "nightcore", "demo", "reverb", "8d", "tribute"};

    private Match() {
    }

    /** What to type into the search. */
    static String query(Song s) {
        String first = s.artist.split(", ")[0];
        return (s.title.replaceAll("(?i)\\s*[-(\\[][^-(\\[]*\\bremaster(ed)?\\b[^)\\]]*[)\\]]?", "") + " " + first).trim();
    }

    static String plain(String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.US), Normalizer.Form.NFD).replaceAll("\\p{M}+", "")
                .replace('ł', 'l').replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** The title without what stands in brackets, after a dash, or after "feat.". */
    private static String core(String title) {
        String c = plain(title.replaceAll("[(\\[].*?[)\\]]", " ").replaceAll("\\s-\\s.*$", "")
                .replaceAll("(?i)\\b(feat|ft)\\b.*$", ""));
        return c.length() == 0 ? plain(title) : c;
    }

    private static Set<String> words(String s) {
        return new HashSet<String>(Arrays.asList(plain(s).split(" ")));
    }

    static int score(Song wanted, Song found) {
        String a = core(wanted.title);
        String b = core(found.title);
        int score = a.equals(b) ? 4 : (" " + b + " ").contains(" " + a + " ") || (" " + a + " ").contains(" " + b + " ")
                ? 2 : -4;
        boolean artist = false;
        String there = " " + plain(found.artist + " " + found.title) + " ";
        for (String name : wanted.artist.split(", ")) {
            artist |= plain(name).length() > 0 && there.contains(" " + plain(name) + " ");
        }
        score += artist ? 3 : -3;
        if (wanted.durationSec > 0 && found.durationSec > 0) {
            int off = Math.abs(wanted.durationSec - found.durationSec);
            score += off <= 2 ? 4 : off <= 5 ? 2 : off <= 15 ? 0 : -4;
        }
        Set<String> mine = words(wanted.title + " " + wanted.album);
        Set<String> other = words(found.title);
        for (String k : KINDS) {
            if (other.contains(k) && !mine.contains(k) || words(wanted.title).contains(k) && !other.contains(k)) {
                score -= 4;
            }
        }
        return found.video ? score - 1 : score;
    }

    /** True for a recording whose title says no more than the wanted one: no "official video", no "remix". */
    static boolean bare(Song wanted, Song found) {
        java.util.regex.Matcher m = NOTE.matcher(plain(found.title));
        String own = " " + plain(wanted.title) + " ";
        while (m.find()) {
            if (!own.contains(" " + m.group() + " ")) {
                return false;
            }
        }
        return !found.video;
    }

    /**
     * Recordings with the bare title come first, then other recordings; a music video only when YouTube Music has
     * nothing else, because its sound is often longer or cut.
     */
    static Song choose(Song wanted, List<Song> found) {
        List<Song> bare = new java.util.ArrayList<Song>();
        List<Song> songs = new java.util.ArrayList<Song>();
        for (Song s : found) {
            if (bare(wanted, s)) {
                bare.add(s);
            }
            if (!s.video) {
                songs.add(s);
            }
        }
        Song s = best(wanted, bare, GOOD);
        s = s != null ? s : best(wanted, songs, GOOD);
        s = s != null ? s : best(wanted, songs, FAIR);
        return s != null ? s : best(wanted, found, FAIR);
    }

    /** The best of the list, or null when none reaches {@code least}. */
    static Song best(Song wanted, List<Song> found, int least) {
        Song best = null;
        int top = least - 1;
        for (Song s : found) {
            int score = s.videoId.length() == 0 ? Integer.MIN_VALUE : score(wanted, s);
            if (score > top) {
                top = score;
                best = s;
            }
        }
        return best;
    }
}
