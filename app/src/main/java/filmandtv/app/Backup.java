package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Everything that the app knows, in a file on the Shield and another on the drive with the films: the library, what has been watched, YouTube,
 * chosen pictures, and the settings. The user asked for the keys and passwords to be in it, so it is private to them.
 */
final class Backup {
    private static final String FOLDER = "Film and TV backup", NOW = "filmandtv-backup.json", BEFORE = "filmandtv-backup-previous.json";
    private static final String[] PREFERENCES = {"settings", "rates"};
    private static final long DAY = 86400_000L;
    private static final AtomicBoolean busy = new AtomicBoolean();

    private static String when(long time) { return new SimpleDateFormat("EEE d MMM yyyy, HH:mm", Locale.UK).format(new Date(time)); }

    /** The drive that most of the library is on. */
    static File drive(JSONArray sections) {
        for (int n = 0; sections != null && n < sections.length(); n++) {
            java.util.regex.Matcher in = java.util.regex.Pattern.compile("^(/storage/[^/]+)/").matcher(sections.optJSONArray(n).optString(0));
            if (in.find() && !in.group(1).equals("/storage/emulated")) return new File(in.group(1));
        }
        return new File("/storage/emulated/0");
    }

    // ---- making one

    private static JSONObject everything(Context context) throws IOException, JSONException {
        JSONObject all = new JSONObject().put("made", System.currentTimeMillis()).put("library", Library.get().copy());
        JSONArray watched = new JSONArray();
        for (History.Row row : Library.get().history.rows().values()) watched.put(new JSONObject().put("key", row.key).put("show", row.show).put("season", row.season).put("episode", row.episode)
                .put("position", row.position).put("total", row.total).put("watched", row.watched ? 1 : 0).put("updated", row.updated));
        all.put("history", watched);
        File youtube = new File(context.getFilesDir(), "youtube.json");
        if (youtube.exists()) all.put("youtube", new JSONObject(new String(Library.read(youtube), StandardCharsets.UTF_8)));
        if (Earlier.file(context).exists()) all.put("earlier", Earlier.get(context));
        for (String name : PREFERENCES) {
            JSONObject held = new JSONObject();
            for (Map.Entry<String, ?> one : context.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
                if (one.getKey().matches("os_(token|until|host|as)")) continue;  // it logs in again
                if (one.getValue() instanceof java.util.Set) { held.put(one.getKey(), new JSONArray().put("Set").put(new JSONArray((java.util.Set<?>) one.getValue()).toString())); continue; }
                held.put(one.getKey(), new JSONArray().put(one.getValue().getClass().getSimpleName()).put(String.valueOf(one.getValue())));
            }
            all.put(name, held);
        }
        JSONObject pictures = new JSONObject();
        File[] frames = new File(context.getFilesDir(), "frames").listFiles();
        if (frames != null) for (File frame : frames) pictures.put(frame.getName(), Base64.encodeToString(Library.read(frame), Base64.NO_WRAP));
        return all.put("frames", pictures);
    }

    /** Makes one on the Shield and one on the drive, each keeping the one before. Returns what to say. Slow: not for the main thread. */
    private static String make(Context context) {
        if (!busy.compareAndSet(false, true)) return "It is being done already.";
        try {
            JSONObject all = everything(context);
            File own = new File("/storage/emulated/0"), drive = drive(Library.get().sections());
            String here = put(all, own), there = drive.equals(own) ? here : put(all, drive);
            if (here.isEmpty() || there.isEmpty()) context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putLong("backed_up", System.currentTimeMillis()).apply();
            Log.i("FilmTV", "backup: Shield " + (here.isEmpty() ? "done" : here) + ", " + drive + " " + (there.isEmpty() ? "done" : there));
            if (here.isEmpty() && there.isEmpty()) return drive.equals(own) ? "Backed up on the Shield" : "Backed up on the Shield and on the drive";
            return here.isEmpty() ? "Backed up on the Shield only. " + there : there.isEmpty() ? "Backed up on the drive only. " + here : here;
        } catch (IOException | JSONException e) {
            Log.e("FilmTV", "backup", e);
            return "The backup could not be made.";
        } finally { busy.set(false); }
    }

