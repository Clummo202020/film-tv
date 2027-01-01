package filmandtv.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Looks for films and shows that have come or gone, and finds out about the new ones. Runs on its own thread. */
final class Scanner {
    private static final int DEEPEST = 8;
    private static final long GROWING = 120_000, TRY_AGAIN = 7 * 86400_000L;
    private static final AtomicBoolean busy = new AtomicBoolean();

    /** What a scan found. changed is false when the library is as it was. */
    static final class Result { boolean changed; int added, removed, growing; final List<String> titles = new ArrayList<>(); String problem = ""; }

    private final Context context;
    private final Library library;
    private final Tmdb tmdb;
    private final JSONObject data, details, seasons, tried;
    private final Map<String, String> known = new HashMap<>();  // {what the file is called: its id}
    private final Set<String> fresh = new HashSet<>();  // asked about in this scan
    private final Result result = new Result();

    static boolean isBusy() { return busy.get(); }

    /** Returns null if a scan is already going on. Slow: not for the main thread. */
    static Result scan(Context context) throws JSONException {
        Library library = Library.get();
        if (library == null || !busy.compareAndSet(false, true)) return null;
        try { return new Scanner(context, library).run(); }
        finally { busy.set(false); }
    }

    private Scanner(Context context, Library library) throws JSONException {
        this.context = context;
        this.library = library;
        SharedPreferences settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        String key = settings.getString("tmdb_key", "");
        tmdb = key.isEmpty() ? null : new Tmdb(settings.getString("tmdb_base", Tmdb.BASE), key, settings.getString("region", "GB"));
        data = library.copy();  // so that the home screen can go on using the old one
        details = child("details");
        seasons = child("seasons");
        tried = child("tried");
    }

    private JSONObject child(String name) throws JSONException {
        if (data.optJSONObject(name) == null) data.put(name, new JSONObject());
        return data.getJSONObject(name);
    }

    private static String key(JSONObject file) { return Names.key(file.optString("kind"), file.optString("title"), file.optInt("year")); }
    private static boolean unknown(JSONObject file) { return file.optString("id").startsWith("name:"); }

    private Result run() throws JSONException {
        long began = System.currentTimeMillis();
        JSONArray old = data.getJSONArray("files"), sections = data.optJSONArray("sections");
        Map<String, JSONObject> before = new HashMap<>();
        for (int n = 0; n < old.length(); n++) {
            JSONObject file = old.getJSONObject(n);
            before.put(file.optString("path"), file);
            if (!unknown(file)) known.put(key(file), file.optString("id"));
        }
        Map<String, JSONObject> now = new LinkedHashMap<>();
        Set<String> there = new HashSet<>();  // the folders that could be looked in
        List<JSONObject> added = new ArrayList<>();
        for (int n = 0; sections != null && n < sections.length(); n++) {
            String root = sections.getJSONArray(n).optString(0);
            File folder = new File(root);
            if (folder.listFiles() == null) continue;  // an unplugged drive must not lose its films
            there.add(root);
            walk(folder, root, new ArrayList<>(), before, now, added);
        }
        for (JSONObject file : before.values()) {
            if (!there.contains(file.optString("root"))) now.putIfAbsent(file.optString("path"), file);
            else if (!now.containsKey(file.optString("path"))) result.removed++;
        }
        result.added = added.size();
        boolean learned = false;
        Map<String, List<JSONObject>> wanted = new LinkedHashMap<>();
        for (JSONObject file : now.values()) {
            if (!file.has("id") || unknown(file) && began - tried.optLong(key(file)) > TRY_AGAIN) wanted.computeIfAbsent(key(file), k -> new ArrayList<>()).add(file);
        }
        for (Map.Entry<String, List<JSONObject>> group : wanted.entrySet()) learned |= match(group.getKey(), group.getValue(), began);
        for (JSONObject file : added) learned |= learn(file);
        learned |= place(now.values());
        result.changed = result.added > 0 || result.removed > 0 || learned;
        if (result.changed) {
            data.put("files", new JSONArray(now.values()));
            for (JSONObject file : added) {
                JSONObject info = details.optJSONObject(file.optString("kind") + ":" + file.optString("id"));
                String title = info == null ? file.optString("title") : info.optString("title");
                if (!result.titles.contains(title)) result.titles.add(title);
            }
            library.replace(context, data);
        }
        Log.i("FilmTV", "scan: " + now.size() + " videos, " + result.added + " new, " + result.removed + " gone, " + result.growing + " growing, "
                + (System.currentTimeMillis() - began) + " ms " + result.titles + " " + result.problem);
        return result;
    }

