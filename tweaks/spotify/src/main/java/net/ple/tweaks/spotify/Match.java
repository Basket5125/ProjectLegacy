package net.ple.tweaks.spotify;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Finds the recording of a Spotify song among songs of YouTube Music. */
final class Match {
    static final int GOOD = 6;
    static final int FAIR = 3;
    /** What a title says about a picture or the kind of upload; songs of an album have none of it. */
    private static final Pattern NOTE = Pattern.compile(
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

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern OTHER = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern BRACKETS = Pattern.compile("[(\\[].*?[)\\]]");
    private static final Pattern DASH = Pattern.compile("\\s-\\s.*$");
    private static final Pattern FEAT = Pattern.compile("(?i)\\b(feat|ft)\\b.*$");

    static String plain(String s) {
        String lower = s.toLowerCase(Locale.US);
        StringBuilder b = new StringBuilder(lower.length());
        boolean gap = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c > 127) {
                return OTHER.matcher(MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("")
                        .replace('\u0142', 'l')).replaceAll(" ").trim();
            }
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9') {
                if (gap && b.length() > 0) {
                    b.append(' ');
                }
                gap = false;
                b.append(c);
            } else {
                gap = true;
            }
        }
        return b.toString();
    }

    /** The title without what stands in brackets, after a dash, or after "feat.". */
    private static String core(String title) {
        String c = plain(FEAT.matcher(DASH.matcher(BRACKETS.matcher(title).replaceAll(" ")).replaceAll(""))
                .replaceAll(""));
        return c.length() == 0 ? plain(title) : c;
    }

    private static boolean has(String padded, String word) {
        return padded.contains(" " + word + " ");
    }

    static int score(Song wanted, Song found) {
        return new Wanted(wanted).score(found);
    }

    /** The song that is looked for, its names taken apart once for all candidates. */
    private static final class Wanted {
        private final Song song;
        private final String core;
        private final String title;
        private final String all;
        private final List<String> artists = new java.util.ArrayList<String>();

        Wanted(Song s) {
            song = s;
            core = core(s.title);
            title = " " + plain(s.title) + " ";
            all = title + plain(s.album) + " ";
            for (String name : s.artist.split(", ")) {
                if (plain(name).length() > 0) {
                    artists.add(plain(name));
                }
            }
        }

        int score(Song found) {
            String b = core(found.title);
            String other = " " + plain(found.title) + " ";
            int score = core.equals(b) ? 4 : has(" " + b + " ", core) || has(" " + core + " ", b) ? 2 : -4;
            boolean artist = false;
            String there = " " + plain(found.artist) + other;
            for (String name : artists) {
                artist |= has(there, name);
            }
            score += artist ? 3 : -3;
            if (song.durationSec > 0 && found.durationSec > 0) {
                int off = Math.abs(song.durationSec - found.durationSec);
                score += off <= 2 ? 4 : off <= 5 ? 2 : off <= 15 ? 0 : -4;
            }
            for (String k : KINDS) {
                if (has(other, k) ? !has(all, k) : has(title, k)) {
                    score -= 4;
                }
            }
            return found.video ? score - 1 : score;
        }

        /** True for a recording whose title says no more than the wanted one: no "official video", no "remix". */
        boolean bare(Song found) {
            if (found.video) {
                return false;
            }
            java.util.regex.Matcher m = NOTE.matcher(plain(found.title));
            while (m.find()) {
                if (!has(title, m.group())) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Recordings with the bare title come first, then other recordings; a music video only when YouTube Music has
     * nothing else, because its sound is often longer or cut.
     */
    static Song choose(Song wanted, List<Song> found) {
        Wanted w = new Wanted(wanted);
        // for each group the best song and its score
        Song[] best = new Song[3];
        int[] top = {FAIR - 1, FAIR - 1, FAIR - 1};
        for (Song s : found) {
            if (s.videoId.length() == 0) {
                continue;
            }
            int score = w.score(s);
            boolean[] in = {score > top[0] && w.bare(s), !s.video, true};
            for (int g = 0; g < 3; g++) {
                if (in[g] && score > top[g]) {
                    top[g] = score;
                    best[g] = s;
                }
            }
        }
        return best[0] != null && top[0] >= GOOD ? best[0] : best[1] != null ? best[1] : best[2];
    }

    /** The best of the list, or null when none reaches {@code least}. */
    static Song best(Song wanted, List<Song> found, int least) {
        Wanted w = new Wanted(wanted);
        Song best = null;
        int top = least - 1;
        for (Song s : found) {
            int score = s.videoId.length() == 0 ? Integer.MIN_VALUE : w.score(s);
            if (score > top) {
                top = score;
                best = s;
            }
        }
        return best;
    }
}
