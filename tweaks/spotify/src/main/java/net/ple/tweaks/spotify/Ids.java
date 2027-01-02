package net.ple.tweaks.spotify;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;

/**
 * YouTube ids inside Spotify ids. A Spotify id is 16 bytes; a video id and an album id carry 66 bits, a channel id
 * 128, so tracks, albums and artists need no table: the id says by itself what to ask YouTube for.
 */
final class Ids {
    private static final String B62 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    private static final String TRACK = "ytmtrac";
    private static final String ALBUM = "ytmalbu";
    /** The one-track album of a video that is on no album. */
    private static final String VIDEO_ALBUM = "ytmvide";
    /** An artist without a channel: the last nine bytes are a hash of the name, which {@link Store} knows. */
    private static final String NAMED = "ytmname";

    private Ids() {
    }

    static byte[] track(String videoId) {
        return small(TRACK, videoId);
    }

    static byte[] track(Song s) {
        return s.gid != null ? s.gid : track(s.videoId);
    }

    /** True for the ids made here, except those of channels, which look like any other. */
    static boolean own(byte[] gid) {
        return starts(gid, "ytm");
    }

    /** The id of an album, artist or playlist, or null for one Spotify has no screen for. */
    static byte[] of(Item i, Store store) {
        if (i.gid != null) {
            return i.gid;
        }
        if (i.type == Item.ALBUM) {
            return isAlbum(i.browseId) ? album(i.browseId) : null;
        }
        if (i.type == Item.ARTIST) {
            return isChannel(i.browseId) ? artist(i.browseId, i.title, store) : null;
        }
        return i.type == Item.PLAYLIST && Browse.playlistId(i).length() > 0
                ? playlist(Browse.playlistId(i), store) : null;
    }

    static String playlistUri(Item i, byte[] gid) {
        return "spotify:user:" + (i.owner.length() > 0 ? i.owner : Catalog.OWNER) + ":playlist:" + base62(gid);
    }

    /** The video id of a track, or "". */
    static String videoId(byte[] gid) {
        return isSmall(gid, TRACK) ? fromSmall(gid) : "";
    }

    static byte[] album(Song s) {
        if (s.albumGid != null) {
            return s.albumGid;
        }
        return s.albumId.length() == 17 && s.albumId.startsWith("MPREb_")
                ? album(s.albumId) : small(VIDEO_ALBUM, s.videoId);
    }

    static byte[] album(String browseId) {
        return small(ALBUM, browseId.substring("MPREb_".length()));
    }

    static boolean isAlbum(String browseId) {
        return browseId.length() == 17 && browseId.startsWith("MPREb_");
    }

    /** The browse id of an album, or "". */
    static String albumId(byte[] gid) {
        return isSmall(gid, ALBUM) ? "MPREb_" + fromSmall(gid) : "";
    }

    /** The video of a one-track album, or "". */
    static String albumVideo(byte[] gid) {
        return isSmall(gid, VIDEO_ALBUM) ? fromSmall(gid) : "";
    }

    static byte[] artist(String channelId, String name, Store names) {
        if (isChannel(channelId)) {
            return unbase64(channelId.substring(2), 16);
        }
        byte[] gid = Bytes.concat(Bytes.utf8(NAMED), Bytes.slice(sha1(name), 0, 9));
        names.put("n:" + Bytes.hex(gid), name);
        return gid;
    }

    static boolean isChannel(String id) {
        return id.length() == 24 && id.startsWith("UC");
    }

    /** The channel of an artist, or "" when only the name is known. */
    static String channelId(byte[] gid) {
        return starts(gid, NAMED) ? "" : "UC" + base64(gid, 22);
    }

    static byte[] playlist(String playlistId, Store store) {
        byte[] gid = Bytes.slice(sha1("playlist " + playlistId), 0, 16);
        store.put("p:" + Bytes.hex(gid), playlistId);
        return gid;
    }

    /**
     * Cover ids are 20 bytes: a letter for the size, "tm", a letter for the kind and the 16-byte id of what the
     * cover belongs to. The player asks by id alone, so every size needs an id of its own.
     */
    static byte[] cover(char kind, byte[] gid) {
        return Bytes.concat(new byte[] {MEDIUM, 't', 'm', (byte) kind}, gid);
    }

