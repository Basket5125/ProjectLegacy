package net.ple.tweaks.spotify;

import java.io.IOException;

/** Pictures by their cover id. The app keeps them itself, so nothing is stored here. */
final class Covers {
    private final Catalog catalog;
    private final Web web;

    Covers(Catalog catalog, Web web) {
        this.catalog = catalog;
        this.web = web;
    }

    byte[] get(byte[] id) throws IOException {
        String url = catalog.coverUrl(id);
        if (url.length() == 0) {
            throw new IOException("no picture for " + Bytes.hex(id));
        }
        return web.get(url, "Mozilla/5.0", null);
    }
}
