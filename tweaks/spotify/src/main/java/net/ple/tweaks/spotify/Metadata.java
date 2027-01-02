package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.List;

/** Builds the "spotify.metadata.proto" messages (version 3) the native core stores its catalogue from. */
final class Metadata {
    /** AudioFile.Format of the Ogg Vorbis files. */
    static final int OGG_96 = 0;
    static final int OGG_160 = 1;
    static final int OGG_320 = 2;
    static final int LAYOUT = 1;
    private final Catalog catalog;

    Metadata(Catalog catalog) {
        this.catalog = catalog;
    }

    /** The answer for one entity, or null when YouTube does not know it. */
    byte[] entity(String kind, byte[] gid) throws IOException {
        Proto p = "track".equals(kind) ? track(gid) : "album".equals(kind) ? album(gid)
                : "artist".equals(kind) ? artist(gid) : null;
        return p == null ? null : p.build();
    }

    private Proto track(byte[] gid) throws IOException {
        if (catalog.spotify != null && !Ids.own(gid)) {
            Song s = catalog.spotify.song(gid);
            return s == null ? null : track(s, 0, true);
        }
        String id = Ids.videoId(gid);
        Song s = id.length() == 0 ? null : catalog.song(id);
        return s == null ? null : track(s, 0, true);
    }

    private Proto track(Song s, int number, boolean withAlbum) {
        Proto t = new Proto().bytes(1, Ids.track(s)).str(2, s.title);
        if (withAlbum) {
            t.msg(3, albumHead(Ids.album(s), s.album.length() > 0 ? s.album : s.title, catalog.artistGid(s),
                    s.artist, s.albumArtists, catalog.cover(s)));
        }
        artists(t, 4, s.artists, catalog.artistGid(s), s.artist);
        if (number > 0) {
            t.snum(5, number).snum(6, 1);
        }
        t.snum(7, lengthMs(s)).snum(8, 50);
        return t.msg(12, new Proto().bytes(1, audioFile(Ids.track(s), OGG_320)).num(2, OGG_320))
                .msg(12, new Proto().bytes(1, audioFile(Ids.track(s), OGG_160)).num(2, OGG_160))
                .msg(12, new Proto().bytes(1, audioFile(Ids.track(s), OGG_96)).num(2, OGG_96));
    }

    /** The length of the file once it is known; a music video is often longer or shorter than what its row says. */
    private long lengthMs(Song s) {
        String video = s.gid == null ? s.videoId : catalog.store.get(Catalog.MATCH + Bytes.hex(s.gid));
        String samples = catalog.store.get("d:" + video);
        return samples.length() > 0 ? Long.parseLong(samples) * 1000 / OggLayout.RATE : s.durationSec * 1000L;
    }

    /**
     * Audio file ids are 20 bytes: the track id, the version of {@link OggLayout} and the format. The app keeps songs
     * by this id, so a new layout needs a new version.
     */
    static byte[] audioFile(byte[] track, int format) {
        return Bytes.concat(track, Bytes.be32(LAYOUT << 8 | format));
    }

    private static Proto artistHead(byte[] gid, String name) {
        return new Proto().bytes(1, gid).str(2, name);
    }

    private static void artists(Proto to, int field, List<byte[]> several, byte[] gid, String name) {
        for (byte[] a : several) {
            to.bytes(field, a);
        }
        if (several.isEmpty()) {
            to.msg(field, artistHead(gid, name));
        }
    }

    private Proto albumHead(byte[] gid, String name, byte[] artistGid, String artist, List<byte[]> artists,
            byte[] cover) {
        Proto a = new Proto().bytes(1, gid).str(2, name);
        artists(a, 3, artists, artistGid, artist);
        a.num(4, 1);
        if (cover != null) {
            images(a, 9, cover);
        }
        return a;
    }

    /** Sizes as {Image.Size, pixels, letter in the id}. */
    private static final int[][] SIZES = {{0, 300, Ids.MEDIUM}, {1, 64, Ids.SMALL}, {2, 640, Ids.LARGE}};

