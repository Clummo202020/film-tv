package filmandtv.app;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Asks TMDB about films and shows, and keeps only what is shown. This product uses the TMDB API but is not endorsed or certified by TMDB. */
final class Tmdb {
    static final String BASE = "https://api.themoviedb.org/3";
    private static final String MOVIE = "images,release_dates", SHOW = "images,content_ratings,external_ids";
    private final String base, key, region;

    Tmdb(String base, String key, String region) { this.base = base; this.key = key; this.region = region; }

    private JSONObject ask(String path, String... pairs) throws IOException, JSONException {
        StringBuilder address = new StringBuilder(base).append(path).append("?language=en-GB&api_key=").append(key);
        for (int n = 0; n < pairs.length; n += 2) address.append('&').append(pairs[n]).append('=').append(URLEncoder.encode(pairs[n + 1], "UTF-8"));
        for (int attempt = 0; ; attempt++) {
            HttpURLConnection link = (HttpURLConnection) new URL(address.toString()).openConnection();
            link.setConnectTimeout(15000);
            link.setReadTimeout(15000);
            try {
                int code = link.getResponseCode();
                if (code == 429 && attempt < 3) { pause(2000); continue; }  // asked to slow down
                if (code == 404) throw new FileNotFoundException("TMDB has no such title");
                if (code == 401) throw new IOException("TMDB did not accept the key");
                if (code != 200) throw new IOException("TMDB returned error " + code);
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                byte[] part = new byte[16384];
                try (InputStream in = link.getInputStream()) { for (int n; (n = in.read(part)) > 0; ) all.write(part, 0, n); }
                return new JSONObject(all.toString("UTF-8"));
            } finally { link.disconnect(); }
        }
    }

