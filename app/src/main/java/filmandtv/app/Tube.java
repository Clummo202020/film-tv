package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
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
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The Concerts and YouTube rows: what is in them, what has been done with them, and opening a video in SmartTube. */
final class Tube {
    static final String CONCERT = "concert", VIDEO = "video", PAGE = "page:", RETRY = "retry", ADD = "add";
    private static final String[] KEPT = {"concerts", "concert_artists", "concert_backgrounds", "concert_removed", "channels", "channel_marks"};  // "channel_added" has those the user has added here, and "account" the name of the account
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK);
    private static Tube one;

    private final Context context;
    private final SharedPreferences settings;
    private final File file;
    private final JSONObject data;
    private final AtomicBoolean busy = new AtomicBoolean();

    static synchronized Tube get(Context from) {
        if (one == null) one = new Tube(from.getApplicationContext());
        return one;
    }

    private Tube(Context context) {
        this.context = context;
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        file = new File(context.getFilesDir(), "youtube.json");
        JSONObject held = new JSONObject();
        try { if (file.exists()) held = new JSONObject(new String(Library.read(file), StandardCharsets.UTF_8)); }
        catch (IOException | JSONException e) { Log.e("FilmTV", "youtube", e); }
        data = held;
    }

    /** The first time, what Kodi had, so that nothing that has been watched or removed comes back. */
    private synchronized void begin() {
        if (data.optBoolean("begun") || Library.get() == null) return;
        try {
            for (String name : KEPT) { Object had = Library.get().held(name); if (had != null && !data.has(name)) data.put(name, had); }
            data.put("begun", true);
            save();
        } catch (JSONException e) { Log.e("FilmTV", "youtube", e); }
    }

    private void save() {
        try { Library.write(file, data); } catch (IOException e) { Log.e("FilmTV", "could not save youtube.json", e); }
    }

    private JSONObject part(String name) { JSONObject held = data.optJSONObject(name); return held == null ? new JSONObject() : held; }
    private String key() { return settings.getString("youtube_key", "").trim(); }
    private String playlist() { return YouTube.playlist(settings.getString("concerts_list", "")); }

    private static List<JSONObject> list(JSONObject from, String name) {
        List<JSONObject> found = new ArrayList<>();
        JSONArray all = from.optJSONArray(name);
        for (int n = 0; all != null && n < all.length(); n++) if (all.optJSONObject(n) != null) found.add(all.optJSONObject(n));
        return found;
    }

    private static Set<String> names(JSONArray from) { Set<String> all = new HashSet<>(); for (int n = 0; from != null && n < from.length(); n++) all.add(from.optString(n)); return all; }

    private Set<String> marks(String name) {
        JSONObject marks = part("channel_marks");
        Set<String> all = names(marks.optJSONArray(name));
        JSONObject seen = marks.optJSONObject(name);  // {video: when}
        if (seen != null) for (java.util.Iterator<String> i = seen.keys(); i.hasNext(); ) all.add(i.next());
        return all;
    }

    /** Where a picture is. In the trial it is somewhere else. */
    private String at(String address) {
        String base = settings.getString("tube_base", "");
        return base.isEmpty() ? address : address.replaceFirst("^https:/", base);
    }

    // ---- the rows

    /** Puts the two rows before the last one. */
    synchronized void addTo(List<Library.Row> rows) {
        begin();
        if (key().isEmpty() || rows.isEmpty()) return;
        List<Item> concerts = playlist().isEmpty() ? new ArrayList<>() : concerts(false), videos = videos();
        if (!concerts.isEmpty()) rows.add(rows.size() - 1, new Library.Row("Concerts", concerts));
        if (!videos.isEmpty()) rows.add(rows.size() - 1, new Library.Row("YouTube", videos));
    }

    private static String join(String... parts) { return Library.join(parts); }

    private static String or(String... all) { for (String one : all) if (one != null && !one.isEmpty() && !one.equals("null")) return one; return ""; }

    private List<Item> concerts(boolean removed) {
        JSONObject held = part("concerts"), chosen = part("concert_backgrounds"), artists = held.optJSONObject("artists") == null ? new JSONObject() : held.optJSONObject("artists");
        Set<String> gone = names(data.optJSONArray("concert_removed"));
        List<JSONObject> all = list(held, "videos");
        String order = settings.getString("concerts_order", "playlist");
        if (order.equals("artist")) all.sort(Comparator.comparing((JSONObject v) -> Library.order(or(v.optString("artist"), v.optString("show")))).thenComparing(v -> v.optInt("year")).thenComparing(v -> v.optString("date")));
        if (order.equals("shuffled")) Collections.shuffle(all, new Random(LocalDate.now().toEpochDay()));  // the same all day
        List<Item> items = new ArrayList<>();
        for (JSONObject v : all) {
            if (gone.contains(v.optString("id")) != removed) continue;
            JSONObject artist = artists.optJSONObject(YouTube.simple(v.optString("artist")));
            if (artist == null) artist = new JSONObject();
            Item item = new Item();
            String picture = or(v.optString("picture"), YouTube.THUMBS + v.optString("id") + "/hqdefault.jpg"), name = v.optString("artist"), show = v.optString("show"), date = v.optString("date");
            item.action = CONCERT;
            item.video = v;
            item.title = or(name, show);
            item.heading = name.isEmpty() ? v.optInt("year") > 0 ? String.valueOf(v.optInt("year")) : "" : show;
            item.caption = name.isEmpty() ? show : name + "\n" + show;
            item.logo = at(or(artist.optString("logo")));
            item.tile = at(picture);
            item.fanart = at(or(chosen.optString(v.optString("id")), v.optString("fanart"), picture));
            item.spare = item.tile;
            item.poster = item.tile;
            item.details = join(or(artist.optString("genre")), date.isEmpty() ? "" : LocalDate.parse(date).format(DAY), v.optInt("length") > 0 ? Library.count(v.optInt("length") / 60, "min") : "");
            List<String> songs = new ArrayList<>();
            for (int n = 0; v.optJSONArray("songs") != null && n < v.optJSONArray("songs").length(); n++) songs.add(v.optJSONArray("songs").optString(n));
            item.plot = (v.optString("plot") + (songs.isEmpty() ? "" : (v.optString("plot").isEmpty() ? "" : "\n") + "Set list: " + String.join(", ", songs))).trim();
            items.add(item);
        }
        return items;
    }

    private static String ago(String when) {
        try {
            LocalDate day = Instant.parse(when).atZone(ZoneId.systemDefault()).toLocalDate();
            long days = ChronoUnit.DAYS.between(day, LocalDate.now());
            return days < 1 ? "Today" : days == 1 ? "Yesterday" : days < 7 ? days + " days ago" : day.format(DAY);
        } catch (java.time.format.DateTimeParseException e) { return ""; }
    }

    private String banner(String channel) {
        for (JSONObject one : list(part("channels"), "channels")) if (one.optString("id").equals(channel)) return or(one.optString("banner"));
        return "";
    }

    private Item video(JSONObject v, boolean seen) {
        Item item = new Item();
        item.action = VIDEO;
        item.video = v;
        item.watched = seen;
        item.title = v.optString("name");
        item.heading = v.optString("title");
        item.caption = v.optString("title");
        item.tile = at(v.optString("picture"));
        item.fanart = at(or(banner(v.optString("channel")), v.optString("picture")));
        item.spare = item.tile;
        item.poster = item.tile;
        item.details = join(ago(v.optString("when")), Library.count((int) Math.max(1, Math.round(v.optInt("length") / 60.0)), "min"));
        item.plot = v.optString("plot").replace("[CR]", "\n");  // as Kodi has it
        return item;
    }

    private Item page(String page, String title, String heading, String plot, String picture) {
        Item item = new Item();
        item.action = PAGE + page;
        item.title = title;
        item.heading = heading;
        item.plot = plot;
        item.fanart = item.poster = at(picture);
        return item;
    }

    private List<Item> videos() {
        JSONObject held = part("channels");
        List<JSONObject> channels = list(held, "channels");
        List<Item> items = new ArrayList<>();
        if (channels.isEmpty()) {
            if (held.optString("problem").isEmpty()) return items;
            Item item = page("", "YouTube", held.optString("problem"), held.optString("problem").contains("private") ? "On YouTube's website, go to Settings and then Privacy, and turn off Keep all my subscriptions private. Then select this to try again." : "Select this to try again.", "");
            item.action = RETRY;
            items.add(item);
            return items;
        }
        for (JSONObject v : YouTube.toWatch(held, marks("seen"), marks("hidden"), marks("only_latest"))) items.add(video(v, false));
        String art = "";
        for (JSONObject one : channels) art = or(art, one.optString("banner"));
        items.add(page("channels", "All Channels", Library.count(channels.size(), "channel"), "Every channel you subscribe to, with its latest videos, and what you have opened recently.", art));
        return items;
    }

    // ---- the pages

    static String heading(Context context, String page) {
        if (page.equals("channels")) return "All Channels";
        if (page.equals("opened")) return "Recently opened";
        if (page.equals("removed")) return "Removed concerts";
        for (JSONObject one : list(get(context).part("channels"), "channels")) if (page.endsWith(":" + one.optString("id"))) return one.optString("name");
        return "";
    }

    /** What is on a page. Slow for a channel: not for the main thread. */
    List<Item> page(String page) throws IOException, JSONException {
        List<Item> items = new ArrayList<>();
        if (page.equals("removed")) return concerts(true);
        Set<String> seen = marks("seen"), hidden = marks("hidden");
        if (page.equals("opened")) { for (JSONObject v : list(part("channel_marks"), "opened")) items.add(video(v, false)); return items; }
        List<JSONObject> channels = list(part("channels"), "channels");
        if (page.equals("channels")) {
            Item add = page("", "Add a channel...", Library.count(channels.size(), "channel") + (account().isEmpty() ? "" : ", from the account " + account()), "Add any channel by its name, whether you subscribe to it or not. If the account is not the one you watch with, change it in Settings.", "");
            add.action = ADD;
            items.add(add);
            if (!list(part("channel_marks"), "opened").isEmpty()) items.add(page("opened", "Recently opened", "", "The last videos that you opened, in case you want one of them again.", ""));
            for (JSONObject one : channels) {
                boolean off = hidden.contains(one.optString("id"));
                Item item = page("channel:" + one.optString("id"), one.optString("name"), off ? "Hidden from the row" : marks("only_latest").contains(one.optString("id")) ? "Only the latest is in the row" : "", "", or(one.optString("banner"), one.optString("picture")));
                item.video = new JSONObject().put("channel", one.optString("id"));
                item.watched = off;  // in grey
                items.add(item);
            }
            return items;
        }
        for (JSONObject one : channels) if (page.equals("channel:" + one.optString("id"))) for (JSONObject v : tube().latest(new JSONObject(one.toString()))) items.add(video(v, seen.contains(v.optString("id"))));
        return items;
    }

    // ---- looking for changes

    private YouTube tube() { return new YouTube(new Internet(), this::best, key(), System.currentTimeMillis() / 1000.0, 2100); }

    /** Looks for new concerts and videos on another thread, if it is time or the user asked. Then is run if there is something new to show. */
    void refresh(Activity on, boolean told, Runnable then) {
        if (key().isEmpty() || !busy.compareAndSet(false, true)) return;
        if (told) say(on, "Checking YouTube...");
        new Thread(() -> {
            String said = "";
            int count = -1;
            boolean changed = false;
            try {
                double now = System.currentTimeMillis() / 1000.0;
                JSONObject concerts = part("concerts"), channels = part("channels");
                if (!playlist().isEmpty() && (told || !playlist().equals(concerts.optString("playlist")) || now - concerts.optDouble("at", 0) > 1800)) {
                    JSONObject before = playlist().equals(concerts.optString("playlist")) ? concerts : new JSONObject();
                    keep("concerts", new JSONObject(before.toString()).put("at", now).put("playlist", playlist()));
                    JSONObject found = tube().concerts(playlist(), before, part("concert_artists"));
                    keep("concerts", found);
                    Set<String> had = new HashSet<>();
                    for (JSONObject v : list(before, "videos")) had.add(v.optString("id"));
                    int fresh = 0;
                    for (JSONObject v : list(found, "videos")) if (!had.contains(v.optString("id"))) fresh++;
                    if (fresh > 0) said = Library.count(fresh, "new concert");
                    changed = !String.valueOf(before.opt("videos")).equals(String.valueOf(found.opt("videos"))) || !String.valueOf(before.opt("artists")).equals(String.valueOf(found.opt("artists")));
                }
                if (told || YouTube.due(channels, now)) {
                    List<String> before = ids(channels);
                    keep("channels", new JSONObject(channels.toString()).put("at", now));
                    JSONObject found;
                    try { found = tube().channels(settings.getString("channels_owner", ""), playlist(), channels, marks("seen"), marks("hidden"), list(data, "channel_added"));
                        String owner = found.optString("owner");
                        if (!owner.isEmpty() && !owner.equals(part("account").optString("id"))) for (JSONObject one : tube().find(owner)) keep("account", one);
                    }
                    catch (YouTube.Problem e) {
                        found = new JSONObject(channels.toString()).put("at", now);
                        if (list(channels, "channels").isEmpty()) found.put("problem", e.getMessage());  // otherwise carry on with what there is
                        said = e.getMessage();
                    }
                    keep("channels", found);
                    List<String> after = ids(found);
                    Set<String> fresh = new HashSet<>(after);
                    fresh.removeAll(before);
                    if (!fresh.isEmpty()) said = join(said, Library.count(fresh.size(), "new video"));
                    count = list(found, "channels").size();
                    changed |= !after.equals(before) || count != list(channels, "channels").size();
                }
            } catch (Exception e) { Log.i("FilmTV", "youtube: " + e); if (said.isEmpty()) said = "YouTube could not be reached."; }
            finally { busy.set(false); }
            Log.i("FilmTV", "youtube: " + list(part("concerts"), "videos").size() + " concerts, " + list(part("channels"), "channels").size() + " channels, " + ids(part("channels")).size() + " to watch");
            String tell = (said.isEmpty() ? "Nothing new" : said) + (count < 0 ? "" : ", from " + Library.count(count, "channel"));
            boolean show = changed;
            on.runOnUiThread(() -> { if (on.isDestroyed()) return; if (told) say(on, tell); if (show) then.run(); });
        }).start();
    }

    private List<String> ids(JSONObject held) {
        List<String> all = new ArrayList<>();
        for (JSONObject v : YouTube.toWatch(held, marks("seen"), marks("hidden"), marks("only_latest"))) all.add(v.optString("id"));
        return all;
    }

    private synchronized void keep(String name, Object what) throws JSONException { data.put(name, what); save(); }

    private final class Internet implements YouTube.Net {
        byte[] bytes(String address) throws IOException {
            HttpURLConnection link = (HttpURLConnection) new URL(at(address)).openConnection();
            link.setConnectTimeout(10000);
            link.setReadTimeout(15000);
            link.setRequestProperty("User-Agent", "FilmAndTV/0.11");
            try {
                int code = link.getResponseCode();
                if (code == 404) throw new FileNotFoundException("404");
                try (InputStream in = code < 400 ? link.getInputStream() : link.getErrorStream()) {
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    byte[] part = new byte[16384];
                    if (in != null) for (int n; (n = in.read(part)) > 0; ) all.write(part, 0, n);
                    if (code >= 400) throw new YouTube.Refused(code, all.toString("UTF-8"));
                    return all.toByteArray();
                }
            } finally { link.disconnect(); }
        }
        @Override public String get(String address) throws IOException { return new String(bytes(address), StandardCharsets.UTF_8); }
        @Override public int size(String address) throws IOException { return bytes(address).length; }
    }

    /** Backgrounds in order of how well they suit the screen, which has its text on the left: busy on the right, quiet on the left. */
    private List<String> best(List<String> addresses) {
        Map<String, Double> scores = new HashMap<>();
        for (String address : addresses) {
            try { byte[] all = new Internet().bytes(address); scores.put(address, score(BitmapFactory.decodeByteArray(all, 0, all.length))); }
            catch (IOException e) { Log.i("FilmTV", "background: " + e); }
        }
        List<String> kept = new ArrayList<>(addresses);
        kept.removeIf(one -> !scores.containsKey(one));
        kept.sort(Comparator.comparing(one -> -scores.get(one)));
        return kept;
    }

    private static double score(Bitmap picture) {
        if (picture == null) return -1000;
        Bitmap half = Bitmap.createScaledBitmap(picture, 256, 144, true), small = Bitmap.createScaledBitmap(half, 64, 36, true);
        int[] dots = new int[64 * 36];
        small.getPixels(dots, 0, 64, 0, 0, 64, 36);
        double[] light = new double[dots.length];
        double sum = 0, least = 255, most = 0;
        for (int n = 0; n < dots.length; n++) {
            light[n] = ((dots[n] >> 16 & 255) * 299 + (dots[n] >> 8 & 255) * 587 + (dots[n] & 255) * 114) / 1000.0;
            sum += light[n]; least = Math.min(least, light[n]); most = Math.max(most, light[n]);
        }
        if (sum / light.length < 28 || most - least < 60) return -500;  // nearly black, or nearly blank
        double[] left = part(light, 2, 28), right = part(light, 34, 61);
        return Math.min(right[0], 30) - 1.2 * left[0] + (right[1] - left[1]) / 16;
    }

    /** {how busy, how bright} some columns are. */
    private static double[] part(double[] light, int first, int last) {
        double busy = 0, bright = 0;
        for (int y = 4; y < 31; y++) for (int x = first; x < last; x++) {
            int n = y * 64 + x;
            busy += Math.abs(light[n] - light[n + 1]) + Math.abs(light[n] - light[n + 64]);
            bright += light[n];
        }
        int all = 27 * (last - first);
        return new double[] {busy / all, bright / all};
    }

    // ---- what the user does

    static boolean owns(Item item) { return item.action.equals(CONCERT) || item.action.equals(VIDEO) || item.action.equals(RETRY) || item.action.equals(ADD) || item.action.startsWith(PAGE); }

    private static void say(Activity on, String what) { Toast.makeText(on, what, Toast.LENGTH_LONG).show(); }

    void open(Activity on, Item item, Runnable then) {
        if (item.action.equals(ADD)) { add(on, then); return; }
        if (item.action.equals(RETRY)) { refresh(on, true, then); return; }
        if (item.action.startsWith(PAGE)) { on.startActivity(new Intent(on, ListActivity.class).putExtra("page", item.action.substring(PAGE.length()))); return; }
        String app = "";
        for (PackageInfo one : on.getPackageManager().getInstalledPackages(0)) if (one.packageName.toLowerCase(Locale.ROOT).contains("smarttube") || one.packageName.equals("com.teamsmart.videomanager.tv")) app = one.packageName;
        if (app.isEmpty()) { say(on, "SmartTube isn't installed"); return; }
        try { on.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + item.video.optString("id").replaceAll("[^\\w-]", ""))).setPackage(app)); }
        catch (android.content.ActivityNotFoundException e) { say(on, "SmartTube could not open it"); return; }
        if (!item.action.equals(VIDEO)) return;
        change(marks -> {  // it counts as watched, as SmartTube does not say how much of it was
            JSONArray opened = new JSONArray().put(item.video);
            for (JSONObject v : list(marks, "opened")) if (!v.optString("id").equals(item.video.optString("id")) && opened.length() < 50) opened.put(v);
            marks.getJSONObject("seen").put(item.video.optString("id"), System.currentTimeMillis() / 1000.0);
            marks.put("opened", opened);
        });
    }

    private interface Change { void to(JSONObject marks) throws JSONException; }

    private synchronized void change(Change what) {
        try {
            JSONObject marks = new JSONObject(part("channel_marks").toString());
            if (marks.optJSONObject("seen") == null) marks.put("seen", new JSONObject());
            what.to(marks);
            keep("channel_marks", marks);
        } catch (JSONException e) { Log.e("FilmTV", "marks", e); }
    }

    private static JSONArray with(JSONArray all, String one, boolean on) {
        JSONArray kept = new JSONArray();
        for (int n = 0; all != null && n < all.length(); n++) if (!all.optString(n).equals(one)) kept.put(all.optString(n));
        return on ? kept.put(one) : kept;
    }

    void menu(Activity on, Item item, String page, Runnable then) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        String id = item.video == null ? "" : item.video.optString("id"), channel = item.video == null ? "" : item.video.optString("channel");
        if (item.action.equals(CONCERT)) {
            boolean removed = names(data.optJSONArray("concert_removed")).contains(id);
            names.add("Change background...");
            actions.add(() -> background(on, item, then));
            names.add("Wrong artist?");
            actions.add(() -> artist(on, item, then));
            names.add("Check for new concerts");
            actions.add(() -> refresh(on, true, then));
            names.add(removed ? "Put back in the list" : "Remove from this list");
            actions.add(() -> {
                try { keep("concert_removed", with(data.optJSONArray("concert_removed"), id, !removed)); } catch (JSONException e) { Log.e("FilmTV", "remove", e); }
                say(on, removed ? "Put back in the list" : "Removed. It is still in your YouTube playlist, and in Settings here under Removed concerts.");
                then.run();
            });
        } else if (!channel.isEmpty()) {
            if (page.equals("opened")) { names.add("Put back in the row"); actions.add(() -> { unsee(item.video); then.run(); }); }
            else if (item.action.equals(VIDEO)) {
                names.add(item.watched ? "Mark as unwatched" : "Mark as watched");
                actions.add(() -> { if (item.watched) unsee(item.video); else see(v -> v.optString("id").equals(id), id); then.run(); });
            }
            if (page.isEmpty()) {
                names.add("Mark all from this channel as watched");
                actions.add(() -> { see(v -> v.optString("channel").equals(channel), null); then.run(); });
                names.add("Open this channel");
                actions.add(() -> on.startActivity(new Intent(on, ListActivity.class).putExtra("page", "channel:" + channel)));
            }
            boolean hidden = marks("hidden").contains(channel), only = marks("only_latest").contains(channel);
            if (!hidden) { names.add(only ? "Show every new video from this channel" : "Only show the latest from this channel"); actions.add(() -> { change(m -> m.put("only_latest", with(m.optJSONArray("only_latest"), channel, !only))); then.run(); }); }
            names.add(hidden ? "Show this channel in the row" : "Hide this channel from the row");
            actions.add(() -> { change(m -> m.put("hidden", with(m.optJSONArray("hidden"), channel, !hidden))); then.run(); });
            if (page.isEmpty()) { names.add("Check for new videos"); actions.add(() -> refresh(on, true, then)); }
            List<JSONObject> added = list(data, "channel_added"), left = new ArrayList<>(added);
            left.removeIf(one -> one.optString("id").equals(channel));
            if (left.size() < added.size()) { names.add("Remove this channel"); actions.add(() -> { try { keep("channel_added", new JSONArray(left)); } catch (JSONException e) { Log.e("FilmTV", "added", e); } refresh(on, true, then); }); }
        } else if (page.isEmpty()) { names.add("Check for new videos"); actions.add(() -> refresh(on, true, then)); }
        if (names.isEmpty()) { open(on, item, then); return; }
        new AlertDialog.Builder(on).setTitle(item.title).setItems(names.toArray(new String[0]), (d, n) -> actions.get(n).run()).show();
    }

    String account() { return part("account").optString("name"); }
    boolean hasKey() { return !key().isEmpty(); }

    /** Lets the user add a channel. */
    private void add(Activity on, Runnable then) { look(on, "Add a channel", "Its name, or its @handle", one -> {
        JSONArray all = new JSONArray();
        for (JSONObject had : list(data, "channel_added")) if (!had.optString("id").equals(one.optString("id"))) all.put(had);
        one.remove("about");
        keep("channel_added", all.put(one));
        refresh(on, true, then);
    }); }

    /** Lets the user say whose subscriptions to read. */
    void chooseAccount(Activity on, Runnable then) { look(on, "Your YouTube account", "Your channel's name, or its @handle", one -> {
        settings.edit().putString("channels_owner", one.getString("id")).apply();
        refresh(on, true, then);
    }); }

    private interface Chosen { void is(JSONObject channel) throws JSONException; }

    private void look(Activity on, String title, String hint, Chosen then) {
        EditText typed = new EditText(on);
        typed.setHint(hint);
        typed.setSingleLine();
        new AlertDialog.Builder(on).setTitle(title).setView(Look.field(on, typed)).setPositiveButton("Search", (d, w) -> {
            String text = typed.getText().toString().trim();
            if (text.isEmpty()) return;
            new Thread(() -> {
                List<JSONObject> found = new ArrayList<>();
                String problem = "YouTube has no channel called " + text;
                try { found = tube().find(text); }
                catch (YouTube.Problem e) { problem = e.getMessage(); }
                catch (IOException | JSONException e) { Log.i("FilmTV", "find: " + e); problem = "YouTube could not be reached."; }
                List<JSONObject> all = found;
                String said = problem;
                on.runOnUiThread(() -> {
                    if (on.isDestroyed()) return;
                    if (all.isEmpty()) { say(on, said); return; }
                    CharSequence[] names = new CharSequence[all.size()];
                    for (int n = 0; n < names.length; n++) {
                        String name = all.get(n).optString("name"), about = all.get(n).optString("about").replaceAll("\\s+", " ");
                        android.text.SpannableString one = new android.text.SpannableString(name + (about.isEmpty() ? "" : "\n" + about.substring(0, Math.min(90, about.length()))));
                        one.setSpan(new android.text.style.ForegroundColorSpan(Look.GREY), name.length(), one.length(), 0);
                        one.setSpan(new android.text.style.RelativeSizeSpan(0.8f), name.length(), one.length(), 0);
                        names[n] = one;
                    }
                    new AlertDialog.Builder(on).setTitle("Which one?").setItems(names, (x, n) -> { try { then.is(all.get(n)); } catch (JSONException e) { Log.e("FilmTV", "channel", e); } }).show();
                });
            }).start();
        }).show();
    }

    private interface Which { boolean is(JSONObject video); }

    private void see(Which which, String id) {
        change(marks -> {
            double now = System.currentTimeMillis() / 1000.0;
            if (id != null) marks.getJSONObject("seen").put(id, now);
            for (JSONObject v : list(part("channels"), "videos")) if (which.is(v)) marks.getJSONObject("seen").put(v.optString("id"), now);
        });
    }

    private synchronized void unsee(JSONObject video) {
        String id = video.optString("id");
        change(marks -> {
            marks.getJSONObject("seen").remove(id);
            JSONArray opened = new JSONArray();
            for (JSONObject v : list(marks, "opened")) if (!v.optString("id").equals(id)) opened.put(v);
            marks.put("opened", opened);
        });
        List<JSONObject> videos = list(part("channels"), "videos");
        for (JSONObject v : videos) if (v.optString("id").equals(id)) return;
        videos.add(video);  // an update has dropped it
        videos.sort(Comparator.comparing((JSONObject v) -> v.optString("when"), Collections.reverseOrder()));
        try { keep("channels", new JSONObject(part("channels").toString()).put("videos", new JSONArray(videos))); } catch (JSONException e) { Log.e("FilmTV", "unsee", e); }
    }

    private void artist(Activity on, Item item, Runnable then) {
        EditText typed = new EditText(on);
        typed.setText(item.video.optString("artist"));
        typed.setSingleLine();
        typed.setSelectAllOnFocus(true);
        new AlertDialog.Builder(on).setTitle("Who is playing?").setView(Look.field(on, typed)).setPositiveButton("Save", (d, n) -> {
            String name = typed.getText().toString().trim();
            if (name.isEmpty()) return;
            try { keep("concert_artists", new JSONObject(part("concert_artists").toString()).put(item.video.optString("id"), name)); } catch (JSONException e) { Log.e("FilmTV", "artist", e); }
            refresh(on, true, then);
        }).show();
    }

    private void background(Activity on, Item item, Runnable then) {
        say(on, "Getting pictures...");
        new Thread(() -> {
            Map<String, String> found = new HashMap<>();
            try {
                JSONObject artists = part("concerts").optJSONObject("artists"), artist = artists == null ? null : artists.optJSONObject(YouTube.simple(item.video.optString("artist")));
                found = tube().backgrounds(item.video, artist == null ? new JSONObject() : artist);
            } catch (IOException | JSONException e) { Log.i("FilmTV", "backgrounds: " + e); }
            List<String> names = new ArrayList<>(found.keySet()), pictures = new ArrayList<>(found.values());
            on.runOnUiThread(() -> {
                if (on.isDestroyed()) return;
                if (names.isEmpty()) { say(on, "No pictures could be found."); return; }
                names.add("The usual background");
                pictures.add("");
                float scale = on.getResources().getDisplayMetrics().widthPixels / 1920f;
                ArrayAdapter<String> adapter = new ArrayAdapter<String>(on, 0, names) {
                    @Override public View getView(int n, View old, ViewGroup parent) {
                        LinearLayout line = new LinearLayout(on);
                        line.setGravity(Gravity.CENTER_VERTICAL);
                        line.setPadding(Math.round(44 * scale), Math.round(12 * scale), Math.round(30 * scale), Math.round(12 * scale));
                        ImageView picture = new ImageView(on);
                        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        line.addView(picture, new LinearLayout.LayoutParams(Math.round(256 * scale), Math.round(144 * scale)));
                        if (!pictures.get(n).isEmpty()) Glide.with(on).load(at(pictures.get(n))).into(picture);
                        TextView words = new TextView(on);
                        words.setText(names.get(n));
                        words.setTextColor(Look.WHITE);
                        words.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 30 * scale);
                        words.setPadding(Math.round(30 * scale), 0, 0, 0);
                        line.addView(words);
                        return line;
                    }
                };
                new AlertDialog.Builder(on).setTitle("Choose a background").setAdapter(adapter, (d, n) -> {
                    try {
                        JSONObject chosen = new JSONObject(part("concert_backgrounds").toString());
                        if (pictures.get(n).isEmpty()) chosen.remove(item.video.optString("id")); else chosen.put(item.video.optString("id"), pictures.get(n));
                        keep("concert_backgrounds", chosen);
                    } catch (JSONException e) { Log.e("FilmTV", "background", e); }
                    then.run();
                }).show();
            });
        }).start();
    }

    // ---- for Settings

    int removed() {
        Set<String> gone = names(data.optJSONArray("concert_removed"));
        int count = 0;
        for (JSONObject v : list(part("concerts"), "videos")) if (gone.contains(v.optString("id"))) count++;
        return count;
    }

    boolean hasConcerts() { return !key().isEmpty() && !playlist().isEmpty(); }
}
