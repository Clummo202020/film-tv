package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.bumptech.glide.Glide;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** What the user can put right or change: the folders, the artwork, which episode a recording is, and files that are finished with. */
final class Edits {
    private static final int[] PLACES = {12, 19, 26, 33, 40, 47, 54, 61, 68, 75, 82, 88};  // how far through a recording to look for a picture

    private static void say(Activity on, String what) { Toast.makeText(on, what, Toast.LENGTH_LONG).show(); }

    private interface Work { String run() throws IOException, JSONException; }

    /** Does something on another thread, says what went wrong if it did, and otherwise runs then. */
    private static void work(Activity on, Work what, Runnable then) {
        new Thread(() -> {
            String problem;
            try { problem = what.run(); }
            catch (IOException e) { Log.i("FilmTV", "edit: " + e); problem = "TMDB could not be reached."; }
            catch (JSONException e) { Log.e("FilmTV", "edit", e); problem = "Something went wrong."; }
            String said = problem;
            on.runOnUiThread(() -> { if (on.isDestroyed()) return; if (said.isEmpty()) then.run(); else say(on, said); });
        }).start();
    }

    // ---- choosing a picture

    interface Chosen { void is(int number); }

    /** A list with pictures. Each is an address, a file, a bitmap or null. */
    static void pictures(Activity on, String title, List<String> names, List<?> pictures, boolean wide, Chosen then) {
        float scale = on.getResources().getDisplayMetrics().widthPixels / 1920f;
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(on, 0, names) {
            @Override public View getView(int n, View old, ViewGroup parent) {
                LinearLayout line = new LinearLayout(on);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(Math.round(44 * scale), Math.round(12 * scale), Math.round(30 * scale), Math.round(12 * scale));
                ImageView picture = new ImageView(on);
                picture.setScaleType(wide ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
                line.addView(picture, new LinearLayout.LayoutParams(Math.round(288 * scale), Math.round(162 * scale)));
                Object one = pictures.get(n);
                if (one instanceof Bitmap) picture.setImageBitmap((Bitmap) one); else if (one != null && !one.equals("")) Glide.with(on).load(one).into(picture);
                TextView words = new TextView(on);
                words.setText(names.get(n));
                words.setTextColor(Look.WHITE);
                words.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30 * scale);
                words.setPadding(Math.round(30 * scale), 0, 0, 0);
                line.addView(words);
                return line;
            }
        };
        new AlertDialog.Builder(on).setTitle(title).setAdapter(adapter, (d, n) -> then.is(n)).show();
    }

    // ---- artwork

