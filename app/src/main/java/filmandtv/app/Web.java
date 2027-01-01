package filmandtv.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** What the services say about a title beyond the basics. Each reply is kept for a while. Slow: not for the main thread. */
final class Web {
    private final File folder;
    private final SharedPreferences settings;
    private final Tmdb tmdb;

    Web(Context context) {
        folder = new File(context.getCacheDir(), "web");
        folder.mkdirs();
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        tmdb = new Tmdb(settings.getString("tmdb_base", Tmdb.BASE), settings.getString("tmdb_key", ""), settings.getString("region", "GB"));
    }

    String key(String name) { return settings.getString(name, "").trim(); }

    private interface Ask { String get() throws IOException, JSONException; }

    private String kept(String name, double days, Ask ask) throws IOException, JSONException {
        File file = new File(folder, name.replaceAll("[^A-Za-z0-9]", "_") + ".json");
        boolean fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < days * 86400_000;
        if (!fresh) {
            try {
                byte[] got = ask.get().getBytes(StandardCharsets.UTF_8);
                try (FileOutputStream out = new FileOutputStream(file)) { out.write(got); }
            } catch (IOException e) { if (!file.exists() || e instanceof FileNotFoundException) throw e; }  // an old one is better than none
        }
        byte[] all = new byte[(int) file.length()];
        try (InputStream in = new FileInputStream(file)) { int at = 0, n; while (at < all.length && (n = in.read(all, at, all.length - at)) > 0) at += n; }
        return new String(all, StandardCharsets.UTF_8);
    }