    /** Returns what went wrong, or "". */
    private static String put(JSONObject all, File place) {
        File folder = new File(place, FOLDER), now = new File(folder, NOW), before = new File(folder, BEFORE), part = new File(folder, NOW + ".new");
        if (place.list() == null) return "The drive is not connected.";
        if (!folder.isDirectory() && !folder.mkdirs()) return "Android did not allow the app to write there.";
        try {
            Library.write(part, all);
            if (new JSONObject(new String(Library.read(part), StandardCharsets.UTF_8)).getJSONObject("library").getJSONArray("files").length() != all.getJSONObject("library").getJSONArray("files").length()) return "The backup could not be read back.";
        } catch (IOException | JSONException e) { Log.e("FilmTV", "backup", e); return "The backup could not be written."; }
        if (now.exists() && (before.exists() && !before.delete() || !now.renameTo(before))) Log.i("FilmTV", "backup: the one before was not kept");
        return part.renameTo(now) ? "" : "The backup could not be finished.";
    }

    /** When the last one was made, for Settings. */
    static String last(Context context) {
        long time = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getLong("backed_up", 0);
        return time == 0 ? "never" : when(time);
    }

    /** Once a day, by itself. */
    static void daily(Context context) {
        if (System.currentTimeMillis() - context.getSharedPreferences("settings", Context.MODE_PRIVATE).getLong("backed_up", 0) < DAY) return;
        new Thread(() -> make(context)).start();
    }

    static void ask(Activity on) {
        new Thread(() -> {
            String said = make(on.getApplicationContext());
            on.runOnUiThread(() -> { if (!on.isDestroyed()) Toast.makeText(on, said, Toast.LENGTH_LONG).show(); });
        }).start();
    }

    // ---- going back to one

    /** {drive: what it is called}. Android does not let an app look in /storage for itself. */
    static Map<File, String> drives(Context context) {
        Map<File, String> found = new java.util.LinkedHashMap<>();
        found.put(new File("/storage/emulated/0"), "Shield");
        for (android.os.storage.StorageVolume one : context.getSystemService(android.os.storage.StorageManager.class).getStorageVolumes()) {
            if (one.isPrimary() || !android.os.Environment.MEDIA_MOUNTED.equals(one.getState())) continue;
            File at = android.os.Build.VERSION.SDK_INT >= 30 ? one.getDirectory() : one.getUuid() == null ? null : new File("/storage", one.getUuid());
            if (at != null) found.put(at, one.getDescription(context));
        }
        if (Library.get() != null) found.putIfAbsent(drive(Library.get().sections()), "Drive");
        Log.i("FilmTV", "drives: " + found);
        return found;
    }

    /** The backups on the drives, newest first. */
    private static List<File> found(Context context) {
        List<File> found = new ArrayList<>();
        for (File one : drives(context).keySet()) for (String name : new String[] {NOW, BEFORE}) { File file = new File(new File(one, FOLDER), name); if (file.canRead()) found.add(file); }
        found.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return found;
    }

    /** Lets the user choose one. Quiet is to say nothing if there is none. */
    static void restore(Activity on, boolean quiet) {
        new Thread(() -> {
            List<File> all = found(on);
            String[] names = new String[all.size()];
            for (int n = 0; n < names.length; n++) names[n] = when(all.get(n).lastModified()) + (all.get(n).getPath().startsWith("/storage/emulated/") ? "   (Shield)" : "   (drive)");
            on.runOnUiThread(() -> {
                if (on.isDestroyed()) return;
                if (names.length == 0) { if (!quiet) Toast.makeText(on, "There is no backup on the drives.", Toast.LENGTH_LONG).show(); return; }
                new AlertDialog.Builder(on).setTitle(quiet ? "Bring everything back from a backup?" : "Go back to which backup?").setItems(names, (d, n) -> {
                    if (quiet) { bring(on, all.get(n)); return; }
                    AlertDialog sure = new AlertDialog.Builder(on).setTitle("Go back to this one?").setMessage(names[n] + "\n\nWhat the app has now, such as what you've watched since, is replaced. Your films are not touched.")
                            .setNegativeButton("Cancel", null).setPositiveButton("Go back", (x, y) -> bring(on, all.get(n))).create();
                    sure.show();
                    sure.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
                }).show();
            });
        }).start();
    }