    static void artwork(Activity on, Item item, Runnable then) {
        String kind = item.show.isEmpty() ? "movie" : "tv", key = kind + ":" + item.id;
        String[] names = {"Background", "Landscape picture", "Logo"}, fields = {"fanart", "card", "logo"}, groups = {"backdrops", "backdrops", "logos"}, sizes = {"w780", "w780", "w500"};
        new AlertDialog.Builder(on).setTitle("Change artwork").setItems(names, (d, n) -> {
            say(on, "Getting pictures...");
            List<String> paths = new ArrayList<>(), about = new ArrayList<>(), shown = new ArrayList<>();
            work(on, () -> {
                JSONObject raw = Scanner.tmdb(on).ask("/" + kind + "/" + item.id + "/images", "include_image_language", "en,null");
                JSONArray all = raw.optJSONArray(groups[n]);
                List<JSONObject> some = new ArrayList<>();
                for (int i = 0; all != null && i < all.length() && some.size() < 60; i++) if (!all.optJSONObject(i).optString("file_path").endsWith(".svg")) some.add(all.optJSONObject(i));
                some.sort(Comparator.comparing(one -> one.isNull("iso_639_1") != (n < 2)));  // a background is best without words, and the others with them
                paths.add(""); about.add("The usual one"); shown.add("");
                for (JSONObject one : some) {
                    paths.add(one.optString("file_path"));
                    about.add(names[n] + " " + paths.indexOf(one.optString("file_path")) + "\n" + one.optInt("width") + " x " + one.optInt("height"));
                    shown.add(Library.picture(one.optString("file_path"), sizes[n]));
                }
                return some.isEmpty() ? "TMDB has no other pictures of that kind." : "";
            }, () -> pictures(on, names[n], about, shown, n < 2, chosen -> work(on, () -> Scanner.edit(on, (data, tmdb) -> {
                JSONObject every = data.optJSONObject("artwork") == null ? new JSONObject() : data.getJSONObject("artwork"), mine = every.optJSONObject(key) == null ? new JSONObject() : every.getJSONObject(key);
                JSONObject details = data.getJSONObject("details");
                if (chosen > 0) {
                    JSONObject now = details.getJSONObject(key);
                    if (n == 0 && now.optString("card").isEmpty() && !now.optString("fanart").isEmpty()) {  // the landscape picture stays as it was
                        now.put("card", now.getString("fanart"));
                        mine.put("card", now.getString("fanart"));
                    }
                    now.put(fields[n], paths.get(chosen));
                }
                else {
                    mine.remove(fields[n]);
                    JSONObject usual = tmdb.details(kind, item.id);
                    if (n == 1 && mine.has("fanart")) mine.put("card", usual.optString("fanart"));
                    for (String field : new String[] {"fanart", "card", "logo", "poster"}) if (mine.has(field)) usual.put(field, mine.get(field));
                    details.put(key, usual);
                }
                if (chosen > 0) mine.put(fields[n], paths.get(chosen));
                data.put("artwork", every.put(key, mine));
            }), then)));
        }).show();
    }

    // ---- recordings

    private static JSONObject file(JSONObject data, String path) throws JSONException {
        JSONArray files = data.getJSONArray("files");
        for (int n = 0; n < files.length(); n++) if (files.getJSONObject(n).optString("path").equals(path)) return files.getJSONObject(n);
        throw new JSONException("not in the library");
    }

    static void episode(Activity on, Item item, Runnable then) {
        List<String> names = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        work(on, () -> {
            JSONObject details = Library.get().copy().optJSONObject("details"), info = details == null ? null : details.optJSONObject("tv:" + item.id);
            JSONArray seasons = info == null ? null : info.optJSONArray("seasons");
            for (int n = seasons == null ? -1 : seasons.length() - 1; n >= 0; n--) if (seasons.getJSONObject(n).optInt("count", 1) > 0 && seasons.getJSONObject(n).optInt("number") > 0) { names.add(seasons.getJSONObject(n).optString("name")); numbers.add(seasons.getJSONObject(n).optInt("number")); }
            for (int n = 0; seasons != null && n < seasons.length(); n++) if (seasons.getJSONObject(n).optInt("number") == 0) { names.add(seasons.getJSONObject(n).optString("name")); numbers.add(0); }
            return names.isEmpty() ? "Use Fix match to choose the right show first." : "";
        }, () -> {
            names.add("I don't know (show the date)");
            new AlertDialog.Builder(on).setTitle(item.title).setItems(names.toArray(new String[0]), (d, n) -> {
                if (n == numbers.size()) { place(on, item, Names.DATED, 0, null, then); return; }
                List<String> parts = new ArrayList<>();
                List<Long> which = new ArrayList<>();
                JSONArray[] season = {null};
                work(on, () -> {
                    season[0] = Scanner.tmdb(on).season(item.id, numbers.get(n));
                    for (int i = 0; i < season[0].length(); i++) {
                        JSONObject one = season[0].getJSONObject(i);
                        String day = Library.day(one.optString("date"));
                        parts.add(one.optInt("number") + ".  " + one.optString("title") + (day.isEmpty() ? "" : "   (" + day + ")"));
                        which.add(one.optLong("number"));
                    }
                    return parts.isEmpty() ? "TMDB has no episodes for that." : "";
                }, () -> new AlertDialog.Builder(on).setTitle(item.heading).setItems(parts.toArray(new String[0]), (x, i) -> place(on, item, numbers.get(n), which.get(i), season[0], then)).show());
            }).show();
        });
    }

