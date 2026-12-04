package com.xxxink.bridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class PublicCollections {
    private static final int PAGE_SIZE = 24;

    static void render(StringBuilder html, String page, JSONArray catalog, Map<String, String> params)
            throws Exception {
        String kind = page.equals("gallery") ? "image" : page.equals("archive") ? "pdf" : "video";
        String query = bounded(params.get("q"), 160).trim();
        String collection = bounded(params.get("collection"), 1024);
        String search = query.toLowerCase(Locale.ROOT);
        Set<String> collections = new TreeSet<>();
        List<JSONObject> matches = new ArrayList<>();

        for (int i = 0; i < catalog.length(); i++) {
            JSONObject row = catalog.getJSONObject(i);
            if (!kind.equals(row.getString("kind"))) continue;
            String group = row.getString("gallery");
            collections.add(group);
            String keywords = row.getString("title") + " " + group;
            if ((collection.isEmpty() || collection.equals(group))
                    && keywords.toLowerCase(Locale.ROOT).contains(search)) matches.add(row);
        }

        matches.sort(Comparator.comparingLong((JSONObject row) -> row.optLong("modified")).reversed()
            .thenComparing(row -> row.optString("url")));
        int offset = Math.min(requestedOffset(params.get("offset")),
            Math.max(0, (matches.size() - 1) / PAGE_SIZE) * PAGE_SIZE);
        int end = Math.min(offset + PAGE_SIZE, matches.size());

        html.append("<form action='/' method='get' class='collection-filter'>")
            .append("<input type='hidden' name='page' value='").append(page).append("'>")
            .append("<label>Search this collection<input type='search' name='q' maxlength='160' value='")
            .append(PhpCompat.esc(query)).append("' placeholder='Title or collection'></label>")
            .append("<label>Collection<select name='collection'><option value=''>All collections</option>");
        if (!collection.isEmpty()) collections.add(collection);
        for (String group : collections) {
            html.append("<option value='").append(PhpCompat.esc(group)).append("'")
                .append(group.equals(collection) ? " selected" : "").append(">")
                .append(PhpCompat.esc(label(group))).append("</option>");
        }
        html.append("</select></label><button type='submit'>Apply filters</button></form>");
        if (matches.isEmpty()) {
            html.append("<p>No matching items.</p>");
            return;
        }

        html.append("<p>Showing ").append(offset + 1).append("–").append(end)
            .append(" of ").append(matches.size()).append("</p><div class='grid'>");
        for (JSONObject row : matches.subList(offset, end)) {
            String url = PhpCompat.esc(row.getString("url"));
            String title = PhpCompat.esc(row.getString("title"));
            String group = row.getString("gallery");
            html.append("<article class='media-card'>");
            switch (kind) {
                case "image":
                    html.append("<a href='").append(url).append("'><img loading='lazy' decoding='async' src='")
                        .append(url).append("' alt='").append(title).append("'></a>");
                    break;
                case "video":
                    html.append("<video controls playsinline preload='none' aria-label='").append(title)
                        .append("' src='").append(url).append("'></video>");
                    break;
                default:
                    html.append("<a href='").append(url)
                        .append("' download onclick=\"return confirm('Download this PDF only if you trust the source.')\">Download PDF</a>");
            }
            html.append("<h3>").append(title).append("</h3><p><a href='")
                .append(PhpCompat.esc(address(page, "", group, 0))).append("'>")
                .append(PhpCompat.esc(label(group))).append("</a></p></article>");
        }
        html.append("</div>");
        if (offset > 0 || end < matches.size()) {
            html.append("<nav class='collection-pages' aria-label='Collection pages'>");
            if (offset > 0) appendPageLink(html, "Previous page", page, query, collection, offset - PAGE_SIZE);
            if (end < matches.size()) appendPageLink(html, "Next page", page, query, collection, end);
            html.append("</nav>");
        }
    }

    private static String label(String collection) {
        int divider = collection.indexOf('/');
        return divider < 0 ? collection : collection.substring(divider + 1);
    }

    private static String bounded(String value, int length) {
        return value == null ? "" : value.substring(0, Math.min(value.length(), length));
    }

    private static int requestedOffset(String value) {
        try {
            return Math.max(0, Integer.parseInt(value)) / PAGE_SIZE * PAGE_SIZE;
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private static void appendPageLink(StringBuilder html, String label, String page, String query,
            String collection, int offset) throws UnsupportedEncodingException {
        html.append("<a href='").append(PhpCompat.esc(address(page, query, collection, offset)))
            .append("'>").append(label).append("</a>");
    }

    private static String address(String page, String query, String collection, int offset)
            throws UnsupportedEncodingException {
        String url = "/?page=" + page;
        if (!query.isEmpty()) url += "&q=" + URLEncoder.encode(query, "UTF-8");
        if (!collection.isEmpty()) url += "&collection=" + URLEncoder.encode(collection, "UTF-8");
        if (offset > 0) url += "&offset=" + offset;
        return url;
    }
}
