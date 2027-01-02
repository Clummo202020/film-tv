package filmandtv.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The films and shows, as copied from the Kodi add-on, and the rows that the home screen makes of them. */
final class Library {
    static final int DATED = 9999;  // the season of recordings that are only known by their date
    static final String COPY = "/storage/emulated/0/Download/filmandtv-copy.json";

    static final class Row {
        final String name; final List<Item> items;
        Row(String name, List<Item> items) { this.name = name; this.items = items; }
    }

    private static final class File1 { JSONObject entry; String id; int season; List<Long> episodes = new ArrayList<>(); }

    /** What a copy has for the settings and not for the library. */
    private static final String[] KEYS = {"tmdb_key", "trakt_key", "youtube_key", "os_key", "os_user", "region", "concerts_list", "concerts_order", "channels_owner", "tmdb_base", "trakt_base", "fanart_base", "skip_base", "os_base", "tube_base", "fanart_key"};
    static final String MORE = "More";  // always the last row
    private static Library now;
    static Item playing;  // handed to the player
    static Item finished;  // a recording that has just been watched, to ask about

    final History history;
    private final SharedPreferences settings;
    private volatile JSONObject data;

    private Library(Context context, JSONObject data) { history = new History(context.getApplicationContext()); this.data = data; settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE); }

    /** Opens the library, taking in a new copy from Kodi if there is one. Null if there never was one. Slow: not for the main thread. */
    static synchronized Library open(Context context) throws IOException, JSONException {
        File copy = new File(COPY), own = new File(context.getFilesDir(), "library.json");
        long seen = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getLong("copied", 0);
        if (copy.canRead() && copy.lastModified() != seen) {
            byte[] all = read(copy);
            JSONObject data = new JSONObject(new String(all, StandardCharsets.UTF_8));
            data.getJSONArray("files");  // or it isn't one
            SharedPreferences.Editor settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit();
            for (String name : KEYS) if (!data.optString(name).isEmpty()) settings.putString(name, data.optString(name));
            settings.apply();
            for (String name : KEYS) data.remove(name);
            write(own, data);
            now = new Library(context, data);
            int taken = now.history.bring(data.optJSONArray("history") == null ? new JSONArray() : data.optJSONArray("history"));
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putLong("copied", copy.lastModified()).apply();
            Log.i("FilmTV", "copied " + data.getJSONArray("files").length() + " videos and " + taken + " watched");
        }
        if (now == null && own.exists()) now = new Library(context, new JSONObject(new String(read(own), StandardCharsets.UTF_8)));
        return now;
    }

    static synchronized Library get() { return now; }

    /** [[folder, name, whether it is to watch again]] in the order of the home screen. */
    JSONArray sections() { return data.optJSONArray("sections") == null ? new JSONArray() : data.optJSONArray("sections"); }

    /** The newest season in the files of each show. */
    Map<String, Integer> newest() {
        Map<String, Integer> found = new HashMap<>();
        for (File1 file : files("tv", null)) if (file.season < DATED) found.merge(file.id, file.season, Math::max);
        return found;
    }

    /** What has been watched and is not in a folder of things to watch again. */
    List<Item> finished() {
        Set<String> again = new HashSet<>();
        for (int n = 0; n < sections().length(); n++) if (sections().optJSONArray(n).optBoolean(2)) again.add(sections().optJSONArray(n).optString(0));
        Map<String, History.Row> seen = history.rows();
        List<Item> found = new ArrayList<>();
        for (String kind : new String[] {"movie", "tv"}) for (File1 file : files(kind, null)) {
            if (again.contains(file.entry.optString("root"))) continue;
            Item item = kind.equals("tv") ? episode(file, seen) : film(file, seen);
            if (item.watched) found.add(item);
        }
        return found;
    }

    /** Something that came with the copy from Kodi, or null. */
    Object held(String name) { return data.opt(name); }

    /** A copy to work on. */
    JSONObject copy() throws JSONException { return new JSONObject(data.toString()); }

    /** Saves and uses what a scan has made of a copy. */
    void replace(Context context, JSONObject made) {
        try { write(new File(context.getFilesDir(), "library.json"), made); }
        catch (IOException e) { Log.e("FilmTV", "could not save the library", e); }
        data = made;
    }

    static void write(File file, JSONObject data) throws IOException {
        File part = new File(file.getPath() + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
        if (!part.renameTo(file)) throw new IOException("could not replace " + file);
    }

    static byte[] read(File file) throws IOException {
        byte[] all = new byte[(int) file.length()];
        try (InputStream in = new FileInputStream(file)) { int at = 0, n; while (at < all.length && (n = in.read(all, at, all.length - at)) > 0) at += n; }
        return all;
    }

    // ---- the home screen

    List<Row> rows() {
        Map<String, History.Row> seen = history.rows();
        List<Row> rows = new ArrayList<>();
        add(rows, "Next Episodes", nextEpisodes(seen));
        JSONArray sections = data.optJSONArray("sections");
        // the order of the home screen in Kodi: films, then things to watch again. Shows not to be watched again are in Next Episodes
        for (int pass = 0; pass < 2; pass++) for (int n = 0; sections != null && n < sections.length(); n++) {
            JSONArray section = sections.optJSONArray(n);
            boolean again = section.optBoolean(2);
            if (!again && files("movie", section.optString(0)).size() <= files("tv", section.optString(0)).size()) continue;  // shows are in Next Episodes
            if (again == (pass == 1)) add(rows, section.optString(1), section(section.optString(0), again, seen));
        }
        rows.add(new Row(MORE, more()));
        return rows;
    }

    /** What is on or off: as chosen in this app, or else as it was in Kodi. */
    boolean setting(String name) { return settings.getBoolean(name, data.optBoolean(name, true)); }
    void toggle(String name) { settings.edit().putBoolean(name, !setting(name)).apply(); }

    private List<Item> more() {
        List<Item> items = new ArrayList<>();
        if (!files("tv", null).isEmpty()) items.add(tile("tv", "All TV Shows"));
        if (!files("movie", null).isEmpty()) items.add(tile("movie", "All Movies"));
        items.add(tile("search", "Search"));
        items.add(tile("settings", "Settings"));
        return items;
    }

    private static Item tile(String action, String title) {
        Item item = new Item();
        item.action = action;
        item.title = title;
        return item;
    }

    /** Every show or film, whichever folder it is in. */
    List<Item> all(String kind) {
        Map<String, History.Row> seen = history.rows();
        List<Item> items = new ArrayList<>();
        Set<String> had = new HashSet<>();
        if (kind.equals("tv")) for (Map.Entry<String, List<File1>> show : shows(null).entrySet()) items.add(show(show.getKey(), show.getValue(), null, seen));
        else for (File1 file : files("movie", null)) if (had.add(file.id)) items.add(film(file, seen));
        items.sort(Comparator.comparing(item -> order(item.title)));
        return items;
    }

    /** Those of some films and shows that are in the library. */
    List<Item> among(JSONArray films, JSONArray shows) {
        Set<String> ids = new HashSet<>();
        for (int n = 0; n < films.length(); n++) ids.add("movie" + films.optString(n));
        for (int n = 0; n < shows.length(); n++) ids.add("tv" + shows.optString(n));
        List<Item> all = all("tv"), found = new ArrayList<>();
        all.addAll(all("movie"));
        for (Item item : all) if (ids.contains((item.isShow() ? "tv" : "movie") + item.id)) found.add(item);
        found.sort(Comparator.comparing(item -> order(item.title)));
        return found;
    }

    /** A picture from an episode of each season. */
    Map<Integer, String> stills(String id, List<Integer> seasons) {
        Map<Integer, String> found = new HashMap<>();
        JSONObject all = data.optJSONObject("seasons");
        for (int season : seasons) {
            JSONArray parts = all == null ? null : all.optJSONArray(id + ":" + season);
            for (int n = 0; parts != null && n < parts.length(); n++) if (!parts.optJSONObject(n).optString("thumb").isEmpty()) found.putIfAbsent(season, picture(parts.optJSONObject(n).optString("thumb"), "original"));
        }
        return found;
    }

    /** Shows and films with words that begin with each of the words asked for. */
    List<Item> search(String query) {
        List<Item> all = all("tv"), found = new ArrayList<>();
        all.addAll(all("movie"));
        for (Item item : all) {
            String words = " " + words(item.title);
            boolean has = !words(query).isEmpty();
            for (String word : words(query).split(" ")) has &= words.contains(" " + word);
            if (has) found.add(item);
        }
        found.sort(Comparator.comparing(item -> order(item.title)));
        return found;
    }

    private static void add(List<Row> rows, String name, List<Item> items) { if (!items.isEmpty()) rows.add(new Row(name, items)); }

    private List<File1> files(String kind, String root) {
        List<File1> found = new ArrayList<>();
        JSONArray files = data.optJSONArray("files");
        for (int n = 0; files != null && n < files.length(); n++) {
            JSONObject entry = files.optJSONObject(n);
            if (entry == null || !entry.optString("kind").equals(kind) || root != null && !root.equals(entry.optString("root"))) continue;
            File1 file = new File1();
            file.entry = entry;
            file.id = entry.optString("id");
            file.season = entry.optInt("season");
            JSONArray episodes = entry.optJSONArray("episodes");
            for (int e = 0; episodes != null && e < episodes.length(); e++) file.episodes.add(episodes.optLong(e));
            if (kind.equals("tv") && file.episodes.isEmpty()) file.episodes.add(0L);
            found.add(file);
        }
        if (kind.equals("tv")) found.sort(Comparator.<File1>comparingInt(f -> f.season).thenComparingLong(f -> f.episodes.get(0)));
        return found;
    }

    private JSONObject info(String kind, String id) {
        JSONObject all = data.optJSONObject("details"), info = all == null ? null : all.optJSONObject(kind + ":" + id);
        return info == null ? new JSONObject() : info;
    }

    private JSONObject part(String id, int season, long episode) {
        JSONObject seasons = data.optJSONObject("seasons");
        JSONArray parts = seasons == null ? null : seasons.optJSONArray(id + ":" + season);
        for (int n = 0; parts != null && n < parts.length(); n++) if (parts.optJSONObject(n).optLong("number") == episode) return parts.optJSONObject(n);
        return new JSONObject();
    }

    private Map<String, List<File1>> shows(String root) {
        Map<String, List<File1>> shows = new LinkedHashMap<>();
        for (File1 file : files("tv", root)) shows.computeIfAbsent(file.id, k -> new ArrayList<>()).add(file);
        return shows;
    }

    private List<Item> section(String root, boolean again, Map<String, History.Row> seen) {
        boolean hide = setting("hide_watched") && !again;
        List<Item> items = new ArrayList<>();
        for (File1 file : files("movie", root)) {
            Item item = film(file, seen);
            if (!(hide && item.watched)) items.add(item);
        }
        for (Map.Entry<String, List<File1>> show : shows(root).entrySet()) {
            Item item = show(show.getKey(), show.getValue(), root, seen);
            if (!(hide && item.watched)) items.add(item);
        }
        items.sort(Comparator.comparing(item -> order(item.title)));
        return items;
    }

    private List<Item> nextEpisodes(Map<String, History.Row> seen) {
        Map<String, List<History.Row>> begun = new HashMap<>();
        for (History.Row row : seen.values()) {
            if (!row.show.isEmpty() && row.season != 0 && (row.watched || row.position > 0)) begun.computeIfAbsent(row.show, k -> new ArrayList<>()).add(row);
        }
        Set<String> again = new HashSet<>();
        JSONArray sections = data.optJSONArray("sections");
        for (int n = 0; sections != null && n < sections.length(); n++) if (sections.optJSONArray(n).optBoolean(2)) again.add(sections.optJSONArray(n).optString(0));
        JSONObject hidden = data.optJSONObject("next_hidden");
        List<Item> found = new ArrayList<>();
        Map<Item, Double> when = new HashMap<>();
        for (Map.Entry<String, List<File1>> show : shows(null).entrySet()) {
            List<History.Row> rows = begun.getOrDefault(show.getKey(), Collections.emptyList());
            List<File1> files = show.getValue();
            files.removeIf(f -> f.season == 0);  // specials
            double updated = 0;
            long[] last = {0, 0}, dated = {-1, 0};
            boolean any = false;
            History.Row newest = null;
            for (History.Row row : rows) {
                updated = Math.max(updated, row.updated);
                if (newest == null || row.updated > newest.updated) newest = row;
                if (!row.watched) continue;
                any = true;
                if (row.season == DATED) dated[1] = Math.max(dated[1], row.episode);
                else if (row.season > last[0] || row.season == last[0] && row.episode > last[1]) { last[0] = row.season; last[1] = row.episode; }
            }
            File1 next = null;
            if (!rows.isEmpty() && !any) {  // only part of an episode so far
                for (File1 f : files) if (next == null && f.season == newest.season && f.episodes.contains(newest.episode)) next = f;
            } else if (any) {
                for (File1 f : files) {
                    long episode = f.episodes.get(f.episodes.size() - 1);
                    if (next == null && f.season != DATED && (f.season > last[0] || f.season == last[0] && episode > last[1])) next = f;
                }
                for (File1 f : files) if (next == null && f.season == DATED && f.episodes.get(0) > dated[1]) next = f;
            } else if (setting("next_new_shows")) {
                for (File1 f : files) if (next == null && !again.contains(f.entry.optString("root"))) next = f;
            }
            if (next == null || hidden != null && hidden.has(show.getKey()) && hidden.optDouble(show.getKey(), 0) >= updated) continue;
            Item item = episode(next, seen);
            found.add(item);
            when.put(item, updated);
        }
        found.sort(Comparator.<Item, Double>comparing(item -> -when.get(item)).thenComparing(item -> order(item.title)));
        return found;
    }

    /** Every file: those to watch next, then films, then the rest. Recordings are added to recorded. */
    List<String> paths(Set<String> recorded) {
        Set<String> all = new java.util.LinkedHashSet<>();
        for (Item item : nextEpisodes(history.rows())) all.add(item.path);
        for (String kind : new String[] {"movie", "tv"}) for (File1 file : files(kind, null)) {
            all.add(file.entry.optString("path"));
            if (file.entry.has("recorded")) recorded.add(file.entry.optString("path"));
        }
        return new ArrayList<>(all);
    }

    // ---- one thing

    /** What a show is called, or "". */
    String title(String id) { return info("tv", id).optString("title"); }

    /** A season's poster, or the show's own. */
    String seasonPoster(String id, int season) {
        JSONObject info = info("tv", id);
        JSONArray seasons = info.optJSONArray("seasons");
        for (int n = 0; seasons != null && n < seasons.length(); n++) {
            JSONObject one = seasons.optJSONObject(n);
            if (one.optInt("number") == season && !one.optString("poster").isEmpty()) return picture(one.optString("poster"), "w342");
        }
        return picture(info.optString("poster"), "w342");
    }

    /** A show's episodes in the files, or in one folder, in order. */
    List<Item> episodes(String id, String root) {
        Map<String, History.Row> seen = history.rows();
        List<Item> found = new ArrayList<>();
        for (File1 file : files("tv", root)) if (file.id.equals(id)) found.add(episode(file, seen));
        return found;
    }

    private void common(Item item, JSONObject info, JSONObject entry) {
        item.title = info.optString("title", entry.optString("title"));
        item.logo = picture(info.optString("logo"), "w500");
        item.fanart = picture(info.optString("fanart"), "w1280");
        item.card = picture(info.optString("card"), "w780");
        item.poster = picture(info.optString("poster"), "w342");
        item.plot = info.optString("plot");
        item.recorded = entry.has("recorded");
        item.imdb = info.optString("imdb").matches("tt\\d+") ? info.optString("imdb") : "";
        item.rating = info.optDouble("rating", 0);
        item.root = entry.optString("root");
        if (item.fanart.isEmpty()) item.fanart = item.poster.isEmpty() ? "frame:" + entry.optString("path") : item.poster;
        if (item.poster.isEmpty()) item.poster = item.fanart;
        if (!entry.optString("picture").isEmpty() && new File(entry.optString("picture")).exists()) { item.spare = item.fanart; item.fanart = entry.optString("picture"); item.card = ""; }  // chosen from the recording
    }

    private Item film(File1 file, Map<String, History.Row> seen) {
        JSONObject info = info("movie", file.id);
        Item item = new Item();
        common(item, info, file.entry);
        item.id = file.id;
        item.path = file.entry.optString("path");
        item.keys.add("movie:" + file.id);
        int year = info.optInt("year", file.entry.optInt("year"));
        item.heading = join(year > 0 ? String.valueOf(year) : "", list(info.optJSONArray("genres"), 3));
        state(item, seen);
        item.details = join(minutes(info.optInt("minutes")), rating(info), item.percent > 0 ? item.percent + "% watched" : "", Tech.of(item.path));
        return item;
    }

    private Item episode(File1 file, Map<String, History.Row> seen) {
        JSONObject info = info("tv", file.id), part = part(file.id, file.season, file.episodes.get(0));
        Item item = new Item();
        common(item, info, file.entry);
        item.id = item.show = file.id;
        item.path = file.entry.optString("path");
        item.season = file.season;
        for (long episode : file.episodes) { item.episodes.add(episode); item.keys.add("tv:" + file.id + ":" + file.season + ":" + episode); }
        if (file.season == DATED) item.heading = "Recorded " + recorded(file.episodes.get(0));
        else item.heading = "S" + file.season + " E" + file.episodes.get(0) + (file.episodes.size() > 1 ? "-" + file.episodes.get(file.episodes.size() - 1) : "")
                + (part.optString("title").isEmpty() ? "" : "  \u2022  " + part.optString("title"));
        if (!part.optString("plot").isEmpty()) item.plot = part.optString("plot");
        state(item, seen);
        item.details = join(minutes(part.optInt("minutes")), rating(part), day(part.optString("date")), item.percent > 0 ? item.percent + "% watched" : "", Tech.of(item.path));
        return item;
    }

    private Item show(String id, List<File1> files, String root, Map<String, History.Row> seen) {
        JSONObject info = info("tv", id);
        Item item = new Item();
        common(item, info, files.get(0).entry);
        item.id = item.show = id;
        item.root = root;
        Set<Integer> seasons = new HashSet<>();
        item.watched = true;
        for (File1 file : files) {
            seasons.add(file.season);
            for (long episode : file.episodes) {
                History.Row row = seen.get("tv:" + id + ":" + file.season + ":" + episode);
                item.watched &= row != null && row.watched && row.position == 0;
            }
        }
        item.heading = join(info.optInt("year") > 0 ? String.valueOf(info.optInt("year")) : "", list(info.optJSONArray("genres"), 3));
        String tech = "";
        for (File1 file : files) if (tech.isEmpty()) tech = Tech.of(file.entry.optString("path"));
        item.details = join(count(seasons.size(), "season"), count(files.size(), "episode"), rating(info), tech);
        return item;
    }

    private static void state(Item item, Map<String, History.Row> seen) {
        item.watched = true;
        for (String key : item.keys) { History.Row row = seen.get(key); item.watched &= row != null && row.watched && row.position == 0; }
        History.Row row = seen.get(item.keys.get(0));
        if (row != null && row.position > 0 && row.total > 0) { item.position = row.position; item.percent = Math.max(1, (int) (100 * row.position / row.total)); }
    }

    // ---- words

    static String picture(String path, String size) {
        return path.isEmpty() ? "" : path.startsWith("/storage/") || path.startsWith("/sdcard/") ? path : "https://image.tmdb.org/t/p/" + size + path;
    }

    static String join(String... parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) if (part != null && !part.isEmpty()) text.append(text.length() == 0 ? "" : "  \u2022  ").append(part);
        return text.toString();
    }

    static String count(int number, String word) { return number + " " + word + (number == 1 ? "" : "s"); }
    private static String minutes(int minutes) { return minutes > 0 ? count(minutes, "min") : ""; }
    private static String rating(JSONObject info) { double r = info.optDouble("rating", 0); return r > 0 ? String.format(Locale.UK, "%.1f\u2605", r) : ""; }

    private static String list(JSONArray words, int most) {
        List<String> found = new ArrayList<>();
        for (int n = 0; words != null && n < Math.min(most, words.length()); n++) found.add(words.optString(n));
        return String.join(", ", found);
    }

    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};

    static String day(String date) {
        if (!date.matches("\\d{4}-(0[1-9]|1[0-2])-\\d\\d")) return "";
        return Integer.parseInt(date.substring(8)) + " " + MONTHS[Integer.parseInt(date.substring(5, 7)) - 1] + " " + date.substring(0, 4);
    }

    /** From a number such as 2612292244. */
    private static String recorded(long when) {
        String t = String.format(Locale.UK, "%010d", when);
        return day("20" + t.substring(0, 2) + "-" + t.substring(2, 4) + "-" + t.substring(4, 6)) + ", " + t.substring(6, 8) + ":" + t.substring(8);
    }

    private static String words(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.UK).replace("&", " and ").replaceAll("\\p{M}|['\u2019]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** A title to sort by: without The, A or An, and with Film 2 before Film 10. */
    static String order(String title) {
        String text = words(title).replaceFirst("^(the|an?) (?=.)", "");
        StringBuilder padded = new StringBuilder();
        for (String word : text.split(" ")) padded.append(word.matches("\\d{1,9}") ? String.format(Locale.UK, "%010d", Integer.parseInt(word)) : word).append(' ');
        return padded.toString();
    }
}