    private static void place(Activity on, Item item, int season, long episode, JSONArray parts, Runnable then) {
        work(on, () -> Scanner.edit(on, (data, tmdb) -> {
            JSONObject file = file(data, item.path);
            long number = season == Names.DATED ? Long.parseLong(file.getString("recorded").substring(2)) : episode;
            long before = file.getJSONArray("episodes").optLong(0);
            Library.get().history.move("tv:" + item.id + ":" + file.optInt("season") + ":" + before, "tv:" + item.id + ":" + season + ":" + number, season, number);
            file.put("season", season).put("episodes", new JSONArray().put(number)).put("chosen", true);
            if (parts != null) data.getJSONObject("seasons").put(item.id + ":" + season, parts);
        }), then);
    }

    /** Lets the user pick a picture from a recording. */
    static void frame(Activity on, Item item, Runnable then) {
        say(on, "Looking through the recording...");
        List<Bitmap> taken = new ArrayList<>();
        List<Object> shown = new ArrayList<>();
        List<String> names = new ArrayList<>();
        work(on, () -> {
            MediaMetadataRetriever from = new MediaMetadataRetriever();
            try {
                from.setDataSource(item.path);
                long length = Long.parseLong(from.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                for (int place : PLACES) {
                    Bitmap one = from.getFrameAtTime(length * 1000 * place / 100, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                    if (one == null) continue;
                    taken.add(one.getWidth() > 1280 ? Bitmap.createScaledBitmap(one, 1280, 1280 * one.getHeight() / one.getWidth(), true) : one);
                    names.add(place + "% of the way through");
                }
            } catch (RuntimeException e) { Log.i("FilmTV", "frame: " + e); }
            finally { try { from.release(); } catch (Exception e) { Log.i("FilmTV", "frame: " + e); } }
            return taken.isEmpty() ? "No pictures could be taken from it." : "";
        }, () -> {
            shown.addAll(taken);
            names.add("The usual picture");
            shown.add(null);
            pictures(on, "Choose a picture", names, shown, true, n -> work(on, () -> {
                File folder = new File(on.getFilesDir(), "frames"), made = new File(folder, Integer.toHexString(item.path.hashCode()) + "-" + System.currentTimeMillis() + ".jpg");  // a new name each time, as pictures are remembered by name
                if (n < taken.size()) {
                    folder.mkdirs();
                    try (FileOutputStream out = new FileOutputStream(made)) { taken.get(n).compress(Bitmap.CompressFormat.JPEG, 88, out); }
                }
                return Scanner.edit(on, (data, tmdb) -> {
                    JSONObject file = file(data, item.path);
                    if (!file.optString("picture").isEmpty() && !new File(file.optString("picture")).delete()) Log.i("FilmTV", "an old picture stayed");
                    if (n < taken.size()) file.put("picture", made.getPath()); else file.remove("picture");
                });
            }, then));
        });
    }

    // ---- files that are finished with

    static void watched(Activity on, Runnable then) {
        List<Item> found = new ArrayList<>();
        List<Long> sizes = new ArrayList<>();
        work(on, () -> {
            for (Item item : Library.get().finished()) { item.position = new File(item.path).length(); if (item.position > 0) found.add(item); }
            found.sort(Comparator.comparing(item -> -item.position));
            for (Item item : found) sizes.add((long) item.position);
            return found.isEmpty() ? "There is nothing watched to delete." : "";
        }, () -> {
            String[] names = new String[found.size()];
            boolean[] ticked = new boolean[names.length];
            for (int n = 0; n < names.length; n++) names[n] = found.get(n).name().replaceAll("\\s*\u2022\\s*", ", ").replaceAll("\\s+", " ") + "   " + Removal.size(sizes.get(n));
            AlertDialog box = new AlertDialog.Builder(on).setTitle("Tick what to delete").setMultiChoiceItems(names, ticked, null).setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete...", (d, w) -> {
                        List<Item> chosen = new ArrayList<>();
                        long size = 0;
                        for (int n = 0; n < ticked.length; n++) if (ticked[n]) { chosen.add(found.get(n)); size += sizes.get(n); }
                        if (chosen.isEmpty()) { say(on, "Nothing was ticked"); return; }
                        String all = Library.count(chosen.size(), "file") + ", " + Removal.size(size);
                        AlertDialog sure = new AlertDialog.Builder(on).setTitle("Delete these?").setMessage(all + "\n\nThis can't be undone.").setNegativeButton("Keep", null).setPositiveButton("Delete", (x, y) -> {
                            say(on, "Deleting...");
                            int[] done = {0};
                            work(on, () -> {
                                String problem = "";
                                for (Item item : chosen) { String said = Scanner.delete(on, item); if (said.isEmpty()) done[0]++; else problem = said; }
                                return problem.isEmpty() ? "" : Library.count(done[0], "file") + " deleted. " + problem;
                            }, () -> { say(on, "Deleted " + all); then.run(); });
                        }).create();
                        sure.show();
                        sure.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
                    }).create();
            box.show();
        });
    }

