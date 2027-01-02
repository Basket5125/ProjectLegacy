package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tracks, albums, artists and playlists of YouTube Music by their Spotify ids, with a small memory. */
final class Catalog {
    /** The made-up user who owns YouTube's playlists. */
    static final String OWNER = "youtubemusic";
    private static final Pattern YEAR = Pattern.compile("\\b(19|20)\\d\\d\\b");
    private static final Pattern SIZE = Pattern.compile("=(w\\d+-h\\d+|s\\d+)[^/]*$");
    final YouTube tube;
    final Store store;
    private final Map<String, Song> songs = memory(3000);
    private final Map<String, Page> pages = memory(40);

    Catalog(YouTube tube, Store store) {
        this.tube = tube;
        this.store = store;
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

    /** Keeps a song seen in any answer, so its metadata needs no request of its own. */
    void remember(Song s) {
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

    /** A song seen before, or null; never asks YouTube. */
    Song known(String videoId) {
        synchronized (songs) {
            return songs.get(videoId);
        }
    }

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
        Page p = cached("s:" + filter + query);
        return p != null ? p : keep("s:" + filter + query, tube.search(query, filter));
    }

    Page album(String browseId) throws IOException {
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
            remember(s);
        }
        store.put("k:" + browseId, String.valueOf(p.songs().size()));
        return keep(browseId, p);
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
        Page p = cached(channelId);
        return p != null ? p : keep(channelId, tube.browse(channelId, ""));
    }

    private final Object lists = new Object();

    /** A page of lists that changes daily: asked for again after a few hours. */
    Page page(String browseId, String params) throws IOException {
        String key = browseId + "?" + params + "@" + System.currentTimeMillis() / (4 * 3600 * 1000L);
        Page p = cached(key);
        if (p != null) {
            return p;
        }
        // One at a time: the app asks for the pictures of all genres at once.
        synchronized (lists) {
            p = cached(key);
            return p != null ? p : keep(key, tube.lists(browseId, params));
        }
    }

    /** What YouTube Music would play after a song. */
    List<Song> mix(String videoId) throws IOException {
        String key = "mix:" + videoId;
        Page p = cached(key);
        if (p == null) {
            p = new Page();
            Page.Section list = new Page.Section();
            for (Song s : tube.next(videoId, "RDAMVM" + videoId).songs) {
                list.items.add(Item.ofSong(s));
            }
            p.sections.add(list);
            keep(key, p);
        }
        return p.songs();
    }

    /** The number of songs of an album, or -1 when it was never looked at. */
    int songCount(String browseId) {
        String n = store.get("k:" + browseId);
        return n.length() == 0 ? -1 : Integer.parseInt(n);
    }

    /** The channel of an artist known by name only (album search results carry no link), or "". */
    String findArtist(byte[] gid) throws IOException {
        String name = store.get("n:" + Bytes.hex(gid));
        String channel = store.get("a:" + Bytes.hex(gid));
        if (channel.length() == 0 && name.length() > 0) {
            for (Item i : items(search(name, YouTube.ARTISTS), Item.ARTIST)) {
                if (Ids.isChannel(i.browseId)) {
                    channel = i.browseId;
                    store.put("a:" + Bytes.hex(gid), channel);
                    break;
                }
            }
        }
        return channel;
    }

    /** A whole playlist (up to 1000 songs). */
    Page playlist(String playlistId) throws IOException {
        Page p = cached("VL" + playlistId);
        if (p != null) {
            return p;
        }
        p = tube.browse("VL" + playlistId, "");
        Page.Section list = p.mainList();
        Page.Section part = list;
        while (part != null && part.continuation.length() > 0 && list.items.size() < 1000) {
            part = tube.more(part, false);
            if (part.items.isEmpty()) {
                break;
            }
            list.items.addAll(part.items);
        }
        for (Song s : p.songs()) {
            remember(s);
        }
        return keep("VL" + playlistId, p);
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

    static int year(Page album) {
        Matcher m = YEAR.matcher(album.subtitle + " " + album.secondSubtitle);
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }

    static int year(Item album) {
        Matcher m = YEAR.matcher(album.subtitle);
        return m.find() ? Integer.parseInt(m.group()) : 0;
    }

    byte[] artistGid(Song s) {
        return Ids.artist(s.artistId, s.artist, store);
    }

    /** The cover id of something whose picture is at {@code url}, or null without one. */
    byte[] cover(char kind, byte[] gid, String url) {
        if (url.length() == 0) {
            return null;
        }
        byte[] id = Ids.cover(kind, gid);
        store.put("c:" + Bytes.hex(id), url);
        return id;
    }

    byte[] cover(Song s) {
        return cover('a', Ids.album(s), s.thumb);
    }

    /** Where the picture of a cover id is; "" when there is none. */
    String coverUrl(byte[] sized) throws IOException {
        if (!Ids.isCover(sized)) {
            return "";
        }
        int size = sized[0] == Ids.SMALL ? 64 : sized[0] == Ids.LARGE ? 640 : 300;
        byte[] id = Ids.sized(sized, Ids.MEDIUM);
        String url = store.get("c:" + Bytes.hex(id));
        if (url.length() == 0) {
            byte[] gid = Bytes.slice(id, 4, 16);
            if (id[3] == 'a') {
                String album = Ids.albumId(gid);
                if (album.length() > 0) {
                    url = album(album).thumb;
                } else {
                    Song s = song(Ids.albumVideo(gid));
                    url = s == null ? "" : s.thumb;
                }
            } else if (id[3] == 'r' && Ids.channelId(gid).length() > 0) {
                url = artist(Ids.channelId(gid)).thumb;
            } else if (id[3] == 'p' && store.get("p:" + Bytes.hex(gid)).length() > 0) {
                url = playlist(store.get("p:" + Bytes.hex(gid))).thumb;
            }
        }
        Matcher m = SIZE.matcher(url);
        return m.find() ? url.substring(0, m.start()) + "=w" + size + "-h" + size + "-l90-rj" : url;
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
}
