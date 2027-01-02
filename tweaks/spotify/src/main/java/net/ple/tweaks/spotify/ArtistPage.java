package net.ple.tweaks.spotify;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The artist screen ("hm://artist/v1/<id>/android"), from the artist's page on YouTube Music. */
final class ArtistPage {
    /** The app reads the number as an int and shows no page when it does not fit; some songs have been played more often. */
    private static final long MAX_PLAYS = Integer.MAX_VALUE;
    private static final long COUNT_MS = 3000;
    private final Catalog catalog;
    private final ExecutorService parts;

    ArtistPage(Catalog catalog, ExecutorService parts) {
        this.catalog = catalog;
        this.parts = parts;
    }

    JSONObject json(byte[] gid) throws IOException, JSONException {
        Page mine = catalog.spotify == null || Ids.own(gid) ? null : catalog.spotify.artist(gid);
        String channel = mine != null ? "-" : Ids.channelId(gid);
        if (channel.length() == 0) {
            channel = catalog.findArtist(gid);
        }
        if (channel.length() == 0) {
            return null;
        }
        Page p = mine != null ? mine : catalog.artist(channel);
        if (p.title.length() == 0) {
            return null;
        }
        String uri = "spotify:artist:" + Ids.base62(gid);
        byte[] portrait = catalog.cover('r', gid, p.thumb);
        JSONArray albums = new JSONArray();
        JSONArray singles = new JSONArray();
        JSONArray compilations = new JSONArray();
        JSONArray guest = new JSONArray();
        JSONArray related = new JSONArray();
        List<List<Item>> lists = lists(p);
        count(lists);
        for (int n = 0; n < lists.size(); n++) {
            String title = p.sections.get(n).title;
            JSONArray releases = title.startsWith("Single") ? singles : title.equals(Spotify.GROUPS[2]) ? compilations
                    : title.equals(Spotify.GROUPS[3]) ? guest : albums;
            for (Item i : lists.get(n)) {
                byte[] other = Ids.of(i, catalog.store);
                if (other != null && i.type == Item.ALBUM) {
                    releases.put(release(i, other));
                } else if (other != null && i.type == Item.ARTIST) {
                    related.put(info(other, i.title, catalog.cover('r', other, i.thumb)));
                }
            }
        }
        JSONArray top = new JSONArray();
        List<Song> songs = p.songs();
        for (Song s : songs) {
            Long plays = p.plays.get(Screens.track(s));
            top.put(new JSONObject().put("uri", Screens.track(s)).put("name", s.title)
                    .put("playcount", plays == null ? 0 : (int) Math.min(MAX_PLAYS, plays)));
        }
        JSONObject o = new JSONObject().put("uri", uri).put("info", info(gid, p.title, portrait))
                .put("gallery", new JSONObject().put("images", images(portrait)))
                .put("top_tracks", new JSONObject().put("tracks", top))
                .put("upcoming_concerts", new JSONObject().put("concerts", new JSONArray()))
                .put("related_artists", new JSONObject().put("artists", related))
                .put("biography", new JSONObject().put("text", p.description))
                .put("releases", new JSONObject().put("albums", releases(albums)).put("singles", releases(singles))
                        .put("appears_on", releases(guest)).put("compilations", releases(compilations)));
        if (portrait != null) {
            o.put("header_image", new JSONObject().put("image", image(portrait)).put("offset", 0));
        }
        if (albums.length() > 0) {
            o.put("latest_release", albums.getJSONObject(0));
        }
        return o;
    }

    /** The items of each section; of long album lists all of them, not only the ten on the artist's page. */
    private List<List<Item>> lists(Page p) {
        List<Future<List<Item>>> asked = new ArrayList<Future<List<Item>>>();
        for (final Page.Section s : p.sections) {
            boolean albums = !s.items.isEmpty() && s.items.get(0).type == Item.ALBUM && s.moreBrowseId.length() > 0;
            asked.add(!albums ? null : parts.submit(new Callable<List<Item>>() {
                public List<Item> call() throws IOException {
                    return Catalog.items(catalog.page(s.moreBrowseId, s.moreParams), Item.ALBUM);
                }
            }));
        }
        List<List<Item>> r = new ArrayList<List<Item>>();
        for (int i = 0; i < asked.size(); i++) {
            List<Item> all = asked.get(i) == null ? null : wait(asked.get(i), COUNT_MS);
            r.add(all == null || all.size() < p.sections.get(i).items.size() ? p.sections.get(i).items : all);
        }
        return r;
    }

    /** Looks at the albums whose number of songs is not known yet; what takes too long is there next time. */
    private void count(List<List<Item>> lists) {
        List<Future<Page>> asked = new ArrayList<Future<Page>>();
        for (List<Item> list : lists) {
            for (final Item i : list) {
                if (i.type == Item.ALBUM && Ids.isAlbum(i.browseId) && catalog.songCount(i.browseId) < 0
                        && asked.size() < 60) {
                    asked.add(parts.submit(new Callable<Page>() {
                        public Page call() throws IOException {
                            return catalog.album(i.browseId);
                        }
                    }));
                }
            }
        }
        long end = System.currentTimeMillis() + COUNT_MS;
        for (Future<Page> f : asked) {
            wait(f, Math.max(0, end - System.currentTimeMillis()));
        }
    }

    private static <T> T wait(Future<T> f, long ms) {
        try {
            return f.get(ms, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            return null;
        } catch (ExecutionException e) {
            return null; // that list or album is left as it is
        } catch (TimeoutException e) {
            return null;
        }
    }

    private static String image(byte[] cover) {
        return Backend.image(Ids.sized(cover, Ids.LARGE));
    }

    private static JSONArray images(byte[] cover) throws JSONException {
        JSONArray a = new JSONArray();
        return cover == null ? a : a.put(new JSONObject().put("uri", image(cover)).put("width", 640).put("height", 640));
    }

    private static JSONObject info(byte[] gid, String name, byte[] portrait) throws JSONException {
        return new JSONObject().put("uri", "spotify:artist:" + Ids.base62(gid)).put("name", name)
                .put("verified", false).put("portraits", images(portrait));
    }

    private JSONObject release(Item i, byte[] gid) throws JSONException {
        byte[] cover = catalog.cover('a', gid, i.thumb);
        JSONObject o = new JSONObject().put("uri", "spotify:album:" + Ids.base62(gid)).put("name", i.title)
                .put("year", Catalog.year(i)).put("track_count", Math.max(1, i.gid != null ? i.count : catalog.songCount(i.browseId)));
        if (cover != null) {
            // the album cards load this address themselves, other pictures go through the app's own loader
            o.put("cover", new JSONObject().put("uri", Browse.picture(cover)).put("width", 300).put("height", 300));
        }
        return o;
    }

    private static JSONObject releases(JSONArray a) throws JSONException {
        return new JSONObject().put("releases", a).put("total_count", a.length());
    }
}