    // ---- folders

    static void folders(Activity on, Runnable then) {
        List<String> names = new ArrayList<>(Collections.singletonList("Add a folder..."));
        JSONArray all = Library.get().sections();
        for (int n = 0; n < all.length(); n++) names.add(all.optJSONArray(n).optString(1) + "\n" + plain(all.optJSONArray(n).optString(0)) + (all.optJSONArray(n).optBoolean(2) ? ", to watch again" : ""));
        CharSequence[] shown = new CharSequence[names.size()];
        for (int n = 0; n < shown.length; n++) {
            int cut = names.get(n).indexOf('\n');
            android.text.SpannableString one = new android.text.SpannableString(names.get(n));
            if (cut > 0) { one.setSpan(new android.text.style.ForegroundColorSpan(Look.GREY), cut, one.length(), 0); one.setSpan(new android.text.style.RelativeSizeSpan(0.8f), cut, one.length(), 0); }
            shown[n] = one;
        }
        new AlertDialog.Builder(on).setTitle("Library folders").setItems(shown, (d, n) -> { if (n == 0) browse(on, null, then); else folder(on, all.optJSONArray(n - 1), n - 1, then); }).show();
    }

    /** A path in words. */
    private static String plain(String path) {
        return path.replaceFirst("^/(storage/emulated/0|sdcard)/?", "Shield/").replaceFirst("^/storage/[^/]+/", "Drive/").replaceFirst("/$", "").replace("/", "  \u203A  ");
    }

    private static void folder(Activity on, JSONArray section, int at, Runnable then) {
        String path = section.optString(0), name = section.optString(1);
        boolean again = section.optBoolean(2);
        List<String> names = new ArrayList<>(Arrays.asList("Rename...", again ? "Hide what I've watched in it" : "Always show what I've watched in it", "Stop using it"));
        if (at > 0) names.add("Move up");
        Runnable back = () -> { then.run(); folders(on, then); };
        new AlertDialog.Builder(on).setTitle(name).setItems(names.toArray(new String[0]), (d, n) -> {
            if (n == 0) {
                EditText typed = new EditText(on);
                typed.setText(name);
                typed.setSingleLine();
                typed.setSelectAllOnFocus(true);
                new AlertDialog.Builder(on).setTitle("What to call it").setView(Look.field(on, typed)).setPositiveButton("Save", (x, y) -> {
                    String now = typed.getText().toString().trim();
                    if (!now.isEmpty()) change(on, path, one -> one.put(1, now), back);
                }).show();
            }
            if (n == 1) change(on, path, one -> one.put(2, !again), back);
            if (n == 2) {
                AlertDialog sure = new AlertDialog.Builder(on).setTitle("Stop using " + name + "?").setMessage("It goes from the app. Your files will not be deleted.").setNegativeButton("Keep", null)
                        .setPositiveButton("Stop using it", (x, y) -> change(on, path, null, back)).create();
                sure.show();
                sure.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
            }
            if (n == 3) work(on, () -> Scanner.edit(on, (data, tmdb) -> {
                JSONArray all = data.getJSONArray("sections"), made = new JSONArray();
                for (int i = 0; i < all.length(); i++) made.put(all.get(i == at - 1 ? at : i == at ? at - 1 : i));
                data.put("sections", made);
            }), back);
        }).show();
    }

