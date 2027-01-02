package filmandtv.live;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** What is to be recorded and what has been, kept in a file. Used by the screen and by the recorder, each on its own thread. */
final class Store {
    private static Store only;
    private final File file;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Recording> all = new ArrayList<>(), old = new ArrayList<>();  // old: made or not wanted, and deleted since: not to be recorded again
    private final List<Series> series = new ArrayList<>();
    Runnable changed = () -> { };

    static synchronized Store get(Context context) { if (only == null) only = new Store(context.getApplicationContext()); return only; }

    private Store(Context context) {
        this.context = context;
        file = new File(context.getFilesDir(), "recordings.json");
        if (!file.exists()) return;
        try {
            JSONObject kept = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            read(kept.optJSONArray("all"), all);
            read(kept.optJSONArray("old"), old);
            JSONArray each = kept.optJSONArray("series");
            for (int n = 0; each != null && n < each.length(); n++) {
                Series one = new Series();
                one.title = each.getJSONObject(n).optString("title"); one.guide = each.getJSONObject(n).optString("guide"); one.key = each.getJSONObject(n).optString("key"); one.channel = each.getJSONObject(n).optString("channel");
                series.add(one);
            }
        } catch (IOException | JSONException e) { Log.e("LiveTV", "recordings", e); }
    }

    private static void read(JSONArray from, List<Recording> into) { for (int n = 0; from != null && n < from.length(); n++) into.add(Recording.of(from.optJSONObject(n))); }

    /** Where recordings go: where a file manager can see them, if that is allowed, or in the app's own place. */
    static File folder(Context context) {
        File shared = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Live TV");
        if (context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED && (shared.isDirectory() || shared.mkdirs())) return shared;
        File own = new File(context.getExternalFilesDir(null), "Recordings");
        own.mkdirs();
        return own;
    }

    synchronized List<Recording> all() { return new ArrayList<>(all); }
    synchronized List<Series> series() { return new ArrayList<>(series); }
    synchronized List<Recording> had() { List<Recording> had = new ArrayList<>(old); for (Recording one : all) if (one.state == Recording.MADE || one.state == Recording.GOING) had.add(one); return had; }
    synchronized Recording find(String id) { for (Recording one : all) if (one.id.equals(id)) return one; return null; }

    /** The one that a programme is recorded by, to come or going on. */
    synchronized Recording of(String guide, Programme what) {
        if (guide.isEmpty()) return null;
        for (Recording one : all) if (one.state <= Recording.GOING && one.guide.equals(guide) && one.start < what.stop && one.stop > what.start && Math.min(one.stop, what.stop) - Math.max(one.start, what.start) > (what.stop - what.start) / 2) return one;
        return null;
    }

    synchronized Recording going(String key) { for (Recording one : all) if (one.state == Recording.GOING && one.key.equals(key)) return one; return null; }

    synchronized Series series(String title) { for (Series one : series) if (Series.plain(one.title).equals(Series.plain(title))) return one; return null; }

    synchronized void add(Recording one) { all.add(one); save(); }

    synchronized void add(Series one) { series.removeIf(s -> Series.plain(s.title).equals(Series.plain(one.title))); series.add(one); save(); }

    synchronized void remove(Series one) {
        series.remove(one);
        all.removeIf(r -> r.state == Recording.PLANNED && r.series.equals(one.title));
        save();
    }

    /** The plans of the series, all of them anew. */
    synchronized void plans(List<Recording> made) { all.removeIf(r -> r.state == Recording.PLANNED && !r.series.isEmpty()); all.addAll(made); save(); }

    /** Takes one off the list, with its files. What a series had or didn't want is remembered. */
    void remove(Recording one) {
        synchronized (this) {
            all.remove(one);
            if (!one.test && (one.state == Recording.MADE || one.state == Recording.PLANNED && !one.series.isEmpty())) { old.add(one); while (old.size() > 300) old.remove(0); }
            save();
        }
        for (Recording.Part part : new ArrayList<>(one.parts)) new File(part.file).delete();
    }

    synchronized void save() {
        try {
            JSONArray now = new JSONArray(), before = new JSONArray(), each = new JSONArray();
            for (Recording one : all) now.put(one.json());
            for (Recording one : old) before.put(one.json());
            for (Series one : series) each.put(new JSONObject().put("title", one.title).put("guide", one.guide).put("key", one.key).put("channel", one.channel));
            File part = new File(file.getPath() + ".part");
            try (FileOutputStream out = new FileOutputStream(part)) { out.write(new JSONObject().put("all", now).put("old", before).put("series", each).toString().getBytes(StandardCharsets.UTF_8)); out.getFD().sync(); }
            if (!part.renameTo(file)) throw new IOException("not replaced");
        } catch (IOException | JSONException e) { Log.e("LiveTV", "recordings", e); }
        main.post(() -> changed.run());
    }
}
