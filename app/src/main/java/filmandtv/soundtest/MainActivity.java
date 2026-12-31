package filmandtv.soundtest;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Suggests a few files of each sound format, going by their names, and lets the user browse for others. */
public class MainActivity extends Activity {
    private static final Pattern VIDEO = Pattern.compile(".*\\.(mkv|mp4|m4v|ts|m2ts|avi|mov|webm)$", Pattern.CASE_INSENSITIVE);
    private static final int EACH = 3;

    private static class Row {
        final String text; final File file;
        Row(String text, File file) { this.text = text; this.file = file; }
        @Override public String toString() { return text; }
    }

    private final Map<String, Pattern> formats = new LinkedHashMap<>();
    private final Map<String, List<File>> suggested = new LinkedHashMap<>();
    private final List<File> roots = new ArrayList<>();
    private ArrayAdapter<Row> rows;
    private ListView list;
    private TextView where;
    private File folder;  // null on the first page
    private volatile boolean looking, checked;
    private final List<File> films = new ArrayList<>(), marked = new ArrayList<>(), unmarked = new ArrayList<>();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String given = getIntent().getStringExtra("path");
        if (given != null) {  // asked for one film, over adb
            startActivity(new Intent(this, PlayActivity.class).putExtra("path", given));
            finish();
            return;
        }
        String atmos = "atmos", hd = "true-?hd", plus = "(ddp|dd\\+|e-?ac-?3)";
        formats.put("Dolby TrueHD Atmos", Pattern.compile("(?=.*" + hd + ")(?=.*" + atmos + ").*"));
        formats.put("Dolby TrueHD", Pattern.compile("(?=.*" + hd + ")(?!.*" + atmos + ").*"));
        formats.put("Dolby Digital Plus Atmos", Pattern.compile("(?!.*" + hd + ")(?=.*(" + plus + "|web))(?=.*" + atmos + ").*"));
        formats.put("Dolby Digital Plus", Pattern.compile("(?=.*" + plus + ")(?!.*" + atmos + ").*"));
        formats.put("DTS-HD or DTS:X", Pattern.compile(".*dts[-. ]?(hd|x|ma).*"));
        formats.put("DTS", Pattern.compile("(?=.*dts)(?!.*dts[-. ]?(hd|x|ma)).*"));
        formats.put("Dolby Digital", Pattern.compile(".*([^a-z]dd[ .]?[25][ .][01]|[^e-]ac-?3).*"));
        formats.put("AAC", Pattern.compile(".*aac.*"));
        formats.put("FLAC or PCM", Pattern.compile(".*(flac|l?pcm).*"));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int edge = Math.round(32 * getResources().getDisplayMetrics().density);
        page.setPadding(edge, edge / 2, edge, 0);
        TextView title = new TextView(this);
        title.setText("Sound Test 0.4");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        where = new TextView(this);
        where.setTextSize(15);
        where.setTextColor(0xFFB8B8C2);
        where.setPadding(0, edge / 8, 0, edge / 4);
        rows = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        list = new ListView(this);
        list.setAdapter(rows);
        list.setOnItemClickListener((a, view, position, id) -> open(rows.getItem(position)));
        page.addView(title);
        page.addView(where);
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) begin();
        else requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) begin();
        else where.setText("This app needs permission to read your files. Open it again and choose Allow.");
    }

    private void begin() {
        roots.add(Environment.getExternalStorageDirectory());
        for (File outer : getExternalFilesDirs(null)) {  // one on each drive: <drive>/Android/data/<app>/files
            if (outer == null) continue;
            String path = outer.getPath();
            int at = path.indexOf("/Android/data/");
            if (at > 0) addRoot(new File(path.substring(0, at)));
        }
        File[] drives = new File("/storage").listFiles();
        if (drives != null) for (File drive : drives) {
            if (!drive.getName().equals("emulated") && !drive.getName().equals("self") && drive.canRead()) addRoot(drive);
        }
        show(null);
        looking = true;
        new Thread(() -> {
            for (int n = roots.size() - 1; n >= 0; n--) look(roots.get(n), 0);  // the USB drive first
            looking = false;
            runOnUiThread(() -> { if (folder == null && !isDestroyed()) show(null); });
            for (File film : films) {
                if (isDestroyed() || (marked.size() >= EACH && unmarked.size() >= EACH)) break;
                List<Mkv.Sub> subs = Mkv.subtitles(film);
                boolean[] partial = Mkv.partial(subs, 0);
                boolean labelled = false, guessed = false, whole = false;
                for (int n = 0; n < partial.length; n++) {
                    if (!subs.get(n).english()) continue;
                    boolean says = subs.get(n).forced || Subs.named(subs.get(n).name, Subs.FORCED);
                    labelled |= says;
                    guessed |= partial[n] && !says && !Subs.named(subs.get(n).name, new String[] {"sign", "song", "commentary"});
                    whole |= !partial[n];
                }
                synchronized (suggested) {
                    if (labelled && marked.size() < EACH) marked.add(film);
                    else if (!labelled && guessed && whole && unmarked.size() < EACH) unmarked.add(film);
                }
            }
            checked = true;
            runOnUiThread(() -> { if (folder == null && !isDestroyed()) show(null); });
        }).start();
    }

    private void addRoot(File root) {
        for (File known : roots) if (known.getPath().equals(root.getPath())) return;
        roots.add(root);
    }

    private void look(File place, int depth) {
        File[] inside = place.listFiles();
        if (inside == null || depth > 6 || isDestroyed()) return;
        Arrays.sort(inside);
        for (File file : inside) {
            String name = file.getName().toLowerCase(Locale.UK);
            if (file.isDirectory()) {
                if (!name.startsWith(".") && !(depth == 0 && name.equals("android"))) look(file, depth + 1);
            } else if (VIDEO.matcher(name).matches() && !name.contains("sample")) {
                if (name.endsWith(".mkv") && films.size() < 2000) films.add(file);
                for (Map.Entry<String, Pattern> format : formats.entrySet()) {
                    if (!format.getValue().matcher(name).matches()) continue;
                    synchronized (suggested) {
                        List<File> found = suggested.computeIfAbsent(format.getKey(), k -> new ArrayList<>());
                        if (found.size() < EACH) found.add(file);
                    }
                    break;
                }
            }
        }
    }

    private void show(File place) {
        folder = place;
        rows.clear();
        if (place == null) {
            where.setText("Your sound system says it takes: " + Sound.accepted(this)
                    + "\n" + (looking ? "Looking for files to try..." : "Files to try, going by their names. Or browse the folders at the end."));
            rows.add(new Row("Frame rate matching is " + (matching() ? "ON" : "OFF") + ".   Select to turn it " + (matching() ? "off" : "on"), null));
            synchronized (suggested) {
                if (!looking && !checked) rows.add(new Row("Looking for films with forced subtitles...", null));
                for (File film : marked) rows.add(new Row("Forced subtitles:   " + film.getName(), film));
                for (File film : unmarked) rows.add(new Row("Forced, but not labelled:   " + film.getName(), film));
                for (String format : formats.keySet()) {
                    for (File file : suggested.getOrDefault(format, new ArrayList<>())) rows.add(new Row(format + ":   " + file.getName(), file));
                }
            }
            for (File root : roots) {
                rows.add(new Row("Browse " + (root.getPath().contains("emulated") ? "the Shield's own storage" : "drive " + root.getName()), root));
            }
        } else {
            where.setText(place.getPath());
            File[] inside = place.listFiles();
            if (inside != null) {
                Arrays.sort(inside, (a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1) : a.getName().compareToIgnoreCase(b.getName()));
                for (File file : inside) {
                    if (file.getName().startsWith(".")) continue;
                    if (file.isDirectory()) rows.add(new Row("[ " + file.getName() + " ]", file));
                    else if (VIDEO.matcher(file.getName()).matches()) rows.add(new Row(file.getName(), file));
                }
            }
            if (rows.isEmpty()) where.setText(place.getPath() + "\nNo videos or folders here. Press Back.");
        }
        list.setSelection(folder == null && rows.getCount() > 1 ? 1 : 0);
        list.requestFocus();
    }

    private boolean matching() { return getSharedPreferences("settings", MODE_PRIVATE).getBoolean("matching", true); }

    private void open(Row row) {
        if (row.file == null) {
            if (row.text.startsWith("Looking")) return;
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("matching", !matching()).apply();
            show(null);
            return;
        }
        if (row.file.isDirectory()) show(row.file);
        else startActivity(new Intent(this, PlayActivity.class).putExtra("path", row.file.getPath()));
    }

    @Override public void onBackPressed() {
        if (folder == null) { super.onBackPressed(); return; }
        for (File root : roots) if (root.getPath().equals(folder.getPath())) { show(null); return; }
        show(folder.getParentFile());
    }
}