    private interface Section { void to(JSONArray one) throws JSONException; }

    private static void change(Activity on, String path, Section what, Runnable then) {
        work(on, () -> Scanner.edit(on, (data, tmdb) -> {
            JSONArray all = data.getJSONArray("sections"), made = new JSONArray(), files = data.getJSONArray("files"), left = new JSONArray();
            for (int n = 0; n < all.length(); n++) {
                JSONArray one = all.getJSONArray(n);
                if (!one.optString(0).equals(path)) { made.put(one); continue; }
                if (what != null) { what.to(one); made.put(one); }
            }
            data.put("sections", made);
            if (what != null) return;
            for (int n = 0; n < files.length(); n++) if (!files.getJSONObject(n).optString("root").equals(path)) left.put(files.getJSONObject(n));
            data.put("files", left);
        }), then);
    }

    /** Goes through the folders on the drives. Null is the list of drives. */
    private static void browse(Activity on, File at, Runnable then) {
        List<File> inside = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (at == null) {
            for (java.util.Map.Entry<File, String> drive : Backup.drives(on).entrySet()) { inside.add(drive.getKey()); names.add(drive.getValue()); }
        } else {
            names.add("Use this folder");
            inside.add(null);
            File[] all = at.listFiles(File::isDirectory);
            if (all != null) { Arrays.sort(all, Comparator.comparing(one -> Library.order(one.getName()))); for (File one : all) if (!one.getName().startsWith(".")) { inside.add(one); names.add(one.getName()); } }
        }
        new AlertDialog.Builder(on).setTitle(at == null ? "Which drive?" : plain(at.getPath() + "/")).setItems(names.toArray(new String[0]), (d, n) -> {
            if (inside.get(n) != null) { browse(on, inside.get(n), then); return; }
            String path = at.getPath() + "/", taken = taken(Library.get().sections(), path);
            if (!taken.isEmpty()) { say(on, taken); return; }
            work(on, () -> Scanner.edit(on, (data, tmdb) -> {
                if (data.optJSONArray("sections") == null) data.put("sections", new JSONArray());
                data.getJSONArray("sections").put(new JSONArray().put(path).put(at.getName()).put(again(path)));
            }), () -> { say(on, "Added. Looking through it now..."); then.run(); });
        }).setNegativeButton("Cancel", null).show();
    }

    /** Whether the name of a folder says that it is for things to watch again. */
    static boolean again(String path) { String words = path.toLowerCase(Locale.UK).replaceAll("[^a-z]+", " "); return words.contains("again") || words.contains("rewatch"); }

    /** What is wrong with adding a folder, or "". */
    static String taken(JSONArray sections, String path) {
        for (int n = 0; n < sections.length(); n++) {
            String one = sections.optJSONArray(n).optString(0), name = sections.optJSONArray(n).optString(1);
            if (one.equals(path)) return "That one is there already, as " + name;
            if (path.startsWith(one)) return "That is inside " + name + ", so it is there already";
            if (one.startsWith(path)) return name + " is inside that. Stop using " + name + " first";
        }
        return "";
    }

    private Edits() {}
}