    private void walk(File folder, String root, List<String> parents, Map<String, JSONObject> before, Map<String, JSONObject> now, List<JSONObject> added) throws JSONException {
        File[] inside = folder.listFiles();
        if (inside == null) {  // could not be read this time: keep what was in it
            for (JSONObject file : before.values()) if (file.optString("path").startsWith(folder.getPath() + "/")) now.putIfAbsent(file.optString("path"), file);
            return;
        }
        Arrays.sort(inside);
        for (File file : inside) {
            String name = file.getName();
            if (file.isDirectory()) {
                if (parents.size() >= DEEPEST || name.startsWith(".") || Names.SKIP.contains(name.toLowerCase(java.util.Locale.ROOT))) continue;
                List<String> deeper = new ArrayList<>(parents);
                deeper.add(name);
                walk(file, root, deeper, before, now, added);
            } else if (Names.isVideo(name)) {
                String path = root + file.getPath().substring(new File(root).getPath().length() + 1);
                if (now.containsKey(path)) continue;
                JSONObject entry = before.get(path);
                if (entry == null) {
                    if (System.currentTimeMillis() - file.lastModified() < GROWING) { result.growing++; continue; }  // still being copied or recorded
                    Names.Found found = Names.identify(name, parents);
                    entry = new JSONObject().put("kind", found.kind).put("title", found.title).put("year", found.year).put("path", path).put("name", name).put("root", root);
                    if (found.kind.equals("tv")) entry.put("season", found.season).put("episodes", new JSONArray(found.episodes));
                    if (!found.recorded.isEmpty()) entry.put("recorded", found.recorded);
                    added.add(entry);
                }
                now.put(path, entry);
            }
        }
    }

    /** Finds out which title some files are. They all have the same name. Returns whether that changed anything. */
    private boolean match(String key, List<JSONObject> files, long time) throws JSONException {
        JSONObject first = files.get(0);
        String kind = first.optString("kind"), id = known.get(key);
        if (id == null && tmdb != null && result.problem.isEmpty()) {
            try {
                long found = tmdb.find(kind, first.optString("title"), first.optInt("year"));
                if (found > 0) known.put(key, id = String.valueOf(found));
                else tried.put(key, time);
            } catch (IOException e) { result.problem = String.valueOf(e.getMessage()); }
        }
        String none = "name:" + Names.simple(first.optString("title")) + ":" + (kind.equals("movie") ? first.optInt("year") : 0);
        boolean changed = id == null && tried.has(key);
        for (JSONObject file : files) {
            String was = file.optString("id");
            file.put("id", id == null ? none : id);
            if (id != null && !was.isEmpty()) { library.history.rename(kind, was, id); changed = true; }
        }
        if (id != null) for (JSONObject file : files) changed |= learn(file);
        return changed;
    }

    /** Gets the details of a file's title, and of its season. Returns whether there was anything new. */
    private boolean learn(JSONObject file) throws JSONException {
        if (tmdb == null || unknown(file) || !file.has("id")) return false;
        String kind = file.optString("kind"), id = file.optString("id");
        boolean learned = false;
        try {
            JSONObject held = details.optJSONObject(kind + ":" + id);
            // a show that goes on may have a new season since
            if (fresh.add(kind + id) && (held == null || kind.equals("tv") && !held.optString("status").equals("Ended"))) {
                JSONObject found = tmdb.details(kind, id);
                JSONObject chosen = data.optJSONObject("artwork");  // pictures the user has picked
                chosen = chosen == null ? null : chosen.optJSONObject(kind + ":" + id);
                if (chosen != null) for (java.util.Iterator<String> names = chosen.keys(); names.hasNext(); ) { String name = names.next(); found.put(name, chosen.get(name)); }
                details.put(kind + ":" + id, found);
                learned = true;
            }
            if (kind.equals("tv") && file.optInt("season") != Names.DATED) learned |= season(id, file.optInt("season"), file.optJSONArray("episodes") == null ? 0 : file.getJSONArray("episodes").optLong(0));
        } catch (FileNotFoundException e) { return learned;  // no such season
        } catch (IOException e) { if (result.problem.isEmpty()) result.problem = String.valueOf(e.getMessage()); }
        return learned;
    }

    /** Gets a season, unless it is held and has that episode in it. */
    private boolean season(String id, int season, long episode) throws IOException, JSONException {
        JSONArray held = seasons.optJSONArray(id + ":" + season);
        for (int n = 0; held != null && n < held.length(); n++) if (episode == 0 || held.getJSONObject(n).optLong("number") == episode) return false;
        if (!fresh.add("season" + id + ":" + season)) return false;
        seasons.put(id + ":" + season, tmdb.season(id, season));
        return true;
    }

