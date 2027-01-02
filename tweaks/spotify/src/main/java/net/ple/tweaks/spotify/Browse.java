package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The "Browse" screen (api.tunigo.com, "/v3/space/…"), from YouTube Music's home, new releases, moods and charts. */
final class Browse {
    static final String TOP_LISTS = "toplists";
    private final Catalog catalog;

    Browse(Catalog catalog) {
        this.catalog = catalog;
    }

    /** One page of a "space": {numItems, params {start}, items [{playlist|release|genre|artist: {…}}]}. */
    JSONObject space(String name, int page, int perPage) throws IOException, JSONException {
        JSONArray all = new JSONArray();
        if ("featured-playlists".equals(name)) {
            for (Item i : Catalog.items(catalog.page("FEmusic_home", ""), Item.PLAYLIST)) {
                put(all, "playlist", playlist(i));
            }
        } else if ("new-releases".equals(name)) {
            for (Item i : Catalog.items(catalog.page("FEmusic_new_releases_albums", ""), Item.ALBUM)) {
                if (Ids.isAlbum(i.browseId)) {
                    byte[] gid = Ids.album(i.browseId);
                    put(all, "release", new JSONObject().put("albumName", i.title)
                            .put("uri", "spotify:album:" + Ids.base62(gid)).put("artistName", i.subtitle.substring(i.subtitle.lastIndexOf('•') + 1).trim())
                            .put("image", id(catalog.cover('a', gid, i.thumb))));
                }
            }
        } else if ("new-releases-header".equals(name)) {
            // one playlist above the list of albums
            for (Item i : Catalog.items(catalog.search("new releases", YouTube.PLAYLISTS), Item.PLAYLIST)) {
                if (all.length() == 0) {
                    put(all, "playlist", playlist(i));
                }
            }
        } else if ("trending-artists".equals(name)) {
            for (Item i : artists()) {
                if (Ids.isChannel(i.browseId)) {
                    byte[] gid = Ids.artist(i.browseId, i.title, catalog.store);
                    put(all, "artist", new JSONObject().put("name", i.title)
                            .put("uri", "spotify:artist:" + Ids.base62(gid))
                            .put("imageUrl", picture(catalog.cover('r', gid, i.thumb))));
                }
            }
        } else if ("genres".equals(name)) {
            put(all, "genre", genre(TOP_LISTS, "Top lists"));
            for (Item g : genres()) {
                put(all, "genre", genre(genreId(g.title), g.title));
            }
        } else {
            for (Item i : genreLists(name)) {
                put(all, "playlist", playlist(i));
            }
        }
        int start = Math.max(0, page) * perPage;
        JSONArray items = new JSONArray();
        for (int i = start; i < all.length() && i < start + perPage; i++) {
            items.put(all.get(i));
        }
        return new JSONObject().put("numItems", items.length()).put("params", new JSONObject().put("start", start))
                .put("items", items);
    }

    private static void put(JSONArray to, String kind, JSONObject o) throws JSONException {
        if (o != null) {
            to.put(new JSONObject().put(kind, o));
        }
    }

    /** The app puts the address of its picture server in front of these. */
    private static String id(byte[] cover) {
        return cover == null ? "" : Bytes.hex(cover);
    }

    /** YouTube has no pictures of genres: the cover of the first playlist stands for each. */
    byte[] genrePicture(String id) throws IOException {
        for (Item i : genreLists(id)) {
            byte[] cover = playlistId(i).length() == 0 ? null
                    : catalog.cover('p', Ids.playlist(playlistId(i), catalog.store), i.thumb);
            if (cover != null) {
                return cover;
            }
        }
        throw new IOException("no picture for " + id);
    }

    private static JSONObject genre(String id, String name) throws JSONException {
        String picture = "http://o.scdn.co/genre/" + id;
        return new JSONObject().put("id", id).put("templateName", id).put("name", name)
                .put("iconUrl", picture).put("iconImageUrl", picture).put("moodImageUrl", picture);
    }

    private JSONObject playlist(Item i) throws JSONException {
        String id = playlistId(i);
        if (id.length() == 0) {
            return null;
        }
        byte[] gid = Ids.playlist(id, catalog.store);
        catalog.store.put("pn:" + Ids.base62(gid), i.title);
        return new JSONObject().put("title", i.title).put("description", i.subtitle)
                .put("uri", "spotify:user:" + Catalog.OWNER + ":playlist:" + Ids.base62(gid))
                .put("image", id(catalog.cover('p', gid, i.thumb))).put("numSubscribers", 0);
    }

    static String playlistId(Item i) {
        return i.playlistId.length() > 0 ? i.playlistId : i.browseId.startsWith("VL") ? i.browseId.substring(2) : "";
    }

    /** These screens load pictures over plain HTTP, from the host this tweak answers for. */
    static String picture(byte[] cover) {
        return cover == null ? "" : "http://o.scdn.co/300/" + Bytes.hex(cover);
    }

    List<Item> genres() throws IOException {
        return Catalog.items(catalog.page("FEmusic_moods_and_genres", ""), Item.NAV);
    }

    List<Item> artists() throws IOException {
        return Catalog.items(catalog.page("FEmusic_charts", ""), Item.ARTIST);
    }

    /** "Dance & electronic" is "dance-electronic". */
    static String genreId(String title) {
        return title.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }

    Item genre(String id) throws IOException {
        for (Item g : genres()) {
            if (genreId(g.title).equals(id)) {
                return g;
            }
        }
        return null;
    }

    List<Item> genreLists(String id) throws IOException {
        if (TOP_LISTS.equals(id)) {
            return Catalog.items(catalog.page("FEmusic_charts", ""), Item.PLAYLIST);
        }
        Item g = genre(id);
        return g == null ? new ArrayList<Item>()
                : Catalog.items(catalog.page(g.browseId, g.params), Item.PLAYLIST);
    }
}
