package filmandtv.app;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Reads the replies of TMDB, Trakt and Fanart.tv, in the way that the Kodi add-on does. Needs no Android. */
final class Extras {
    static final Pattern SPOILER = Pattern.compile("\\[spoiler\\](.*?)\\[/spoiler\\]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static String text(JSONObject from, String... names) {
        for (String name : names) if (from != null && !from.isNull(name) && !from.optString(name).isEmpty()) return from.optString(name);
        return "";
    }

    private static JSONArray list(JSONObject from, String name) { JSONArray found = from == null ? null : from.optJSONArray(name); return found == null ? new JSONArray() : found; }
    private static String day(String when) { return when.length() > 10 ? when.substring(0, 10) : when; }

    private static String names(JSONArray from) {
        List<String> found = new ArrayList<>();
        for (int n = 0; n < Math.min(10, from.length()); n++) found.add(text(from.optJSONObject(n), "name"));
        return String.join(", ", found);
    }

    static JSONObject about(String kind, JSONObject raw) throws JSONException {
        boolean film = kind.equals("movie");
        JSONObject credits = raw.optJSONObject("credits") != null ? raw.optJSONObject("credits") : raw.optJSONObject("aggregate_credits");
        JSONArray cast = new JSONArray(), all = list(credits, "cast");
        for (int n = 0; n < Math.min(80, all.length()); n++) {
            JSONObject person = all.getJSONObject(n);
            List<String> roles = new ArrayList<>();
            for (int r = 0; r < list(person, "roles").length(); r++) { String one = text(list(person, "roles").getJSONObject(r), "character"); if (!one.isEmpty() && roles.size() < 3) roles.add(one); }
            String role = text(person, "character").isEmpty() ? String.join(", ", roles) : text(person, "character");
            int times = person.optInt("total_episode_count");
            if (times > 0) role += " (" + times + " episode" + (times == 1 ? "" : "s") + ")";
            cast.put(new JSONObject().put("id", person.getLong("id")).put("name", text(person, "name")).put("role", role.trim()).put("photo", text(person, "profile_path")));
        }
        List<JSONObject> reviews = new ArrayList<>();
        for (int n = 0; n < list(raw.optJSONObject("reviews"), "results").length(); n++) {
            JSONObject one = list(raw.optJSONObject("reviews"), "results").getJSONObject(n), by = one.optJSONObject("author_details");
            reviews.add(new JSONObject().put("author", text(one, "author").isEmpty() ? "Anonymous" : text(one, "author")).put("date", day(text(one, "created_at")))
                    .put("rating", by == null || by.isNull("rating") ? 0 : by.optDouble("rating", 0)).put("text", text(one, "content")));
        }
        reviews.sort((a, b) -> b.optString("date").compareTo(a.optString("date")));
        JSONObject series = raw.optJSONObject("belongs_to_collection");
        JSONArray facts = new JSONArray();
        fact(facts, "Status", text(raw, "status"));
        fact(facts, film ? "Released" : "First shown", text(raw, "release_date", "first_air_date"));
        fact(facts, "Last shown", text(raw, "last_air_date"));
        fact(facts, "Runtime", raw.optInt("runtime") > 0 ? raw.optInt("runtime") + " minutes" : "");
        fact(facts, "Seasons", raw.optInt("number_of_seasons") > 0 ? String.valueOf(raw.optInt("number_of_seasons")) : "");
        fact(facts, "Episodes", raw.optInt("number_of_episodes") > 0 ? String.valueOf(raw.optInt("number_of_episodes")) : "");
        fact(facts, "Genres", names(list(raw, "genres")));
        fact(facts, film ? "Studio" : "Network", names(list(raw, film ? "production_companies" : "networks")));
        fact(facts, "Country", names(list(raw, "production_countries")));
        fact(facts, "Language", text(raw, "original_language").toUpperCase(Locale.ROOT));
        fact(facts, "Original title", text(raw, "original_title", "original_name"));
        fact(facts, "Budget", raw.optLong("budget") > 0 ? String.format(Locale.UK, "$%,d", raw.optLong("budget")) : "");
        fact(facts, "Box office", raw.optLong("revenue") > 0 ? String.format(Locale.UK, "$%,d", raw.optLong("revenue")) : "");
        fact(facts, "TMDB rating", raw.optInt("vote_count") > 0 ? String.format(Locale.UK, "%.1f from %d votes", raw.optDouble("vote_average", 0), raw.optInt("vote_count")) : "");
        JSONObject found = new JSONObject().put("title", text(raw, "title", "name")).put("tagline", text(raw, "tagline")).put("cast", cast).put("reviews", new JSONArray(reviews)).put("facts", facts);
        if (series != null) found.put("series", new JSONObject().put("id", series.getLong("id")).put("name", text(series, "name")));
        return found;
    }

