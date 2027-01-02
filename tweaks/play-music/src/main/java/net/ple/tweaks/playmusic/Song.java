package net.ple.tweaks.playmusic;

/** One playable track (a YouTube video id with music metadata). */
final class Song {
    public String videoId = "";
    public String title = "";
    /** Display string of all artists, comma separated. */
    public String artist = "";
    public String artistId = "";
    public String album = "";
    public String albumId = "";
    public int durationSec;
    public String thumb = "";
    /** A music video (OMV/UGC) rather than an audio track (ATV). */
    public boolean video;

    public Song() { }

    public Song(String videoId, String title, String artist) {
        this.videoId = videoId == null ? "" : videoId;
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
    }

    /** "Artist • Album" or whichever part is known. */
    public String subtitle() {
        if (artist.length() > 0 && album.length() > 0) return artist + " • " + album;
        return artist.length() > 0 ? artist : album;
    }

    public static boolean isVideoId(String id) {
        if (id == null || id.length() != 11) return false;
        for (int i = 0; i < 11; i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_';
            if (!ok) return false;
        }
        return true;
    }
}