    static String fetch(String address, String... headers) throws IOException {
        HttpURLConnection link = (HttpURLConnection) new URL(address).openConnection();
        link.setConnectTimeout(15000);
        link.setReadTimeout(20000);
        for (int n = 0; n < headers.length; n += 2) link.setRequestProperty(headers[n], headers[n + 1]);
        try {
            int code = link.getResponseCode();
            if (code == 404 || code == 400) throw new FileNotFoundException(new URL(address).getHost() + " has nothing on this");
            if (code == 401 || code == 403) throw new IOException(new URL(address).getHost() + " did not accept the key");
            if (code != 200) throw new IOException(new URL(address).getHost() + " returned error " + code);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] part = new byte[16384];
            try (InputStream in = link.getInputStream()) { for (int n; (n = in.read(part)) > 0; ) all.write(part, 0, n); }
            return all.toString("UTF-8");
        } finally { link.disconnect(); }
    }

    // ---- extras

    JSONObject extras(String kind, String id) throws IOException, JSONException {
        return new JSONObject(kept("extras:" + kind + ":" + id, 7, () -> Extras.about(kind, tmdb.ask("/" + kind + "/" + id, "append_to_response",
                kind.equals("tv") ? "aggregate_credits,reviews" : "credits,reviews")).toString()));
    }

    JSONObject person(String id) throws IOException, JSONException {
        return new JSONObject(kept("person:" + id, 14, () -> Extras.person(tmdb.ask("/person/" + id, "append_to_response", "combined_credits")).toString()));
    }

    JSONArray series(String id) throws IOException, JSONException {
        return new JSONArray(kept("series:" + id, 14, () -> Extras.series(tmdb.ask("/collection/" + id)).toString()));
    }

    /** Trakt's most liked comments on a film, a show, or one episode of it if season is not negative. */
    JSONArray comments(String kind, String id, int season, long episode) throws IOException, JSONException {
        String key = key("trakt_key"), base = settings.getString("trakt_base", "https://api.trakt.tv"), what = kind.equals("movie") ? "movie" : "show";
        if (key.isEmpty()) throw new IOException("Comments come from Trakt, and the app doesn't have your Trakt key yet.");
        String[] headers = {"Content-Type", "application/json", "trakt-api-version", "2", "trakt-api-key", key, "User-Agent", "FilmAndTV/0.5"};
        JSONArray found = new JSONArray(kept("trakt:" + kind + ":" + id, 30, () -> fetch(base + "/search/tmdb/" + id + "?type=" + what, headers)));
        int number = 0;
        for (int n = 0; n < found.length() && number == 0; n++) {
            JSONObject one = found.getJSONObject(n).optJSONObject(what);
            if (one != null && one.optJSONObject("ids") != null) number = one.getJSONObject("ids").optInt("trakt");
        }
        if (number == 0) return new JSONArray();
        String path = "/" + what + "s/" + number + (season < 0 ? "" : "/seasons/" + season + "/episodes/" + episode) + "/comments/likes?limit=50";
        return new JSONArray(kept("comments:" + path, 1, () -> Extras.comments(new JSONArray(fetch(base + path, headers))).toString()));
    }

    // ---- what to skip

    private interface Reply { JSONObject get() throws IOException, JSONException; }

    /** The reply, or an empty one if the title is not known there. Null if it could not be asked. */
    private static JSONObject reply(Reply ask) {
        try { return ask.get(); }
        catch (FileNotFoundException e) { return new JSONObject(); }
        catch (IOException | JSONException e) { return null; }
    }

    /** Where the intro and recap of an episode are, or how a film ends, from the file's chapters and then from the services. */
    JSONObject skips(Item item, double total) throws IOException, JSONException {
        List<Skips.Mark> marks = Mkv.chapters(new File(item.path));
        boolean film = item.show.isEmpty();
        JSONObject own = film ? new JSONObject() : Skips.fromChapters(marks, total);
        if (own.length() == Skips.KINDS.length || !item.id.matches("\\d+") || !film && (item.season < 1 || item.season >= 9999)) return own;
        String other = settings.getString("skip_base", ""), first = other.isEmpty() ? "https://api.theintrodb.org/v4" : other, second = other.isEmpty() ? "https://api.introdb.app" : other;
        String which = film ? "" : "&season=" + item.season + "&episode=" + item.episodes.get(0), agent = "FilmAndTV/0.11";
        Ask ask = () -> {
            List<JSONObject> replies = new ArrayList<>();
            JSONObject found = new JSONObject();
            if (film) replies.add(reply(() -> tmdb.ask("/movie/" + item.id + "/keywords")));
            replies.add(reply(() -> new JSONObject(fetch(first + "/media?tmdb_id=" + item.id + which + "&duration_ms=" + (long) (total * 1000), "User-Agent", agent, "Accept", "application/json"))));
            if (!film && replies.get(0) != null) Skips.add(found, replies.get(0), total);
            if (!item.imdb.isEmpty() && found.length() < Skips.KINDS.length) {
                replies.add(reply(() -> new JSONObject(fetch(second + "/segments?imdb_id=" + item.imdb + (film ? "&is_movie=true" : which), "User-Agent", agent, "Accept", "application/json"))));
                if (!film && replies.get(replies.size() - 1) != null) Skips.add(found, replies.get(replies.size() - 1), total);
            }
            replies.removeIf(one -> one == null);
            if (replies.isEmpty()) throw new IOException("no service could be reached");
            return (film ? Skips.filmEnd(replies, marks, total) : found).toString();
        };
        String name = "skips:" + item.keys.get(0) + ":" + (long) total / 10;
        JSONObject found = new JSONObject(kept(name, 60, ask));
        if (film ? Skips.note(found).isEmpty() : found.length() == 0) found = new JSONObject(kept(name, 4, ask));  // somebody may have added it
        for (String kind : Skips.KINDS) if (own.has(kind)) found.put(kind, own.get(kind));
        return found;
    }

    // ---- a background for each season

    /** {season: address}. Those of Fanart.tv that are for a season come first, then others of the show. */
    java.util.Map<Integer, String> backgrounds(String id, List<Integer> seasons, String main, java.util.Map<Integer, String> stills) throws JSONException {
        JSONObject fans = new JSONObject();
        List<String> spare = new ArrayList<>();
        try {
            JSONObject raw = new JSONObject(kept("backdrops:" + id, 30, () -> {
                JSONObject all = tmdb.ask("/tv/" + id, "append_to_response", "images,external_ids", "include_image_language", "null");
                JSONObject images = all.optJSONObject("images"), ids = all.optJSONObject("external_ids");
                return new JSONObject().put("backdrops", images == null || images.optJSONArray("backdrops") == null ? new JSONArray() : images.optJSONArray("backdrops"))
                        .put("tvdb", ids == null ? 0 : ids.optLong("tvdb_id")).toString();
            }));
            for (int n = 0; n < raw.getJSONArray("backdrops").length(); n++) {
                String path = raw.getJSONArray("backdrops").getJSONObject(n).optString("file_path");
                if (!path.isEmpty()) spare.add(Library.picture(path, "w1280"));
            }
            String key = key("fanart_key");
            if (!key.isEmpty() && raw.optLong("tvdb") > 0) {
                fans = new JSONObject(kept("fanart:" + raw.optLong("tvdb"), 14, () -> {
                    try { return fetch(settings.getString("fanart_base", "https://webservice.fanart.tv") + "/v3.2/tv/" + raw.optLong("tvdb"), "client-key", key, "User-Agent", "FilmAndTV/0.5"); }
                    catch (FileNotFoundException e) { return "{}"; }
                }));
            }
        } catch (IOException e) { android.util.Log.i("FilmTV", "backgrounds: " + e.getMessage()); }
        return Extras.backgrounds(seasons, main, fans.optJSONArray("showbackground"), spare, stills);
    }
}
