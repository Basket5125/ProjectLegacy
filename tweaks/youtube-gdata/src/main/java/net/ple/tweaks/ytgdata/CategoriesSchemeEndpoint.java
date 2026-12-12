package net.ple.tweaks.ytgdata;

/**
 * {@code GET /schemas/2007/categories.cat} on gdata.youtube.com: the GData category scheme document that YouTube
 * 5.x reads to label the "Popular" category list. Built from the tweak's own category table.
 */
public class CategoriesSchemeEndpoint implements Endpoint {

    /** GData v2 terms (resolved by MostPopularEndpoint.resolveCategoryId) and labels. */
    static final String[][] TERMS = {
            {"Film", "Film & Animation"}, {"Autos", "Autos & Vehicles"}, {"Music", "Music"},
            {"Animals", "Pets & Animals"}, {"Sports", "Sports"}, {"Travel", "Travel & Events"},
            {"Games", "Gaming"}, {"People", "People & Blogs"}, {"Comedy", "Comedy"},
            {"Entertainment", "Entertainment"}, {"News", "News & Politics"}, {"Howto", "Howto & Style"},
            {"Education", "Education"}, {"Tech", "Science & Technology"}, {"Nonprofit", "Nonprofits & Activism"},
    };

    @Override
    public NanoHTTPD.Response handle(NanoHTTPD.IHTTPSession session, String[] params,
                                     Config config, Ctx context) {
        StringBuilder xml = new StringBuilder("<?xml version='1.0' encoding='UTF-8'?>")
                .append("<app:categories xmlns:app='http://www.w3.org/2007/app'")
                .append(" xmlns:atom='http://www.w3.org/2005/Atom'")
                .append(" xmlns:yt='http://gdata.youtube.com/schemas/2007' fixed='yes'")
                .append(" scheme='http://gdata.youtube.com/schemas/2007/categories.cat'>");
        for (String[] category : TERMS) {
            xml.append("<atom:category term='").append(category[0])
                    .append("' label='").append(XmlUtil.escape(category[1]))
                    .append("' xml:lang='en-US'><yt:assignable/><yt:browsable/></atom:category>");
        }
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK,
                "application/atomcat+xml; charset=utf-8", xml.append("</app:categories>").toString());
    }
}
