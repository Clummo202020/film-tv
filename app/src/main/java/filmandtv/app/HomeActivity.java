package filmandtv.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Outline;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** The home screen: what to watch next as a full screen picture, and a banner for each of the other rows. */
public class HomeActivity extends Activity {
    private static final int PEEK = 5;
    private static final long EVERY = 600_000, SOON = 150_000;
    private Look look;
    private List<Library.Row> rows = new ArrayList<>();
    private final Map<String, Integer> places = new HashMap<>();
    private int row;
    private TextView name, below, message, notice;
    private boolean paused;
    private final ImageView[] posters = new ImageView[PEEK];
    private static final String SPOTLIGHT = "Next Episodes";
    private final Banner[] banners = new Banner[3];  // the one above, the one in use, and the one below
    private Dock dock;
    private int held = -1;  // the row in the banner in use
    private android.widget.FrameLayout stage;  // they are on it, over the spotlight
    private boolean opening;
    private long looked;
    private final Runnable look2 = () -> scan(false);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Look(this);
        name = look.text(36, Look.RED, R.font.inter_bold);
        look.place(name, 50, 240, 900, 50);
        below = look.text(24, Look.GREY, R.font.inter);
        look.place(below, 50, 982, 900, 36);
        for (int n = 0; n < PEEK; n++) {
            posters[n] = new ImageView(this);
            posters[n].setScaleType(ImageView.ScaleType.CENTER_CROP);
            posters[n].setClipToOutline(true);
            int curve = look.px(12);
            posters[n].setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), curve); }
            });
            look.place(posters[n], 50 + n * Banner.STEP, 1024, Banner.TILE, Banner.LOW);
        }
        stage = new android.widget.FrameLayout(this);
        stage.setBackgroundColor(android.graphics.Color.BLACK);
        stage.setAlpha(0f);
        look.page.addView(stage, new android.widget.FrameLayout.LayoutParams(-1, -1));
        for (int n = 0; n < 3; n++) {
            banners[n] = new Banner(this);
            stage.addView(banners[n], new android.widget.FrameLayout.LayoutParams(look.px(1920), look.px(Banner.HIGH)));
            banners[n].setTranslationY(look.px(Banner.HIGH * (n - 1)));
            banners[n].setVisibility(View.INVISIBLE);
        }
        dock = new Dock(this);
        stage.addView(dock, new android.widget.FrameLayout.LayoutParams(-1, -1));
        dock.setTranslationY(look.px(2 * Banner.HIGH));
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("EEE d MMM  \u2022  h:mm a");
        clock.setFormat24Hour("EEE d MMM  \u2022  HH:mm");
        clock.setTextColor(Look.WHITE);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, look.px(26));
        clock.setTypeface(getResources().getFont(R.font.inter));
        clock.setGravity(Gravity.END);
        look.place(clock, 1270, 30, 600, 44);
        message = look.text(32, Look.WHITE, R.font.inter);
        message.setLineSpacing(0, 1.3f);
        look.place(message, 50, 360, 1200, -2);
        notice = look.text(26, Look.WHITE, R.font.inter);
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setColor(0xD0101014);
        box.setCornerRadius(look.px(16));
        notice.setBackground(box);
        notice.setPadding(look.px(30), look.px(20), look.px(30), look.px(20));
        notice.setLineSpacing(0, 1.25f);
        notice.setMaxWidth(look.px(900));
        notice.setVisibility(View.GONE);
        android.widget.FrameLayout.LayoutParams corner = new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        corner.setMargins(0, look.px(100), look.px(50), 0);
        look.page.addView(notice, corner);
        look.page.setClipChildren(true);
        setContentView(look.page);
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { load(); }
    @Override protected void onResume() { super.onResume(); paused = false; load(); Removal.afterWatching(this, this::load); }

    @Override protected void onPause() { super.onPause(); paused = true; Tech.stop(); look.page.removeCallbacks(look2); }

    /** Looks for new files: when it opens, every ten minutes while it is showing, and when asked. */
    private void scan(boolean asked) {
        look.page.removeCallbacks(look2);
        if (Library.get() == null) return;
        long since = SystemClock.elapsedRealtime() - looked;
        if (!asked && looked > 0 && since < EVERY) { look.page.postDelayed(look2, EVERY - since); return; }
        looked = SystemClock.elapsedRealtime();
        if (asked) say("Looking for changes...");
        new Thread(() -> {
            Scanner.Result found = null;
            try { found = Scanner.scan(getApplicationContext()); }
            catch (Exception e) { Log.e("FilmTV", "scan", e); }
            Scanner.Result result = found;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (result == null) { if (asked) say("That didn't work. Try again in a moment."); return; }
                if (result.changed) load();
                if (asked || result.added > 0 || result.removed > 0) say(describe(result));
                if (!paused) look.page.postDelayed(look2, result.growing > 0 ? SOON : EVERY);
                if (result.growing > 0) looked = SystemClock.elapsedRealtime() - EVERY + SOON;  // it may be ready then
            });
        }).start();
    }

    private static String describe(Scanner.Result result) {
        List<String> parts = new ArrayList<>();
        if (result.added > 0) parts.add(result.added + " new");
        if (result.removed > 0) parts.add(result.removed + " removed");
        if (result.growing > 0) parts.add(result.growing + " still arriving");
        String text = parts.isEmpty() ? "Nothing new" : String.join(", ", parts);
        if (!result.titles.isEmpty()) text += "\n" + String.join(", ", result.titles.subList(0, Math.min(3, result.titles.size()))) + (result.titles.size() > 3 ? " and more" : "");
        return result.problem.isEmpty() ? text : text + "\n" + result.problem;
    }

    /** Finds out what the picture and sound of each file are, while nothing is playing. */
    private void tech() {
        new Thread(() -> {
            java.util.Set<String> recorded = new java.util.HashSet<>();
            List<String> paths = Library.get().paths(recorded);
            Tech.start(getApplicationContext(), paths, recorded::contains, () -> runOnUiThread(() -> { if (!isDestroyed() && !paused) load(); }));
        }).start();
    }

    private final Runnable quiet = () -> notice.setVisibility(View.GONE);

    private void say(String text) {
        notice.setText(text);
        notice.setVisibility(View.VISIBLE);
        look.page.removeCallbacks(quiet);
        look.page.postDelayed(quiet, 5000);
    }

    private void load() {
        if (opening) return;
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            message.setText("Film & TV needs permission to read your files.\nOpen it again and choose Allow.");
            return;
        }
        opening = true;
        if (rows.isEmpty()) message.setText("Opening your library...");
        new Thread(() -> {
            String problem = "";
            List<Library.Row> found = new ArrayList<>();
            try {
                Library library = Library.open(this);
                if (library != null) { Tech.load(this); found = library.rows(); Tube.get(this).addTo(found); }
                else problem = "Welcome to Film & TV.\n\nTo bring your library over, open Film & TV in Kodi and choose\nCopy to the new app. Then come back here.";
                if (library != null && found.isEmpty()) problem = "Your library is empty.";
            } catch (Exception e) {
                Log.e("FilmTV", "library", e);
                problem = "The library could not be opened.\n\n" + e.getMessage();
            }
            List<Library.Row> ready = found;
            String say = problem;
            runOnUiThread(() -> { opening = false; if (!isDestroyed()) { use(ready, say); if (!paused && !Scanner.isBusy()) scan(false); if (!paused && Library.get() != null) Tube.get(this).refresh(this, false, this::load); if (!paused && Library.get() != null) tech(); } });
        }).start();
    }

    private void use(List<Library.Row> found, String problem) {
        String was = rows.isEmpty() ? "" : rows.get(row).name;
        rows = found;
        message.setText(problem);
        row = 0;
        for (int n = 0; n < rows.size(); n++) if (rows.get(n).name.equals(was)) row = n;
        if (!rows.isEmpty()) show();
    }

    private int at() { return at(row); }
    private Item item() { return rows.get(row).items.get(at()); }

    private boolean spotlight(int n) { return rows.get(n).name.equals(SPOTLIGHT); }
    private int after(int n, int by) { return ((n + by) % rows.size() + rows.size()) % rows.size(); }
    private int at(int n) { return Math.min(places.getOrDefault(rows.get(n).name, 0), rows.get(n).items.size() - 1); }

    private void show() { show(0); }

    private boolean more(int n) { return rows.get(n).name.equals(Library.MORE); }

    /** Shows the row in use. By is 1 after Down, -1 after Up, and 0 if it is the same row. */
    private void show(int by) {
        boolean spot = spotlight(row), seen = stage.getAlpha() > 0.5f;
        stage.animate().alpha(spot ? 0 : 1).setDuration(by == 0 ? 0 : 350);
        if (spot) { spot(); return; }
        boolean last = more(row);  // the strip is in use, under the banner of the row above it
        int on = last ? row - 1 : row, below = on + 1;
        boolean moving = by != 0 && seen && on != held, banner = on >= 0 && !spotlight(on), next = below < rows.size() && !more(below);
        held = on;
        if (moving) {  // they all move up or down one, and the one that goes off comes back on at the other end
            Banner spare = banners[by > 0 ? 0 : 2];
            if (by > 0) { banners[0] = banners[1]; banners[1] = banners[2]; banners[2] = spare; }
            else { banners[2] = banners[1]; banners[1] = banners[0]; banners[0] = spare; }
            spare.animate().cancel();
            spare.setTranslationY(look.px(Banner.HIGH * (by > 0 ? 2 : -2)));
            if (by < 0) { banners[1].animate().cancel(); banners[1].setTranslationY(look.px(-Banner.HIGH)); }
        }
        for (int n = 0; n < 3; n++) banners[n].sleep(last && n == 1);
        banners[1].setVisibility(banner ? View.VISIBLE : View.INVISIBLE);
        if (banner) banners[1].show(rows.get(on), at(on), true, seen);
        banners[2].setVisibility(next ? View.VISIBLE : View.INVISIBLE);
        if (next) banners[2].show(rows.get(below), at(below), false, moving);
        for (int n = 0; n < 3; n++) move(banners[n], n - 1, moving);
        boolean docked = below < rows.size() && more(below);
        if (docked) dock.show(rows.get(below), last ? at(row) : -1);
        move(dock, docked ? 1 : 2, moving);
    }

    private void move(View view, int to, boolean moving) {
        int y = look.px(Banner.HIGH * to);
        if (moving) { view.animate().translationY(y).setDuration(350).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)); return; }
        if (view.getTranslationY() == y) return;
        view.animate().translationY(y).setDuration(0);
        view.setTranslationY(y);
    }

    private void spot() {
        Library.Row now = rows.get(row), next = rows.get(after(row, 1));
        look.show(item());
        name.setText(now.name);
        boolean more = rows.size() > 1;
        below.setText(more ? next.name : "");
        for (int n = 0; n < PEEK; n++) {
            posters[n].setImageDrawable(null);
            if (more && n < next.items.size()) Look.ask(this, next.items.get(n).fanart.replace("/w1280/", "/w780/")).into(posters[n]);
            else Glide.with(this).clear(posters[n]);
        }
    }

    private void move(int by) {
        int size = rows.get(row).items.size();
        places.put(rows.get(row).name, ((at() + by) % size + size) % size);
        show();
    }

    private void change(int by) { row = after(row, by); show(by); }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (rows.isEmpty()) return super.onKeyDown(code, event);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: move(1); return true;
            case KeyEvent.KEYCODE_DPAD_UP: if (event.getRepeatCount() == 0) change(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (event.getRepeatCount() == 0) change(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: event.startTracking(); return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: if (event.getRepeatCount() == 0) open(item()); return true;
            case KeyEvent.KEYCODE_BACK:
                if (at() > 0) { places.put(rows.get(row).name, 0); show(); return true; }
                if (row > 0) { row = 0; show(); return true; }
                return super.onKeyDown(code, event);
            default: return super.onKeyDown(code, event);
        }
    }

    @Override public boolean onKeyLongPress(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) { menu(item()); return true; }
        return super.onKeyLongPress(code, event);
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) {
        if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && event.isTracking() && !event.isCanceled() && !rows.isEmpty()) { open(item()); return true; }
        return super.onKeyUp(code, event);
    }

    private void open(Item item) {
        if (Tube.owns(item)) { Tube.get(this).open(this, item, this::load); return; }
        switch (item.action) {
            case "tv": case "movie": startActivity(new Intent(this, ListActivity.class).putExtra("kind", item.action)); return;
            case "search": ask(); return;
            case "settings": settings(); return;
            default:
        }
        if (item.isShow()) startActivity(new Intent(this, ShowActivity.class).putExtra("id", item.id).putExtra("root", item.root));
        else PlayActivity.open(this, item);
    }

    private void ask() {
        EditText typed = new EditText(this);
        typed.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Search your library").setView(Look.field(this, typed)).setPositiveButton("Search", (d, n) -> {
            String query = typed.getText().toString().trim();
            if (!query.isEmpty()) startActivity(new Intent(this, ListActivity.class).putExtra("query", query));
        }).show();
    }

    private static final String[][] SETTINGS = {{"hide_watched", "Hide what I've watched"}, {"next_new_shows", "New shows in Next Episodes"}, {"skip_popup", "Offer to skip intros and recaps"}, {"credits_note", "Mention scenes after the credits"}, {"os_auto", "Find missing subtitles"}, {"matching", "Match the TV to each film's frame rate"}};

    /** Asks for the user's OpenSubtitles details, and tries them. */
    private void account() {
        SharedPreferences held = getSharedPreferences("settings", MODE_PRIVATE);
        android.widget.LinearLayout all = new android.widget.LinearLayout(this);
        all.setOrientation(android.widget.LinearLayout.VERTICAL);
        String[] names = {"os_user", "os_password", "os_key"}, hints = {"Username (not your email)", "Password", "API key"};
        EditText[] typed = new EditText[3];
        for (int n = 0; n < 3; n++) {
            typed[n] = new EditText(this);
            typed[n].setHint(hints[n]);
            typed[n].setSingleLine();
            if (n == 1) { typed[n].setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD); if (!held.getString(names[n], "").isEmpty()) typed[n].setHint("Password (saved)"); }
            else typed[n].setText(held.getString(names[n], ""));
            all.addView(Look.field(this, typed[n]));
        }
        AlertDialog box = new AlertDialog.Builder(this).setTitle("OpenSubtitles account").setView(all).setPositiveButton("Save", (d, w) -> {
            SharedPreferences.Editor edit = held.edit().remove("os_until").remove("os_looked");
            for (int n = 0; n < 3; n++) { String text = n == 1 ? typed[n].getText().toString() : typed[n].getText().toString().trim(); if (n != 1 || !text.isEmpty()) edit.putString(names[n], text); }
            edit.apply();
            OpenSub site = new OpenSub(this);
            if (!site.ready()) { say("It needs all three."); return; }
            say("Trying it...");
            new Thread(() -> {
                String said = "That works. Missing subtitles will be found as you play something.";
                try { site.login(); } catch (java.io.IOException e) { said = e.getMessage(); }
                String tell = said;
                runOnUiThread(() -> { if (!isDestroyed()) say(tell); });
            }).start();
        }).create();
        for (int n = 1; n < 3; n++) {  // Done on the keyboard saves it, if there is nothing left to type
            typed[n].setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            typed[n].setOnEditorActionListener((view, action, event) -> {
                if (typed[0].length() == 0 || typed[2].length() == 0) { typed[typed[0].length() == 0 ? 0 : 2].requestFocus(); return true; }
                box.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                return true;
            });
        }
        box.show();
    }

    private void settings() {
        Library library = Library.get();
        SharedPreferences held = getSharedPreferences("settings", MODE_PRIVATE);
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException e) { Log.w("FilmTV", e); }
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (String[] one : SETTINGS) {
            names.add(one[1] + ":   " + (library.setting(one[0]) ? "On" : "Off"));
            actions.add(() -> { library.toggle(one[0]); load(); settings(); });
        }
        if (Tube.get(this).hasConcerts()) {
            String[] orders = {"playlist", "artist", "shuffled"}, called = {"As in the playlist", "By artist", "Shuffled each day"};
            int now = Math.max(0, java.util.Arrays.asList(orders).indexOf(held.getString("concerts_order", "playlist")));
            names.add("Order of concerts:   " + called[now]);
            actions.add(() -> { held.edit().putString("concerts_order", orders[(now + 1) % 3]).apply(); load(); settings(); });
            int removed = Tube.get(this).removed();
            if (removed > 0) { names.add("Removed concerts:   " + removed); actions.add(() -> startActivity(new Intent(this, ListActivity.class).putExtra("page", "removed"))); }
        }
        if (Tube.get(this).hasKey()) {
            names.add("YouTube account:   " + (Tube.get(this).account().isEmpty() ? "Not known yet" : Tube.get(this).account()));
            actions.add(() -> Tube.get(this).chooseAccount(this, this::load));
        }
        names.add("OpenSubtitles account:   " + (new OpenSub(this).ready() ? held.getString("os_user", "") : "Not set up"));
        actions.add(this::account);
        names.add("Library folders...");
        actions.add(() -> Edits.folders(this, () -> { load(); scan(true); }));
        names.add("Scan for changes");
        actions.add(() -> scan(true));
        names.add("Delete watched files...");
        actions.add(() -> Edits.watched(this, this::load));
        names.add("Fanart.tv personal key:   " + (held.getString("fanart_key", "").isEmpty() ? "None" : "Set"));
        actions.add(() -> {
            EditText typed = new EditText(this);
            typed.setText(held.getString("fanart_key", ""));
            typed.setSingleLine();
            new AlertDialog.Builder(this).setTitle("Fanart.tv personal key").setView(Look.field(this, typed)).setPositiveButton("Save", (e, m) -> {
                held.edit().putString("fanart_key", typed.getText().toString().trim()).apply();
                say("Saved. Seasons will use it from now on.");
            }).show();
        });
        new AlertDialog.Builder(this).setTitle("Film & TV " + version).setItems(names.toArray(new String[0]), (d, n) -> actions.get(n).run()).show();
    }

    private void menu(Item item) {
        if (Tube.owns(item)) { Tube.get(this).menu(this, item, "", this::load); return; }
        if (!item.action.isEmpty()) { open(item); return; }
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        History history = Library.get().history;
        if (!item.show.isEmpty()) { names.add("All episodes"); actions.add(() -> startActivity(new Intent(this, ShowActivity.class).putExtra("id", item.show))); }
        if (ExtrasActivity.has(item)) { names.add("Extras"); actions.add(() -> ExtrasActivity.open(this, item)); }
        names.add(item.watched ? "Mark as unwatched" : "Mark as watched");
        actions.add(() -> {
            if (item.isShow()) history.markAll(Library.get().episodes(item.id, item.root), !item.watched);
            else history.mark(item, !item.watched);
            load();
        });
        if (item.percent > 0) { names.add("Clear progress"); actions.add(() -> { history.clear(item); load(); }); }
        if (ExtrasActivity.has(item)) { names.add("Change artwork..."); actions.add(() -> Edits.artwork(this, item, this::load)); }
        if (item.recorded && !item.isShow()) {
            names.add("Which episode is this?");
            actions.add(() -> Edits.episode(this, item, this::load));
            names.add("Picture from recording...");
            actions.add(() -> Edits.frame(this, item, this::load));
        }
        names.add("Fix match...");
        actions.add(() -> fix(item));
        names.add("Scan for changes");
        actions.add(() -> scan(true));
        if (!item.isShow()) { names.add("Delete..."); actions.add(() -> Removal.ask(this, item, "Delete this?", this::load)); }
        new AlertDialog.Builder(this).setTitle(item.title).setItems(names.toArray(new String[0]), (d, n) -> actions.get(n).run()).show();
    }

    /** Asks what a film or show really is. */
    private void fix(Item item) {
        EditText typed = new EditText(this);
        typed.setText(item.title);
        typed.setSingleLine();
        typed.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Search for the right title").setView(Look.field(this, typed)).setPositiveButton("Search", (d, n) -> results(item, typed.getText().toString().trim())).show();
    }

    private void results(Item item, String title) {
        if (title.isEmpty()) return;
        new Thread(() -> {
            try {
                List<JSONObject> found = Scanner.search(this, item.show.isEmpty() ? "movie" : "tv", title);
                String[] names = new String[found.size()];
                for (int n = 0; n < names.length; n++) names[n] = found.get(n).optString("title") + (found.get(n).optInt("year") > 0 ? "  (" + found.get(n).optInt("year") + ")" : "");
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    if (names.length == 0) { say("Nothing found for " + title); return; }
                    new AlertDialog.Builder(this).setTitle("Which one is it?").setItems(names, (d, n) -> use(item, found.get(n).optString("id"))).show();
                });
            } catch (Exception e) { Log.e("FilmTV", "search", e); runOnUiThread(() -> say("TMDB could not be reached.")); }
        }).start();
    }

    private void use(Item item, String id) {
        say("Getting the details...");
        new Thread(() -> {
            boolean done = false;
            try { done = Scanner.fix(getApplicationContext(), item, id); }
            catch (Exception e) { Log.e("FilmTV", "fix", e); }
            boolean good = done;
            runOnUiThread(() -> { if (isDestroyed()) return; say(good ? "Done" : "That didn't work. Try again in a moment."); load(); });
        }).start();
    }
}
