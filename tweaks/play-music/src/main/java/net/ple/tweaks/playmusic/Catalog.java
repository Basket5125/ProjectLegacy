package net.ple.tweaks.playmusic;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Songs, albums, artists and playlists of YouTube Music, with a small memory. */
final class Catalog {
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d\\d\\b");
    private static final int MAX_PLAYLIST = 1000;
    private static final int MAX_RECORDINGS = 2000;
    private final YouTube tube;
    private final Turns turns = new Turns();
    private final Map<String, Song> songs = memory(2000);
    private final Map<String, Page> pages = memory(40);

    /** The recording of a music video; an empty song when there is none. */
    private final Map<String, Song> recordings = memory(MAX_RECORDINGS);
    private final Object covers = new Object();
    private final File file;

    Catalog(YouTube tube, File file) {
        this.tube = tube;
        this.file = file;
        read();
    }

    private static <V> Map<String, V> memory(final int max) {
        return new LinkedHashMap<String, V>(16, 0.75f, true) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        };
    }

    /** Keeps a song seen in any answer, so that nothing has to be asked about it later. */
    private void remember(Song s) {
        synchronized (songs) {
            Song old = songs.get(s.videoId);
            // Rows of an album page carry no album and sometimes no artist; do not let them replace fuller ones.
            if (old == null || score(s) >= score(old)) {
                songs.put(s.videoId, s);
            }
        }
    }

    private static int score(Song s) {
        return (s.albumId.length() > 0 ? 4 : 0) + (s.durationSec > 0 ? 2 : 0) + (s.artistId.length() > 0 ? 1 : 0);
    }

    /** A song, or null when YouTube does not have it. */
    Song song(String videoId) throws IOException {
        synchronized (songs) {
            Song s = songs.get(videoId);
            if (s != null && s.durationSec > 0) {
                return s;
            }
        }
        for (Song s : tube.next(videoId, "").songs) {
            remember(s);
        }
        synchronized (songs) {
            return songs.get(videoId);
        }
    }

    Page search(String query, String filter) throws IOException {
        String key = "s:" + filter + query;
        synchronized (turns.of(key)) {
            Page p = cached(key);
            return p != null ? p : keep(key, tube.search(query, filter));
        }
    }

    Page album(String browseId) throws IOException {
        synchronized (turns.of(browseId)) {
            Page p = cached(browseId);
            if (p != null) {
                return p;
            }
            p = tube.browse(browseId, "");
            recordings(p);
            for (Song s : p.songs()) {
                s.album = p.title;
                s.albumId = browseId;
                if (s.artist.length() == 0) {
                    s.artist = p.artist;
                    s.artistId = p.artistId;
                }
                if (s.thumb.length() == 0) {
                    s.thumb = p.thumb;
                }
            }
            return keep(browseId, p);
        }
    }

    /**
     * An album page names the music video of a song if there is one, next to the length of the recording, so
     * the file and the length the app knows do not match. The album's own playlist has the recordings.
     */
    private void recordings(Page album) {
        boolean video = false;
        for (Song s : album.songs()) {
            video |= s.video;
        }
        if (!video || album.playlistId.length() == 0) {
            return;
        }
        try {
            useRecordings(album.songs(), playlist(album.playlistId).songs());
        } catch (IOException e) {
            // The videos still play.
        }
    }

    static void useRecordings(List<Song> album, List<Song> recordings) {
        if (album.size() != recordings.size()) {
            return; // Songs missing in one of them: no telling which belongs to which.
        }
        for (int i = 0; i < album.size(); i++) {
            Song s = album.get(i);
            Song r = recordings.get(i);
            if (s.video && !r.video && Math.abs(s.durationSec - r.durationSec) <= 2) {
                s.videoId = r.videoId;
                s.video = false;
            }
        }
    }

    Page artist(String channelId) throws IOException {
        synchronized (turns.of(channelId)) {
            Page p = cached(channelId);
            return p != null ? p : keep(channelId, tube.browse(channelId, ""));
        }
    }

    /** A page of lists that changes daily: asked for again after a few hours. */
    Page page(String browseId, String params) throws IOException {
        String key = browseId + "?" + params + "@" + System.currentTimeMillis() / (4 * 3600 * 1000L);
        synchronized (turns.of(key)) {
            Page p = cached(key);
            return p != null ? p : keep(key, tube.lists(browseId, params));
        }
    }

    /** What YouTube Music would play after a song, the song itself first. */
    List<Song> mix(String videoId) throws IOException {
        return queue(videoId, "RDAMVM" + videoId);
    }

    List<Song> queue(String videoId, String playlistId) throws IOException {
        List<Song> r = tube.next(videoId, playlistId).songs;
        for (Song s : r) {
            remember(s);
        }
        return r;
    }

    /** The first hundred songs of a list. */
    Page start(String browseId) throws IOException {
        String key = "start:" + browseId;
        synchronized (turns.of(key)) {
            Page p = cached(key);
            return p != null ? p : keep(key, tube.browse(browseId, ""));
        }
    }

    /** A whole playlist, up to 1000 songs. */
    Page playlist(String playlistId) throws IOException {
        String key = "VL" + playlistId;
        synchronized (turns.of(key)) {
            Page p = cached(key);
            if (p != null) {
                return p;
            }
            p = tube.browse(key, "");
            Page.Section list = p.mainList();
            Page.Section part = list;
            while (part != null && part.continuation.length() > 0 && list.items.size() < MAX_PLAYLIST) {
                part = tube.more(part, false);
                if (part.items.isEmpty()) {
                    break;
                }
                list.items.addAll(part.items);
            }
            return keep(key, p);
        }
    }

    /**
     * The list with the recording in place of each music video, which also brings the album and its cover. Only
     * recordings already found are used: looking for a whole list at once makes YouTube refuse everything for a while.
     */
    List<Song> withoutVideos(List<Song> list) {
        List<Song> r = new ArrayList<Song>();
        synchronized (recordings) {
            for (Song s : list) {
                Song found = s.video ? recordings.get(s.videoId) : s;
                if (found == null) {
                    r.add(s);
                } else if (found.videoId.length() > 0) {
                    r.add(found);
                }
            }
        }
        return r;
    }

    /** The cover of a music video's recording, or "". One search at a time, as the covers come into view. */
    String cover(String videoId) throws IOException {
        synchronized (covers) {
            Song s = song(videoId);
            return s == null ? "" : s.video ? recording(s).thumb : s.thumb;
        }
    }

    /** The song to play for an id: the recording when the id is a music video's and there is one. */
    String playable(String videoId) {
        Song s;
        synchronized (songs) {
            s = songs.get(videoId);
        }
        try {
            synchronized (recordings) {
                s = recordings.containsKey(videoId) ? recordings.get(videoId) : s;
            }
            s = s != null && s.video ? recording(s) : s;
        } catch (IOException e) {
            return videoId; // the video's own sound
        }
        return s == null || s.videoId.length() == 0 ? videoId : s.videoId;
    }

    private Song recording(Song video) throws IOException {
        synchronized (turns.of(video.videoId)) {
            synchronized (recordings) {
                if (recordings.containsKey(video.videoId)) {
                    return recordings.get(video.videoId);
                }
            }
            // not kept with the pages: a list of videos would push everything else out
            Song s = Match.choose(video, Match.by(video, tube.search(Match.query(video), YouTube.SONGS).songs()));
            s = s == null || s.video ? new Song() : s;
            synchronized (recordings) {
                recordings.put(video.videoId, s);
                if (s.videoId.length() > 0) {
                    write(Collections.singletonMap(video.videoId, s), true);
                }
            }
            return s;
        }
    }

    /** One line for each recording: the video's id and the song, tabs between. */
    private void read() {
        int lines = 0;
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                for (String line = in.readLine(); line != null; line = in.readLine()) {
                    lines++;
                    String[] f = line.split("\t", -1);
                    if (f.length == 9 && Song.isVideoId(f[0]) && Song.isVideoId(f[1]) && f[8].matches("\\d{1,6}")) {
                        Song s = new Song(f[1], f[2], f[3]);
                        s.artistId = f[4];
                        s.album = f[5];
                        s.albumId = f[6];
                        s.thumb = f[7];
                        s.durationSec = Integer.parseInt(f[8]);
                        recordings.put(f[0], s);
                        remember(s);
                    }
                }
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return; // none yet
        }
        if (lines > 2 * MAX_RECORDINGS) {
            write(recordings, false);
        }
    }

    private void write(Map<String, Song> some, boolean append) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Song> e : some.entrySet()) {
            Song s = e.getValue();
            if (s.videoId.length() > 0) {
                b.append(e.getKey());
                for (String f : new String[] {s.videoId, s.title, s.artist, s.artistId, s.album, s.albumId, s.thumb}) {
                    b.append('\t').append(f.replaceAll("[\t\r\n]", " "));
                }
                b.append('\t').append(s.durationSec).append('\n');
            }
        }
        try {
            FileOutputStream out = new FileOutputStream(file, append);
            try {
                out.write(b.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (IOException e) {
            // looked for again next time
        }
    }

    private Page cached(String key) {
        synchronized (pages) {
            return pages.get(key);
        }
    }

    private Page keep(String key, Page p) {
        for (Song s : p.songs()) {
            remember(s);
        }
        synchronized (pages) {
            pages.put(key, p);
        }
        return p;
    }

    static int year(String text) {
        Matcher m = YEAR.matcher(text);
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }

    static List<Item> items(Page p, int type) {
        List<Item> r = new ArrayList<Item>();
        for (Page.Section s : p.sections) {
            for (Item i : s.items) {
                if (i.type == type || type == Item.SONG && i.type == Item.VIDEO) {
                    r.add(i);
                }
            }
        }
        return r;
    }

    static String playlistId(Item i) {
        return i.playlistId.length() > 0 ? i.playlistId : i.browseId.startsWith("VL") ? i.browseId.substring(2) : "";
    }
}