    /** The pictures twice: one by one, and as the group in field 17 that newer apps read. */
    private static void images(Proto to, int field, byte[] id) {
        Proto group = new Proto();
        for (int[] s : SIZES) {
            Proto image = new Proto().bytes(1, Ids.sized(id, (byte) s[2])).num(2, s[0]).snum(3, s[1]).snum(4, s[1]);
            to.msg(field, image);
            group.msg(1, image);
        }
        to.msg(17, group);
    }

    private Proto album(byte[] gid) throws IOException {
        String video = Ids.albumVideo(gid);
        if (video.length() > 0) {
            Song s = catalog.song(video);
            return s == null ? null : albumHead(gid, s.title, catalog.artistGid(s), s.artist, s.albumArtists,
                            catalog.cover(s))
                    .msg(11, new Proto().snum(1, 1).msg(3, track(s, 1, false)));
        }
        String id = Ids.albumId(gid);
        boolean spotify = catalog.spotify != null && !Ids.own(gid);
        if (id.length() == 0 && !spotify) {
            return null;
        }
        if (spotify) {
            return spotifyAlbum(gid);
        }
        Page p = catalog.album(id);
        List<Song> songs = p.songs();
        if (songs.isEmpty()) {
            return null;
        }
        String artist = p.artist.length() > 0 ? p.artist : songs.get(0).artist;
        String artistId = p.artist.length() > 0 ? p.artistId : songs.get(0).artistId;
        Proto a = albumHead(gid, p.title, Ids.artist(artistId, artist, catalog.store), artist, p.artists,
                catalog.cover('a', gid, p.thumb));
        int year = Catalog.year(p);
        if (year > 0) {
            a.msg(6, new Proto().snum(1, year));
        }
        Proto disc = new Proto().snum(1, 1);
        int n = 0;
        for (Song s : songs) {
            disc.msg(3, track(s, ++n, false));
        }
        return a.msg(11, disc);
    }

    /** Spotify names the songs of an album by their ids alone; the app asks about them when it shows the album. */
    private Proto spotifyAlbum(byte[] gid) throws IOException {
        Page p = catalog.spotify.cover(gid);
        List<byte[]> songs = catalog.spotify.tracks(gid);
        if (p == null || p.artistGid == null || songs.isEmpty()) {
            return null;
        }
        Proto a = albumHead(gid, p.title, p.artistGid, p.artist, p.artists, catalog.cover('a', gid, p.thumb));
        int year = Catalog.year(p);
        if (year > 0) {
            a.msg(6, new Proto().snum(1, year));
        }
        Proto disc = new Proto().snum(1, 1);
        for (byte[] s : songs) {
            disc.msg(3, new Proto().bytes(1, s));
        }
        return a.msg(11, disc);
    }

    private Proto artist(byte[] gid) throws IOException {
        Proto known = catalog.spotify == null || Ids.own(gid) ? null : catalog.spotify.artistEntry(gid);
        if (known != null) {
            return known;
        }
        String channel = Ids.channelId(gid);
        if (channel.length() == 0) {
            String name = catalog.store.get("n:" + Bytes.hex(gid));
            return name.length() == 0 ? null : artistHead(gid, name);
        }
        Page p = catalog.artist(channel);
        if (p.title.length() == 0) {
            return null;
        }
        Proto a = artistHead(gid, p.title);
        List<Song> top = p.songs();
        if (!top.isEmpty()) {
            Proto t = new Proto().str(1, "SE");
            for (Song s : top) {
                t.msg(2, new Proto().bytes(1, Ids.track(s)));
            }
            a.msg(4, t);
        }
        for (Item i : Catalog.items(p, Item.ALBUM)) {
            byte[] album = Ids.of(i, catalog.store);
            if (album != null) {
                a.msg(5, new Proto().msg(1, new Proto().bytes(1, album)));
            }
        }
        byte[] portrait = catalog.cover('r', gid, p.thumb);
        if (portrait != null) {
            images(a, 11, portrait);
        }
        return a;
    }
}