    private static void bring(Activity on, File from) {
        Context context = on.getApplicationContext();
        Toast.makeText(on, "Bringing it back...", Toast.LENGTH_LONG).show();
        new Thread(() -> {
            try {
                JSONObject all = new JSONObject(new String(Library.read(from), StandardCharsets.UTF_8)), library = all.getJSONObject("library"), pictures = all.optJSONObject("frames");
                library.getJSONArray("files");  // or it isn't one
                JSONArray watched = all.getJSONArray("history");
                if (pictures != null) for (Iterator<String> i = pictures.keys(); i.hasNext(); ) {
                    String name = new File(i.next()).getName();
                    File folder = new File(context.getFilesDir(), "frames");
                    folder.mkdirs();
                    try (FileOutputStream out = new FileOutputStream(new File(folder, name))) { out.write(Base64.decode(pictures.getString(name), Base64.NO_WRAP)); }
                }
                if (all.optJSONObject("youtube") != null) Library.write(new File(context.getFilesDir(), "youtube.json"), all.getJSONObject("youtube"));
                if (all.optJSONObject("earlier") != null) Library.write(Earlier.file(context), all.getJSONObject("earlier"));
                Library.write(new File(context.getFilesDir(), "library.json"), library);
                History history = new History(context);
                history.getWritableDatabase().delete("watch", null, null);
                history.bring(watched);
                history.close();
                for (String name : PREFERENCES) if (all.optJSONObject(name) != null) settings(context.getSharedPreferences(name, Context.MODE_PRIVATE), all.getJSONObject(name));
                Log.i("FilmTV", "restored " + library.getJSONArray("files").length() + " videos and " + watched.length() + " watched");
                on.startActivity(Intent.makeRestartActivityTask(new Intent(on, HomeActivity.class).getComponent()));  // it all begins again with them
                Runtime.getRuntime().exit(0);
            } catch (IOException | JSONException | RuntimeException e) {
                Log.e("FilmTV", "restore", e);
                on.runOnUiThread(() -> { if (!on.isDestroyed()) Toast.makeText(on, "That backup could not be read.", Toast.LENGTH_LONG).show(); });
            }
        }).start();
    }

    private static void settings(SharedPreferences to, JSONObject from) throws JSONException {
        SharedPreferences.Editor edit = to.edit().clear();
        for (Iterator<String> i = from.keys(); i.hasNext(); ) {
            String name = i.next(), kind = from.getJSONArray(name).getString(0), value = from.getJSONArray(name).getString(1);
            switch (kind) {
                case "Boolean": edit.putBoolean(name, Boolean.parseBoolean(value)); break;
                case "Integer": edit.putInt(name, Integer.parseInt(value)); break;
                case "Long": edit.putLong(name, Long.parseLong(value)); break;
                case "Float": edit.putFloat(name, Float.parseFloat(value)); break;
                case "Set":
                    java.util.Set<String> all = new java.util.HashSet<>();
                    JSONArray words = new JSONArray(value);
                    for (int n = 0; n < words.length(); n++) all.add(words.getString(n));
                    edit.putStringSet(name, all);
                    break;
                default: edit.putString(name, value);
            }
        }
        if (!edit.commit()) throw new JSONException("the settings were not saved");
    }

    private Backup() {}
}