    private static void fact(JSONArray facts, String name, String value) { if (!value.isEmpty()) facts.put(new JSONArray().put(name).put(value)); }

    static JSONObject person(JSONObject raw) throws JSONException {
        JSONArray films = new JSONArray(), shows = new JSONArray();
        Set<Long> had = new HashSet<>();
        for (int n = 0; n < list(raw.optJSONObject("combined_credits"), "cast").length(); n++) {
            JSONObject one = list(raw.optJSONObject("combined_credits"), "cast").getJSONObject(n);
            boolean film = text(one, "media_type").equals("movie");
            if (had.add(film ? one.optLong("id") : -one.optLong("id"))) (film ? films : shows).put(String.valueOf(one.optLong("id")));
        }
        String born = text(raw, "birthday"), died = text(raw, "deathday");
        return new JSONObject().put("name", text(raw, "name")).put("about", text(raw, "biography")).put("films", films).put("shows", shows)
                .put("life", Library.join(born.isEmpty() ? "" : "Born " + Library.day(born), died.isEmpty() ? "" : "Died " + Library.day(died), text(raw, "place_of_birth")));
    }

    static JSONArray series(JSONObject raw) throws JSONException {
        List<JSONObject> films = new ArrayList<>();
        for (int n = 0; n < list(raw, "parts").length(); n++) {
            JSONObject one = list(raw, "parts").getJSONObject(n);
            films.add(new JSONObject().put("id", String.valueOf(one.getLong("id"))).put("title", text(one, "title")).put("date", text(one, "release_date"))
                    .put("plot", text(one, "overview")).put("poster", text(one, "poster_path")).put("fanart", text(one, "backdrop_path")));
        }
        films.sort(java.util.Comparator.comparing(f -> f.optString("date").isEmpty() ? "9999" : f.optString("date")));
        return new JSONArray(films);
    }

    /** Trakt's comments, with the Markdown taken out. */
    static JSONArray comments(JSONArray raw) throws JSONException {
        JSONArray found = new JSONArray();
        for (int n = 0; n < raw.length(); n++) {
            JSONObject one = raw.getJSONObject(n), user = one.optJSONObject("user"), stats = one.optJSONObject("user_stats");
            String says = text(one, "comment").replaceAll("\\[([^\\]]+)\\]\\(https?://[^)]*\\)", "$1").replaceAll("(\\*\\*|__)(.+?)\\1", "$2").replaceAll("(?m)^(?:#{1,6}|>)\\s+", "");
            int rating = one.optInt("user_rating") > 0 ? one.optInt("user_rating") : stats == null ? 0 : stats.optInt("rating");
            found.put(new JSONObject().put("author", text(user, "name", "username").isEmpty() ? "Anonymous" : text(user, "name", "username")).put("text", says.trim())
                    .put("date", day(text(one, "created_at"))).put("likes", one.optInt("likes")).put("rating", rating).put("spoiler", one.optBoolean("spoiler")));
        }
        return found;
    }

    static String hideSpoilers(String text) { return SPOILER.matcher(text).replaceAll("(spoiler hidden)"); }

    /** A different background for each season, as far as there are enough. */
    static Map<Integer, String> backgrounds(List<Integer> seasons, String main, JSONArray fans, List<String> spare, Map<Integer, String> stills) {
        Map<Integer, String> found = new LinkedHashMap<>();
        List<String> pool = new ArrayList<>();
        Set<String> used = new HashSet<>();
        if (!main.isEmpty()) pool.add(main);
        pool.addAll(spare);
        Map<String, Integer> liked = new java.util.HashMap<>();
        for (int n = 0; fans != null && n < fans.length(); n++) {
            JSONObject one = fans.optJSONObject(n);
            String address = text(one, "url").replaceFirst("^http:(?=//[^/]*fanart\\.tv/)", "https:"), season = text(one, "season");
            if (address.isEmpty()) continue;
            if (!season.matches("\\d{1,4}")) { pool.add(address); continue; }
            int number = Integer.parseInt(season), likes = one.optInt("likes");
            if (!seasons.contains(number) || liked.getOrDefault(season, -1) >= likes) continue;
            liked.put(season, likes);
            found.put(number, address);
        }
        used.addAll(found.values());
        for (int season : seasons) {
            if (found.containsKey(season)) continue;
            String chosen = "";
            for (String one : pool) if (chosen.isEmpty() && !used.contains(one)) chosen = one;
            if (chosen.isEmpty()) chosen = stills.getOrDefault(season, "");
            if (chosen.isEmpty()) chosen = main;
            used.add(chosen);
            found.put(season, chosen);
        }
        return found;
    }

    private Extras() {}
}