    static final byte SMALL = 'x';
    static final byte MEDIUM = 'y';
    static final byte LARGE = 'z';

    static byte[] sized(byte[] cover, byte size) {
        byte[] r = cover.clone();
        if (isCover(cover)) {
            r[0] = size;
        } else {
            // Spotify's own: bytes 2 to 5 are the kind of picture with its size
            String kind = Bytes.hex(Bytes.slice(cover, 0, 6));
            String[] sizes = kind.startsWith("ab67616d0000") ? new String[] {"4851", "1e02", "b273"}
                    : kind.startsWith("ab6761610000") ? new String[] {"f178", "5174", "e5eb"} : null;
            if (sizes != null) {
                System.arraycopy(Bytes.unhex(sizes[size - SMALL]), 0, r, 6, 2);
            }
        }
        return r;
    }

    static boolean isCover(byte[] id) {
        return id.length == 20 && id[0] >= SMALL && id[0] <= LARGE && id[1] == 't' && id[2] == 'm';
    }

    /** An answer has hundreds of these; BigInteger took most of a second for a queue on a phone of 2013. */
    static String base62(byte[] gid) {
        int[] n = new int[8];
        for (int i = 0; i < 8; i++) {
            n[i] = Bytes.u16(gid, i * 2);
        }
        char[] c = new char[22];
        for (int i = 21; i >= 0; i--) {
            int rest = 0;
            for (int k = 0; k < 8; k++) {
                int v = rest << 16 | n[k];
                n[k] = v / 62;
                rest = v % 62;
            }
            c[i] = B62.charAt(rest);
        }
        return new String(c);
    }

    static byte[] unbase62(String s) {
        int[] n = new int[8];
        for (int i = 0; i < s.length(); i++) {
            int carry = B62.indexOf(s.charAt(i));
            if (carry < 0) {
                throw new IllegalArgumentException("bad id");
            }
            for (int k = 7; k >= 0; k--) {
                int v = n[k] * 62 + carry;
                n[k] = v & 0xffff;
                carry = v >>> 16;
            }
        }
        byte[] r = new byte[16];
        for (int i = 0; i < 8; i++) {
            r[i * 2] = (byte) (n[i] >>> 8);
            r[i * 2 + 1] = (byte) n[i];
        }
        return r;
    }

    private static boolean starts(byte[] gid, String tag) {
        for (int i = 0; i < tag.length(); i++) {
            if (gid.length != 16 || gid[i] != tag.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSmall(byte[] gid, String tag) {
        return starts(gid, tag);
    }

    /** 7 bytes of tag and the 11 characters (66 bits) in the last 9 bytes. */
    private static byte[] small(String tag, String id) {
        return Bytes.concat(Bytes.utf8(tag), unbase64(id, 9));
    }

    private static String fromSmall(byte[] gid) {
        return base64(Bytes.slice(gid, 7, 9), 11);
    }

    private static byte[] unbase64(String s, int len) {
        byte[] r = new byte[len];
        int bits = 0;
        int n = 0;
        int at = 0;
        for (int i = 0; i < s.length(); i++) {
            int v = B64.indexOf(s.charAt(i));
            if (v < 0) {
                throw new IllegalArgumentException("bad id");
            }
            bits = bits << 6 | v;
            n += 6;
            if (n >= 8 && at < len) {
                n -= 8;
                r[at++] = (byte) (bits >> n);
            }
        }
        if (n > 0 && at < len) {
            r[at] = (byte) (bits << 8 - n);
        }
        return r;
    }

    private static String base64(byte[] b, int chars) {
        StringBuilder s = new StringBuilder(chars);
        for (int i = 0; i < chars; i++) {
            int bit = i * 6;
            int hi = b[bit / 8] & 0xff;
            int lo = bit / 8 + 1 < b.length ? b[bit / 8 + 1] & 0xff : 0;
            s.append(B64.charAt((hi << 8 | lo) >> 10 - bit % 8 & 63));
        }
        return s.toString();
    }

    static byte[] sha1(String s) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(Bytes.utf8(s));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e.toString());
        }
    }
}
