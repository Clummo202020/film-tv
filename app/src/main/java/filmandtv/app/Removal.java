package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Deletes a film, an episode or a recording from the drive, once the user has said so. */
final class Removal {
    private static final List<String> SUBTITLES = Arrays.asList(".srt", ".sub", ".idx", ".ass", ".ssa", ".smi", ".sup", ".vtt");
    private static final Pattern LANGUAGE = Pattern.compile("(?:[. _-][a-z]{2,8}){0,3}");

    /** Asks first. Then is run if it has gone. */
    static void ask(Activity on, Item item, String question, Runnable then) {
        File file = new File(item.path);
        AlertDialog box = new AlertDialog.Builder(on).setTitle(question)
                .setMessage(item.name() + "\n\n" + file.getName() + "\n" + size(file.length()) + "\n\nThis can't be undone.")
                .setPositiveButton("Delete", (d, n) -> remove(on, item, then)).setNegativeButton("Keep", null).create();
        box.show();
        box.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }

    /** Asks about a recording that has just been watched to the end, if there is one. */
    static void afterWatching(Activity on, Runnable then) {
        Item item = Library.finished;
        Library.finished = null;
        if (item != null && new File(item.path).exists()) ask(on, item, "Finished with this one?", then);
    }

    private static void remove(Activity on, Item item, Runnable then) {
        long size = new File(item.path).length();
        new Thread(() -> {
            String problem;
            try { problem = Scanner.delete(on.getApplicationContext(), item); }
            catch (Exception e) { Log.e("FilmTV", "delete", e); problem = "Something went wrong."; }
            String said = problem;
            on.runOnUiThread(() -> {
                if (on.isDestroyed()) return;
                if (said.isEmpty()) { Toast.makeText(on, "Deleted. " + size(size) + " freed.", Toast.LENGTH_LONG).show(); then.run(); }
                else new AlertDialog.Builder(on).setTitle("It was not deleted").setMessage(said).setPositiveButton("OK", null).show();
            });
        }).start();
    }

    /** Deletes the file, its subtitles, and its folder if nothing is left in there. Returns what went wrong, or "". */
    static String files(String path, String root) {
        File top = new File(root), file = new File(path), folder = file.getParentFile();
        if (root.isEmpty() || !path.startsWith(top.getPath() + "/") || path.contains("/../")) return "It is not in one of your library folders.";
        if (top.list() == null) return "The drive is not connected.";
        List<String> beside = folder == null || folder.list() == null ? new ArrayList<>() : subtitlesOf(file.getName(), Arrays.asList(folder.list()));
        if (file.exists() && (!file.delete() || file.exists())) return "Android did not allow the app to delete it.";
        for (String name : beside) if (!new File(folder, name).delete()) Log.i("FilmTV", "could not delete " + name);
        while (folder != null && folder.getPath().startsWith(top.getPath() + "/")) {
            String[] left = folder.list();
            if (left == null || left.length > 0 || !folder.delete()) break;
            folder = folder.getParentFile();
        }
        return "";
    }

    private static String stem(String name) { int dot = name.lastIndexOf('.'); return (dot < 0 ? name : name.substring(0, dot)).toLowerCase(Locale.ROOT); }

    /** The subtitle files in a folder that belong to one video, by name. Not those of a video that is still there. */
    static List<String> subtitlesOf(String name, List<String> files) {
        String stem = stem(name);
        List<String> found = new ArrayList<>();
        for (String file : files) {
            String own = stem(file), lower = file.toLowerCase(Locale.ROOT);
            boolean mine = own.startsWith(stem) && LANGUAGE.matcher(own.substring(Math.min(own.length(), stem.length()))).matches();
            boolean subtitles = false;
            for (String end : SUBTITLES) subtitles |= lower.endsWith(end);
            for (String other : files) if (Names.isVideo(other) && !other.equals(name) && own.startsWith(stem(other)) && stem(other).length() >= stem.length()) mine = false;
            if (mine && subtitles) found.add(file);
        }
        return found;
    }

    static String size(long bytes) { return bytes >= 1e9 ? String.format(Locale.UK, "%.1f GB", bytes / 1e9) : Math.round(bytes / 1e6) + " MB"; }

    private Removal() {}
}