    // ---- TV recordings, which are only known by when they were made

    private boolean place(Iterable<JSONObject> files) throws JSONException {
        Map<String, List<JSONObject>> shows = new LinkedHashMap<>();
        for (JSONObject file : files) {
            if (file.optInt("season") == Names.DATED && file.has("recorded") && !file.optBoolean("chosen") && !unknown(file)) shows.computeIfAbsent(file.optString("id"), k -> new ArrayList<>()).add(file);
        }
        boolean placed = false;
        for (Map.Entry<String, List<JSONObject>> show : shows.entrySet()) {
            JSONObject info = details.optJSONObject("tv:" + show.getKey());
            if (info == null || info.optJSONArray("seasons") == null) continue;
            show.getValue().sort(Comparator.comparing(f -> f.optString("recorded")));
            TreeMap<Integer, JSONArray> parts = new TreeMap<>();
            for (JSONObject file : show.getValue()) for (int n : recent(info.getJSONArray("seasons"), Names.recordedAt(file.optString("recorded")).toLocalDate().toString())) {
                try { if (tmdb != null && seasons.optJSONArray(show.getKey() + ":" + n) == null) placed |= season(show.getKey(), n, 0); }
                catch (IOException e) { continue; }
                parts.put(n, seasons.optJSONArray(show.getKey() + ":" + n) == null ? new JSONArray() : seasons.getJSONArray(show.getKey() + ":" + n));
            }
            for (Map.Entry<JSONObject, int[]> one : placeOne(show.getValue(), info.getJSONArray("seasons"), parts).entrySet()) {
                JSONObject file = one.getKey();
                int season = one.getValue()[0], episode = one.getValue()[1];
                library.history.move("tv:" + show.getKey() + ":" + Names.DATED + ":" + file.getJSONArray("episodes").optLong(0), "tv:" + show.getKey() + ":" + season + ":" + episode, season, episode);
                file.put("season", season).put("episodes", new JSONArray().put(episode));
                placed = true;
            }
        }
        return placed;
    }

    /** Television's day runs past midnight. */
    private static String day(JSONObject file) { return Names.recordedAt(file.optString("recorded")).minusHours(5).toLocalDate().toString(); }

    /** The same rules as the Kodi add-on's place_recordings. */
    static Map<JSONObject, int[]> placeOne(List<JSONObject> files, JSONArray seasons, TreeMap<Integer, JSONArray> parts) {
        Map<JSONObject, int[]> placed = new LinkedHashMap<>();
        Map<String, List<JSONObject>> days = new TreeMap<>();
        for (JSONObject file : files) days.computeIfAbsent(day(file), k -> new ArrayList<>()).add(file);
        for (Map.Entry<String, List<JSONObject>> made : days.entrySet()) {
            List<int[]> shown = new ArrayList<>();
            for (Map.Entry<Integer, JSONArray> part : parts.entrySet()) for (int n = 0; n < part.getValue().length(); n++) {
                if (part.getValue().optJSONObject(n).optString("date").equals(made.getKey())) shown.add(new int[] {part.getKey(), part.getValue().optJSONObject(n).optInt("number")});
            }
            if (shown.size() == made.getValue().size()) for (int n = 0; n < shown.size(); n++) placed.put(made.getValue().get(n), shown.get(n));
        }
        int real = 0;
        for (int n = 0; n < seasons.length(); n++) if (seasons.optJSONObject(n).optInt("number") > 0) real++;
        if (placed.isEmpty() && real > 0 && !files.isEmpty()) {
            List<Integer> recent = recent(seasons, day(files.get(0)));
            int season = recent.isEmpty() ? 0 : recent.get(recent.size() - 1);
            JSONArray newest = parts.getOrDefault(season, new JSONArray());
            boolean past = newest.length() == files.size() && (newest.length() > 1 || real == 1);
            for (int n = 0; past && n < newest.length(); n++) { String date = newest.optJSONObject(n).optString("date"); past = !date.isEmpty() && date.compareTo(day(files.get(0))) < 0; }
            if (past) for (int n = 0; n < newest.length(); n++) placed.put(files.get(n), new int[] {season, newest.optJSONObject(n).optInt("number")});
        }
        return placed;
    }