    private static void pause(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    JSONArray search(String kind, String title, int year) throws IOException, JSONException {
        JSONObject found = year > 0 ? ask("/search/" + kind, "query", title, kind.equals("movie") ? "year" : "first_air_date_year", String.valueOf(year)) : ask("/search/" + kind, "query", title);
        return found.optJSONArray("results") == null ? new JSONArray() : found.optJSONArray("results");
    }

    /** The id of a title, or 0 if nothing is a convincing match. */
    long find(String kind, String title, int year) throws IOException, JSONException {
        JSONObject chosen = pick(search(kind, title, year), kind, title, year);
        if (chosen == null && year > 0) chosen = pick(search(kind, title, 0), kind, title, year);
        return chosen == null ? 0 : chosen.optLong("id");
    }

    JSONObject details(String kind, String id) throws IOException, JSONException {
        return details(kind, ask("/" + kind + "/" + id, "append_to_response", kind.equals("movie") ? MOVIE : SHOW, "include_image_language", "en,null"), region);
    }

    JSONArray season(String id, int season) throws IOException, JSONException { return episodes(ask("/tv/" + id + "/season/" + season)); }

    // ---- reading the replies, as the Kodi add-on does

    static int year(JSONObject result) {
        String date = text(result, "release_date", "first_air_date");
        return date.matches("\\d{4}.*") ? Integer.parseInt(date.substring(0, 4)) : 0;
    }

    /** The first of these that says something. */
    private static String text(JSONObject from, String... names) {
        for (String name : names) if (!from.isNull(name) && !from.optString(name).isEmpty()) return from.optString(name);
        return "";
    }

    static JSONObject pick(JSONArray results, String kind, String title, int year) {
        JSONObject exact = null, exactYear = null, exactNear = null, near = null;
        String wanted = Names.simple(title);
        for (int n = 0; n < results.length(); n++) {
            JSONObject result = results.optJSONObject(n);
            boolean same = false, close = Math.abs(year(result) - year) <= 1;
            for (String name : new String[] {"title", "name", "original_title", "original_name"}) same |= !text(result, name).isEmpty() && Names.simple(text(result, name)).equals(wanted);
            if (same && exact == null) exact = result;
            if (same && exactYear == null && year(result) == year) exactYear = result;
            if (same && exactNear == null && close) exactNear = result;
            if (near == null && close) near = result;
        }
        boolean show = kind.equals("tv");
        if (year > 0) return exactYear != null ? exactYear : exactNear != null ? exactNear : near != null ? near : show ? exact : null;
        return exact != null ? exact : show && results.length() > 0 ? results.optJSONObject(0) : null;
    }

    private static JSONArray list(JSONObject from, String name) { JSONArray found = from.optJSONArray(name); return found == null ? new JSONArray() : found; }
    private static JSONObject part(JSONObject from, String name) { JSONObject found = from.optJSONObject(name); return found == null ? new JSONObject() : found; }

    private static String certificate(String kind, JSONObject raw, String region) {
        JSONArray rows = list(part(raw, kind.equals("tv") ? "content_ratings" : "release_dates"), "results");
        for (int n = 0; n < rows.length(); n++) {
            JSONObject row = rows.optJSONObject(n);
            if (!row.optString("iso_3166_1").equals(region)) continue;
            if (kind.equals("tv")) return text(row, "rating");
            String other = "";
            JSONArray dates = list(row, "release_dates");
            for (int d = 0; d < dates.length(); d++) {
                String says = text(dates.optJSONObject(d), "certification");
                if (says.isEmpty()) continue;
                if (dates.optJSONObject(d).optInt("type") == 3) return says;  // the cinema release, whose certificate is the familiar one
                if (other.isEmpty()) other = says;
            }
            return other;
        }
        return "";
    }

    private static String picture(JSONObject raw, String group, String... languages) {
        JSONArray pictures = list(part(raw, "images"), group);
        for (String language : languages) for (int n = 0; n < pictures.length(); n++) {
            JSONObject picture = pictures.optJSONObject(n);
            if (!text(picture, "file_path").isEmpty() && !text(picture, "file_path").endsWith(".svg") && text(picture, "iso_639_1").equals(language)) return text(picture, "file_path");
        }
        return "";
    }

    static JSONObject details(String kind, JSONObject raw, String region) throws JSONException {
        JSONArray genres = new JSONArray(), seasons = new JSONArray(), times = list(raw, "episode_run_time");
        for (int n = 0; n < Math.min(10, list(raw, "genres").length()); n++) genres.put(text(list(raw, "genres").optJSONObject(n), "name"));
        for (int n = 0; n < list(raw, "seasons").length(); n++) {
            JSONObject s = list(raw, "seasons").optJSONObject(n);
            seasons.put(new JSONObject().put("number", s.optInt("season_number")).put("name", text(s, "name").isEmpty() ? "Season " + s.optInt("season_number") : text(s, "name"))
                    .put("date", text(s, "air_date")).put("poster", text(s, "poster_path")).put("count", s.optInt("episode_count")));
        }
        String title = text(raw, "title", "name");
        return new JSONObject().put("kind", kind).put("id", raw.getLong("id")).put("title", title.isEmpty() ? "Untitled" : title)
                .put("year", year(raw)).put("date", text(raw, "release_date", "first_air_date")).put("plot", text(raw, "overview")).put("tagline", text(raw, "tagline"))
                .put("genres", genres).put("minutes", raw.optInt("runtime") > 0 ? raw.optInt("runtime") : times.optInt(0)).put("rating", raw.optDouble("vote_average", 0))
                .put("votes", raw.optInt("vote_count")).put("certificate", certificate(kind, raw, region)).put("status", text(raw, "status"))
                .put("imdb", text(raw, "imdb_id").isEmpty() ? text(part(raw, "external_ids"), "imdb_id") : text(raw, "imdb_id"))
                .put("poster", text(raw, "poster_path")).put("fanart", text(raw, "backdrop_path"))
                .put("logo", picture(raw, "logos", "en", "")).put("landscape", picture(raw, "backdrops", "en")).put("seasons", seasons);
    }

    static JSONArray episodes(JSONObject raw) throws JSONException {
        JSONArray found = new JSONArray();
        for (int n = 0; n < list(raw, "episodes").length(); n++) {
            JSONObject e = list(raw, "episodes").optJSONObject(n);
            String title = text(e, "name");
            found.put(new JSONObject().put("number", e.optInt("episode_number")).put("title", title.isEmpty() ? "Episode " + e.optInt("episode_number") : title)
                    .put("plot", text(e, "overview")).put("date", text(e, "air_date")).put("minutes", e.optInt("runtime"))
                    .put("rating", e.optDouble("vote_average", 0)).put("votes", e.optInt("vote_count")).put("thumb", text(e, "still_path")));
        }
        return found;
    }
}
