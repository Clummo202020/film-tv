package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What was watched before the app, as another add-on in Kodi noted it. It is kept apart from the app's own history, and used to know which
 * shows have been finished: so it doesn't hide anything, change Next Episodes or offer anything for deleting.
 */
final class Earlier {
    private static final int DEEP = 16;
    private static final long LONGEST = 120_000;
    private static JSONObject held;

    static File file(Context context) { return new File(context.getFilesDir(), "earlier.json"); }

    /** {titles: {id: title}, tv: [[id, season, episode]], films: [[id, title]]}, or an empty one. */
    static synchronized JSONObject get(Context context) {
        if (held == null) {
            held = new JSONObject();
            try { if (file(context).exists()) held = new JSONObject(new String(Library.read(file(context)), StandardCharsets.UTF_8)); }
            catch (IOException | JSONException e) { Log.e("FilmTV", "earlier", e); }
        }
        return held;
    }

    static String title(Context context, String id) {
        JSONObject titles = get(context).optJSONObject("titles");
        return titles == null ? "" : titles.optString(id);
    }

    /** Adds its episodes to those of the app, by show. */
    static void add(Context context, Map<String, List<History.Row>> shows) {
        JSONArray all = get(context).optJSONArray("tv");
        for (int n = 0; all != null && n < all.length(); n++) {
            JSONArray one = all.optJSONArray(n);
            History.Row row = new History.Row();
            row.show = one.optString(0);
            row.season = one.optInt(1);
            row.episode = one.optLong(2);
            row.key = "tv:" + row.show + ":" + row.season + ":" + row.episode;
            row.watched = true;
            shows.computeIfAbsent(row.show, k -> new ArrayList<>()).add(row);
        }
    }

    static List<String> films(Context context) {
        List<String> found = new ArrayList<>();
        JSONArray all = get(context).optJSONArray("films");
        for (int n = 0; all != null && n < all.length(); n++) found.add(all.optJSONArray(n).optString(1));
        found.sort(String.CASE_INSENSITIVE_ORDER);
        return found;
    }

    // ---- bringing it in

    /** Looks through the drives, and asks before it takes anything. */
    static void find(Activity on, Runnable then) {
        Context context = on.getApplicationContext();
        Toast.makeText(on, "Looking for it on the drives...", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            Map<String, String> titles = new HashMap<>(), films = new LinkedHashMap<>();
            Map<String, JSONArray> episodes = new LinkedHashMap<>();
            int places = 0;
            for (File one : search(new ArrayList<>(Backup.drives(context).keySet()))) if (read(context, one, titles, episodes, films)) places++;
            boolean any = places > 0;
            String what = titles.size() + " shows and " + films.size() + " films, from your Kodi backup.\n\nThey're used for your watched history and new seasons. Your library and Next Episodes stay as they are.";
            on.runOnUiThread(() -> {
                if (on.isDestroyed()) return;
                if (!any) { new AlertDialog.Builder(on).setTitle("Nothing found").setMessage("Copy the file watched.db to the Download folder on the Shield, and try again.").setPositiveButton("OK", null).show(); return; }
                new AlertDialog.Builder(on).setTitle("Bring these in?").setMessage(what).setNegativeButton("Cancel", null).setPositiveButton("Bring in", (d, n) -> {
                    try {
                        JSONArray tv = new JSONArray(), movies = new JSONArray();
                        for (JSONArray row : episodes.values()) tv.put(row);
                        for (Map.Entry<String, String> film : films.entrySet()) movies.put(new JSONArray().put(film.getKey()).put(film.getValue()));
                        JSONObject made = new JSONObject().put("titles", new JSONObject(titles)).put("tv", tv).put("films", movies);
                        Library.write(file(context), made);
                        synchronized (Earlier.class) { held = made; }
                        Log.i("FilmTV", "earlier: " + titles.size() + " shows, " + tv.length() + " episodes, " + films.size() + " films");
                        then.run();
                    } catch (IOException | JSONException e) {
                        Log.e("FilmTV", "earlier", e);
                        Toast.makeText(on, "It could not be saved.", Toast.LENGTH_LONG).show();
                    }
                }).show();
            });
        }).start();
    }

    /** Every watched.db on the drives, newest first. */
    private static List<File> search(List<File> drives) {
        List<File> found = new ArrayList<>();
        ArrayDeque<File> left = new ArrayDeque<>(drives);
        ArrayDeque<Integer> deep = new ArrayDeque<>(Collections.nCopies(drives.size(), 0));
        long until = System.currentTimeMillis() + LONGEST;
        int looked = 0;
        while (!left.isEmpty() && System.currentTimeMillis() < until) {
            File folder = left.poll();
            int depth = deep.poll();
            File[] all = folder.listFiles();
            looked++;
            if (all != null) for (File one : all) {
                if (one.getName().equals("watched.db")) { if (one.isFile()) found.add(one); }
                else if (depth < DEEP && !one.getName().equals("Thumbnails") && one.isDirectory()) { left.add(one); deep.add(depth + 1); }
            }
        }
        found.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        Log.i("FilmTV", "earlier: looked in " + looked + " folders, found " + found.size() + (left.isEmpty() ? "" : ", ran out of time"));
        return found;
    }

    /** Reads a copy, as opening one can change it. False if it is some other file. */
    private static boolean read(Context context, File from, Map<String, String> titles, Map<String, JSONArray> episodes, Map<String, String> films) {
        File copy = new File(context.getCacheDir(), "earlier.db");
        SQLiteDatabase.deleteDatabase(copy);
        try {
            Files.copy(from.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING);
            File late = new File(from.getPath() + "-wal");  // what Kodi had not put in its place yet
            if (late.exists()) Files.copy(late.toPath(), new File(copy.getPath() + "-wal").toPath(), StandardCopyOption.REPLACE_EXISTING);
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(copy.getPath(), null, SQLiteDatabase.OPEN_READWRITE, bad -> {});
                 Cursor c = db.rawQuery("SELECT db_type, media_id, season, episode, title FROM watched", null)) {
                while (c.moveToNext()) {
                    String id = c.getString(1), title = c.isNull(4) ? "" : c.getString(4);
                    if (id == null || !id.matches("\\d+")) continue;
                    if ("movie".equals(c.getString(0))) { films.putIfAbsent(id, title); continue; }
                    if (!"episode".equals(c.getString(0)) || c.getInt(2) < 1) continue;
                    titles.putIfAbsent(id, title);
                    episodes.putIfAbsent(id + ":" + c.getInt(2) + ":" + c.getInt(3), new JSONArray().put(id).put(c.getInt(2)).put(c.getInt(3)));
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {
            Log.i("FilmTV", "earlier: not " + from.getName() + " in " + from.getParentFile().getName() + ": " + e.getClass().getSimpleName());
            return false;
        } finally { SQLiteDatabase.deleteDatabase(copy); }
    }

    private Earlier() {}
}
