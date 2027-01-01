package net.ple.gecko;

import android.graphics.Bitmap;
import android.webkit.WebBackForwardList;
import android.webkit.WebHistoryItem;
import org.json.JSONArray;
import org.json.JSONObject;

/** A copy of the pages behind and ahead. */
final class History extends WebBackForwardList {
    private static final long serialVersionUID = 1L;
    private final transient Item[] items;
    private final int index;

    private History(Item[] items, int index) {
        this.items = items;
        this.index = index;
    }

    static WebBackForwardList list(JSONArray pages, int index, String url, String title) {
        int n = pages.length();
        if (n == 0) {
            return new History(url == null ? new Item[0] : new Item[] {new Item(url, title)}, url == null ? -1 : 0);
        }
        Item[] items = new Item[n];
        for (int i = 0; i < n; i++) {
            JSONObject o = pages.optJSONObject(i);
            items[i] = new Item(o.optString("url"), o.optString("title"));
        }
        return new History(items, index);
    }

    @Override
    public WebHistoryItem getCurrentItem() {
        return getItemAtIndex(index);
    }

    @Override
    public int getCurrentIndex() {
        return index;
    }

    @Override
    public WebHistoryItem getItemAtIndex(int i) {
        return i < 0 || i >= items.length ? null : items[i];
    }

    @Override
    public int getSize() {
        return items.length;
    }

    @Override
    protected WebBackForwardList clone() {
        return new History(items, index);
    }

    private static final class Item extends WebHistoryItem {
        private final String url;
        private final String title;

        Item(String url, String title) {
            this.url = url;
            this.title = title;
        }

        @Override
        public String getUrl() {
            return url;
        }

        @Override
        public String getOriginalUrl() {
            return url;
        }

        @Override
        public String getTitle() {
            return title;
        }

        @Override
        public Bitmap getFavicon() {
            return null;
        }

        @Override
        protected WebHistoryItem clone() {
            return new Item(url, title);
        }
    }
}