    /** The last two seasons that had begun by a date, oldest first. */
    private static List<Integer> recent(JSONArray seasons, String date) {
        List<JSONObject> begun = new ArrayList<>();
        for (int n = 0; n < seasons.length(); n++) {
            JSONObject s = seasons.optJSONObject(n);
            if (s.optInt("number") > 0 && !s.optString("date").isEmpty() && s.optString("date").compareTo(date) <= 0) begun.add(s);
        }
        begun.sort(Comparator.<JSONObject, String>comparing(s -> s.optString("date")).thenComparingInt(s -> s.optInt("number")));
        List<Integer> numbers = new ArrayList<>();
        for (JSONObject s : begun.subList(Math.max(0, begun.size() - 2), begun.size())) numbers.add(s.optInt("number"));
        return numbers;
    }

    /** Deletes the file of a film or an episode, and takes it out of the library. Returns what went wrong, or "". */
    static String delete(Context context, Item item) throws JSONException {
        Library library = Library.get();
        for (int n = 0; n < 60 && !busy.compareAndSet(false, true); n++) {  // a scan would put it back
            if (n == 59) return "The app is still looking for changes. Try again in a moment.";
            android.os.SystemClock.sleep(500);
        }
        try {
            JSONObject data = library.copy();
            JSONArray files = data.getJSONArray("files"), left = new JSONArray(), sections = data.optJSONArray("sections");
            String root = "";
            for (int n = 0; n < files.length(); n++) {
                if (files.getJSONObject(n).optString("path").equals(item.path)) root = files.getJSONObject(n).optString("root");
                else left.put(files.getJSONObject(n));
            }
            boolean ours = false;
            for (int n = 0; sections != null && n < sections.length(); n++) ours |= sections.getJSONArray(n).optString(0).equals(root);
            String problem = Removal.files(item.path, ours ? root : "");
            if (problem.isEmpty()) library.replace(context, data.put("files", left));
            Log.i("FilmTV", "delete: " + (problem.isEmpty() ? "done" : problem));
            return problem;
        } finally { busy.set(false); }
    }

    static Tmdb tmdb(Context context) {
        SharedPreferences settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        return new Tmdb(settings.getString("tmdb_base", Tmdb.BASE), settings.getString("tmdb_key", ""), settings.getString("region", "GB"));
    }

    interface Change { void to(JSONObject data, Tmdb tmdb) throws IOException, JSONException; }

    /** Changes the library, between scans. Returns what went wrong, or "". */
    static String edit(Context context, Change what) throws IOException, JSONException {
        for (int n = 0; n < 60 && !busy.compareAndSet(false, true); n++) {
            if (n == 59) return "The app is still looking for changes. Try again in a moment.";
            android.os.SystemClock.sleep(500);
        }
        try {
            JSONObject data = Library.get().copy();
            what.to(data, tmdb(context));
            Library.get().replace(context, data);
            return "";
        } finally { busy.set(false); }
    }

    // ---- putting a match right

    /** Titles to choose from: [{id, title, year}]. */
    static List<JSONObject> search(Context context, String kind, String title) throws IOException, JSONException {
        SharedPreferences settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        JSONArray found = new Tmdb(settings.getString("tmdb_base", Tmdb.BASE), settings.getString("tmdb_key", ""), "GB").search(kind, title, 0);
        List<JSONObject> results = new ArrayList<>();
        for (int n = 0; n < found.length(); n++) {
            JSONObject one = found.getJSONObject(n);
            results.add(new JSONObject().put("id", one.optLong("id")).put("title", one.optString("title", one.optString("name"))).put("year", Tmdb.year(one)));
        }
        return results;
    }

    /** Makes the files with this id, and the same name, another title. */
    static boolean fix(Context context, Item item, String id) throws JSONException {
        Library library = Library.get();
        if (library == null || !busy.compareAndSet(false, true)) return false;
        try {
            Scanner scanner = new Scanner(context, library);
            String kind = item.show.isEmpty() ? "movie" : "tv";
            JSONArray files = scanner.data.getJSONArray("files");
            Set<String> names = new HashSet<>();
            for (int n = 0; n < files.length(); n++) {
                JSONObject file = files.getJSONObject(n);
                if (file.optString("kind").equals(kind) && file.optString("id").equals(item.id) && (item.isShow() || file.optString("path").equals(item.path))) names.add(key(file));
            }
            for (int n = 0; n < files.length(); n++) if (names.contains(key(files.getJSONObject(n)))) {
                files.getJSONObject(n).put("id", id);
                scanner.learn(files.getJSONObject(n));
            }
            library.history.rename(kind, item.id, id);
            library.replace(context, scanner.data);
            return scanner.result.problem.isEmpty();
        } finally { busy.set(false); }
    }
}
