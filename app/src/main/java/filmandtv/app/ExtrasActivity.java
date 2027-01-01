package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Cast, comments, reviews, the series a film is in, and the details. Left and Right change which. */
public class ExtrasActivity extends Activity {
    /** One line of a list, with what the left of the screen says about it. */
    private static final class Line { String text = "", grey = "", photo = ""; final Item item = new Item(); Runnable open; String person; }

    private interface Get { List<Line> lines() throws Exception; }

    private final Map<String, Get> pages = new LinkedHashMap<>();
    private final Map<String, List<Line>> had = new LinkedHashMap<>();
    private Look look;
    private LinearLayout tabs;
    private ListView list;
    private TextView note;
    private ImageView photo;
    private ArrayAdapter<Line> adapter;
    private FrameLayout reader;
    private String kind, id, page = "", fanart;
    private int season;
    private long episode;

    /** Whether there is anything to ask about. */
    static boolean has(Item item) { return item.id.matches("\\d+"); }

    static void open(Activity from, Item item) {
        from.startActivity(new Intent(from, ExtrasActivity.class).putExtra("kind", item.show.isEmpty() ? "movie" : "tv").putExtra("id", item.id).putExtra("title", item.title)
                .putExtra("fanart", item.fanart).putExtra("season", item.episodes.isEmpty() || item.season == Library.DATED ? -1 : item.season).putExtra("episode", item.episodes.isEmpty() ? 0L : item.episodes.get(0)));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Library.get() == null) { finish(); return; }
        kind = getIntent().getStringExtra("kind");
        id = getIntent().getStringExtra("id");
        fanart = getIntent().getStringExtra("fanart");
        season = getIntent().getIntExtra("season", -1);
        episode = getIntent().getLongExtra("episode", 0);
        look = new Look(this);
        look.lines(9);
        View dark = new View(this);
        dark.setBackgroundColor(0x70000000);
        look.place(dark, 0, 0, 1920, 1080);
        View side = new View(this);
        side.setBackground(new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, new int[] {0xE0000000, 0xC0000000, 0x00000000}));
        look.place(side, 820, 0, 1100, 1080);
        look.front();
        TextView name = look.text(36, Look.RED, R.font.inter_bold);
        name.setText(getIntent().getStringExtra("title"));
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        look.place(name, 50, 40, 850, 50);
        photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setClipToOutline(true);
        int curve = look.px(14);
        photo.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), curve); }
        });
        look.place(photo, 50, 112, 204, 306);
        tabs = new LinearLayout(this);
        look.place(tabs, 980, 62, 900, 60);
        note = look.text(28, Look.GREY, R.font.inter);
        note.setLineSpacing(0, 1.3f);
        look.place(note, 1004, 180, 840, -2);
        adapter = new ArrayAdapter<Line>(this, 0) {
            @Override public View getView(int n, View old, ViewGroup parent) {
                TextView view = old != null ? (TextView) old : look.text(26, Look.WHITE, R.font.inter);
                Line line = getItem(n);
                SpannableStringBuilder text = new SpannableStringBuilder(line.text);
                if (!line.grey.isEmpty()) { text.append("    ").append(line.grey); text.setSpan(new ForegroundColorSpan(0xFF92929C), line.text.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); }
                view.setText(text);
                view.setSingleLine();
                view.setEllipsize(android.text.TextUtils.TruncateAt.END);
                view.setPadding(look.px(24), look.px(18), look.px(24), look.px(18));
                return view;
            }
        };
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        GradientDrawable focus = new GradientDrawable();
        focus.setColor(0x38FFFFFF);
        focus.setCornerRadius(look.px(12));
        list.setSelector(focus);
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View view, int n, long i) { left(adapter.getItem(n)); }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        list.setOnItemClickListener((a, view, n, i) -> { if (adapter.getItem(n).open != null) adapter.getItem(n).open.run(); });
        look.place(list, 980, 150, 896, 880);
        setContentView(look.page);
        Item start = new Item();
        start.fanart = fanart;
        look.show(start);
        begin();
    }

    private void begin() {
        note.setText("Getting the extras...");
        Web web = new Web(this);
        new Thread(() -> {
            JSONObject about = null;
            String problem = "";
            try { about = web.extras(kind, id); }
            catch (Exception e) { Log.i("FilmTV", "extras: " + e); problem = "TMDB could not be reached.\n\n" + e.getMessage(); }
            JSONObject found = about;
            String say = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (found != null && found.optJSONArray("cast").length() > 0) pages.put("Cast", () -> cast(found.getJSONArray("cast")));
                if (season >= 0) pages.put("Episode comments", () -> comments(web.comments(kind, id, season, episode)));
                pages.put(kind.equals("tv") ? "Show comments" : "Comments", () -> comments(web.comments(kind, id, -1, 0)));
                if (found != null && found.optJSONArray("reviews").length() > 0) pages.put("Reviews", () -> reviews(found.getJSONArray("reviews")));
                if (found != null && found.optJSONObject("series") != null) pages.put("Series", () -> series(web.series(found.getJSONObject("series").optString("id")), found.getJSONObject("series").optString("name")));
                if (found != null) pages.put("Details", () -> facts(found));
                for (String name : pages.keySet()) {
                    TextView tab = look.text(26, Look.GREY, R.font.inter_semibold);
                    tab.setText(name);
                    tab.setPadding(look.px(20), look.px(10), look.px(20), look.px(10));
                    tabs.addView(tab);
                }
                note.setText(say);
                turn(pages.keySet().iterator().next());
            });
        }).start();
    }

    private void turn(String name) {
        page = name;
        int n = 0;
        for (String one : pages.keySet()) {
            TextView tab = (TextView) tabs.getChildAt(n++);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(look.px(30));
            shape.setColor(one.equals(name) ? 0xFFE0263F : Color.TRANSPARENT);
            tab.setBackground(shape);
            tab.setTextColor(one.equals(name) ? Look.WHITE : Look.GREY);
        }
        adapter.clear();
        if (had.containsKey(name)) { fill(name, had.get(name)); return; }
        note.setText("...");
        left(null);
        new Thread(() -> {
            List<Line> lines = new ArrayList<>();
            String problem = "";
            try { lines = pages.get(name).lines(); }
            catch (Exception e) { Log.i("FilmTV", name + ": " + e); problem = e instanceof java.io.IOException && e.getMessage() != null ? e.getMessage() : "That could not be read."; }
            List<Line> found = lines;
            String say = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (say.isEmpty()) had.put(name, found);
                if (!page.equals(name)) return;
                fill(name, found);
                if (!say.isEmpty()) note.setText(say);
            });
        }).start();
    }

    private void fill(String name, List<Line> lines) {
        note.setText(lines.isEmpty() ? (name.contains("omments") ? "Nobody has commented on this yet." : "Nothing here.") : "");
        adapter.clear();
        adapter.addAll(lines);
        list.setSelection(0);
        list.requestFocus();
        left(lines.isEmpty() ? null : lines.get(0));
    }

    private final Runnable learn = this::learn;
    private Line on;

    private void left(Line line) {
        on = line;
        look.page.removeCallbacks(learn);
        Item item = line == null ? new Item() : line.item;
        if (item.fanart.isEmpty()) item.fanart = fanart;
        look.show(item);
        if (line == null || line.photo.isEmpty()) { Glide.with(this).clear(photo); photo.setImageDrawable(null); photo.setVisibility(View.INVISIBLE); }
        else { photo.setVisibility(View.VISIBLE); Look.ask(this, line.photo).into(photo); }
        if (line != null && line.person != null && item.plot.isEmpty()) look.page.postDelayed(learn, 500);
    }

    /** Gets what is known about the actor that has been rested on. */
    private void learn() {
        Line line = on;
        if (line == null || line.person == null) return;
        new Thread(() -> {
            try {
                JSONObject who = new Web(this).person(line.person);
                int mine = Library.get().among(who.getJSONArray("films"), who.getJSONArray("shows")).size();
                runOnUiThread(() -> {
                    line.item.details = who.optString("life");
                    line.item.plot = (mine > 1 ? "In " + mine + " things you have. Press Select to see them.\n\n" : "") + who.optString("about");
                    if (on == line && !isDestroyed()) look.show(line.item);
                });
            } catch (Exception e) { Log.i("FilmTV", "person: " + e); }
        }).start();
    }

    // ---- the pages

    private List<Line> cast(JSONArray cast) throws Exception {
        List<Line> lines = new ArrayList<>();
        for (int n = 0; n < cast.length(); n++) {
            JSONObject one = cast.getJSONObject(n);
            Line line = new Line();
            line.text = line.item.title = one.optString("name");
            line.grey = line.item.heading = one.optString("role");
            line.photo = Library.picture(one.optString("photo"), "w342");
            line.person = one.optString("id");
            line.open = () -> startActivity(new Intent(this, ListActivity.class).putExtra("person", line.person).putExtra("name", line.text));
            lines.add(line);
        }
        return lines;
    }

    private static String score(double rating) { return rating > 0 ? (rating == (int) rating ? String.valueOf((int) rating) : String.valueOf(rating)) + "/10" : ""; }

    private List<Line> reviews(JSONArray reviews) throws Exception {
        List<Line> lines = new ArrayList<>();
        for (int n = 0; n < reviews.length(); n++) {
            JSONObject one = reviews.getJSONObject(n);
            lines.add(said(one.optString("author"), Library.join(score(one.optDouble("rating", 0)), Library.day(one.optString("date"))), one.optString("text"), false));
        }
        return lines;
    }

    private List<Line> comments(JSONArray comments) throws Exception {
        List<Line> lines = new ArrayList<>();
        for (int n = 0; n < comments.length(); n++) {
            JSONObject one = comments.getJSONObject(n);
            int likes = one.optInt("likes");
            lines.add(said(one.optString("author"), Library.join(score(one.optInt("rating")), likes > 0 ? Library.count(likes, "like") : "", Library.day(one.optString("date")), one.optBoolean("spoiler") ? "Spoilers" : ""),
                    one.optString("text"), one.optBoolean("spoiler")));
        }
        return lines;
    }

    private Line said(String author, String about, String text, boolean spoils) {
        Line line = new Line();
        line.text = line.item.title = author;
        line.grey = line.item.heading = about;
        line.item.plot = spoils ? "Contains spoilers. Press Select to read it." : Extras.hideSpoilers(text);
        line.open = () -> {
            if (!spoils && !Extras.SPOILER.matcher(text).find()) { read(author, about, text); return; }
            new AlertDialog.Builder(this).setTitle("This contains spoilers").setPositiveButton("Show them", (d, n) -> read(author, about, Extras.SPOILER.matcher(text).replaceAll("$1")))
                    .setNegativeButton("Keep them hidden", (d, n) -> { if (!spoils) read(author, about, Extras.hideSpoilers(text)); }).show();
        };
        return line;
    }

    private List<Line> series(JSONArray films, String name) throws Exception {
        Map<String, Item> mine = new LinkedHashMap<>();
        for (Item item : Library.get().all("movie")) mine.put(item.id, item);
        List<Line> lines = new ArrayList<>();
        for (int n = 0; n < films.length(); n++) {
            JSONObject one = films.getJSONObject(n);
            Item own = mine.get(one.optString("id"));
            Line line = new Line();
            line.text = line.item.title = one.optString("title");
            line.item.heading = Library.join(one.optString("date").length() > 3 ? one.optString("date").substring(0, 4) : "", name);
            line.item.details = own == null ? "Not in your library" : own.watched ? "In your library, and watched" : "In your library";
            line.grey = own == null ? "not in your library" : own.watched ? "\u2713" : "";
            line.item.plot = one.optString("plot");
            line.item.fanart = Library.picture(one.optString("fanart"), "w1280");
            line.photo = Library.picture(one.optString("poster"), "w342");
            if (own != null) line.open = () -> PlayActivity.open(this, own);
            lines.add(line);
        }
        return lines;
    }

    private List<Line> facts(JSONObject about) throws Exception {
        List<Line> lines = new ArrayList<>();
        for (int n = 0; n < about.getJSONArray("facts").length(); n++) {
            Line line = new Line();
            line.text = about.getJSONArray("facts").getJSONArray(n).getString(0);
            line.grey = about.getJSONArray("facts").getJSONArray(n).getString(1);
            line.item.title = about.optString("title");
            line.item.plot = about.optString("tagline");
            lines.add(line);
        }
        return lines;
    }

    // ---- reading something long

    private void read(String title, String about, String text) {
        reader = new FrameLayout(this);
        reader.setBackgroundColor(0xF2000000);
        reader.setClickable(true);
        ScrollView scroll = new ScrollView(this);
        TextView words = look.text(30, Look.WHITE, R.font.inter);
        words.setLineSpacing(0, 1.3f);
        words.setText(title + "\n" + about + "\n\n" + text);
        words.setPadding(0, look.px(110), 0, look.px(110));
        scroll.addView(words);
        FrameLayout.LayoutParams spot = new FrameLayout.LayoutParams(look.px(1300), -1, android.view.Gravity.CENTER_HORIZONTAL);
        reader.addView(scroll, spot);
        look.page.addView(reader, new FrameLayout.LayoutParams(-1, -1));
        scroll.requestFocus();
    }

    private void shut() { look.page.removeView(reader); reader = null; list.requestFocus(); }

    @Override public void onBackPressed() { if (reader != null) shut(); else super.onBackPressed(); }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        boolean press = event.getAction() == KeyEvent.ACTION_DOWN;
        int code = event.getKeyCode();
        if (reader != null) {
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (press) ((ScrollView) reader.getChildAt(0)).smoothScrollBy(0, look.px(code == KeyEvent.KEYCODE_DPAD_UP ? -260 : 260));
                return true;
            }
            if (code == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            if (code == KeyEvent.KEYCODE_DPAD_CENTER && press && event.getRepeatCount() == 0) shut();
            return true;
        }
        int by = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        if (by == 0) return super.dispatchKeyEvent(event);
        if (press && event.getRepeatCount() == 0 && !pages.isEmpty()) {
            List<String> names = new ArrayList<>(pages.keySet());
            turn(names.get((names.indexOf(page) + by + names.size()) % names.size()));
        }
        return true;
    }
}
