package filmandtv.live;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.List;

/** One screen: the guide with the picture in its corner, or the picture on its own. */
public class MainActivity extends Activity {
    private static final long REFRESH = 30 * 60000L;
    private final Handler later = new Handler(Looper.getMainLooper());
    private Look look;
    private Lists lists;
    private Guide guide;
    private Store store;
    private GuideView grid;
    private Panel panel;
    private Bar bar;
    private Watch watch;
    private FrameLayout page, picture, setup;
    private View corners;
    private TextView message, details;
    private boolean full, held, going, fetching;
    private String group = "";  // the group that up and down go through
    private Channel playing;
    private long refreshed, backAt;
    private int minutes;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        look = new Look(this);
        lists = new Lists(this);
        guide = Guide.get(this);
        guide.changed = this::redraw;
        store = Store.get(this);
        store.changed = this::redraw;
        guide.fresh = this::events;
        page = new FrameLayout(this);
        grid = new GuideView(this, look, guide);
        page.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        picture = new FrameLayout(this);
        PlayerView player = new PlayerView(this);
        player.setUseController(false);
        player.setFocusable(false);
        player.setShutterBackgroundColor(0xFF08080A);
        picture.addView(player, new FrameLayout.LayoutParams(-1, -1));
        message = words(26, 0);
        message.setGravity(Gravity.CENTER);
        message.setShadowLayer(px(8), 0, px(2), 0xFF000000);
        picture.addView(message, new FrameLayout.LayoutParams(-1, -1));
        corners = new Corners(this);
        picture.addView(corners, new FrameLayout.LayoutParams(-1, -1));
        page.addView(picture);
        bar = new Bar(this, look, guide, () -> watch.labels());
        bar.setVisibility(View.GONE);
        page.addView(bar, new FrameLayout.LayoutParams(-1, -1));
        panel = new Panel(this, look, guide);
        panel.setVisibility(View.GONE);
        page.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        watch = new Watch(this, player, new Watch.Told() {
            @Override public void trouble(String words) { MainActivity.this.trouble(words); }
            @Override public void rate(float rate) { matched(); }
            @Override public void failed() { if (full && playing != null) { Channel one = playing; also(one, others -> { if (full && playing == one && !others.isEmpty()) elsewhere(one, others); }); } }
        });
        details = words(22, 0);
        details.setBackgroundColor(0xC0000000);
        details.setPadding(px(28), px(22), px(28), px(22));
        details.setLineSpacing(0, 1.15f);
        details.setVisibility(View.GONE);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2);
        corner.leftMargin = corner.topMargin = px(48);
        page.addView(details, corner);
        setContentView(page);
        full(false);
        new Thread(() -> {
            List<Channel> kept = lists.kept();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (lists.none()) { setup(0); return; }
                lists.use(kept);
                filled();
                events();
            });
        }).start();
    }

    private int px(float size) { return Math.round(size * look.scale); }

    private TextView words(int size, int weight) {
        TextView view = new TextView(this);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * look.scale);
        view.setTextColor(Look.WHITE);
        view.setTypeface(getResources().getFont(weight == 0 ? R.font.inter : weight == 1 ? R.font.inter_semibold : R.font.inter_bold));
        return view;
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        guide.changed = guide.fresh = store.changed = () -> { };
    }

    private void redraw() { grid.invalidate(); panel.invalidate(); bar.invalidate(); }

    private boolean setting(String name, boolean usual) { return getSharedPreferences("settings", MODE_PRIVATE).getBoolean(name, usual); }

    private void flip(String name, boolean usual) { getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean(name, !setting(name, usual)).apply(); }

    /** The TV goes to the picture's rate, but only for the full screen: it goes dark for a moment when it changes. */
    private void matched() { if (full && setting("matching", true)) FrameRate.match(this, watch.exact()); }

    private final Runnable detail = new Runnable() {
        @Override public void run() {
            boolean on = full && setup == null && setting("details", false);
            details.setVisibility(on ? View.VISIBLE : View.GONE);
            if (!on) return;
            details.setText(watch.details(getWindowManager().getDefaultDisplay().getRefreshRate()));
            later.postDelayed(this, 1000);
        }
    };

    private void detail() { later.removeCallbacks(detail); detail.run(); }

    /** The preview goes to the channel that has been moved to. */
    private void follow() {
        Channel one = grid.channel();
        if (one == null || playing != null && one.key.equals(playing.key)) return;
        group = grid.group();
        play(one, 700);
    }

    private void trouble(String words) { message.setText(words); }

    // ---- the channels

    /** Shows the places for events that have one, and hides the others. */
    private void events() {
        guide.busy((known, busy) -> {
            if (isDestroyed() || lists.all.isEmpty() || setup != null) return;
            lists.events(known, busy);
            List<String> before = shown();
            lists.use(lists.all);
            if (!before.equals(shown())) filled();
        });
    }

    private List<String> shown() {
        List<String> keys = new ArrayList<>();
        for (List<Channel> each : lists.groups.values()) for (Channel one : each) keys.add(one.key);
        return keys;
    }

    /** The channels are here, for the first time or again. */
    private void filled() {
        Channel last = lists.find(playing != null ? playing.key : lists.last("channel"));
        if (group.isEmpty()) group = lists.last("group");
        if (!lists.groups.containsKey(group)) group = last != null && lists.groups.containsKey(last.group) ? last.group : lists.groups.isEmpty() ? "" : lists.groups.keySet().iterator().next();
        List<Channel> here = lists.groups.get(group);
        if (last == null && playing == null && here != null) last = here.get(0);
        boolean browsing = playing != null && !full;
        grid.fill(lists, browsing ? grid.group() : group, browsing && grid.channel() != null ? grid.channel() : last);
        if (playing == null && last != null) play(last, 0);
    }

    private void play(Channel one, int wait) {
        boolean same = watch.channel() != null && watch.channel().key.equals(one.key);
        if (wait > 0 && !same) watch.drop();
        playing = one;
        lists.last("channel", one.key);
        lists.last("group", group);
        later.removeCallbacks(begin);
        later.postDelayed(begin, wait);
    }

    private final Runnable begin = new Runnable() { @Override public void run() { if (going && playing != null) { grid.playing(playing.key); watch.play(playing, Playlist.copies(lists.all, playing)); } } };

    /** To the next channel of the group, or the one before. */
    private void step(int by) {
        List<Channel> all = lists.groups.get(group);
        if (all == null || all.isEmpty()) return;
        int at = -1;
        for (int n = 0; n < all.size(); n++) if (playing != null && all.get(n).key.equals(playing.key)) { at = n; break; }
        play(all.get(Math.floorMod(at + by, all.size())), 350);  // not for each one passed on the way
        about();
    }

    private final Runnable unbar = new Runnable() { @Override public void run() { bar.hide(); } };

    private void about() {
        if (playing == null) return;
        bar.show(playing);
        later.removeCallbacks(unbar);
        later.postDelayed(unbar, 7000);
    }

    // ---- the two ways it looks

    private void full(boolean yes) {
        full = yes;
        FrameLayout.LayoutParams where = yes ? new FrameLayout.LayoutParams(-1, -1) : new FrameLayout.LayoutParams(px(GuideView.WIDE), px(GuideView.HIGH));
        if (!yes) { where.leftMargin = px(GuideView.LEFT); where.topMargin = px(GuideView.TOP); }
        picture.setLayoutParams(where);
        corners.setVisibility(yes ? View.GONE : View.VISIBLE);
        grid.setVisibility(yes ? View.GONE : View.VISIBLE);
        message.setTextSize(TypedValue.COMPLEX_UNIT_PX, (yes ? 40 : 26) * look.scale);
        if (!yes) { later.removeCallbacks(unbar); bar.setVisibility(View.GONE); }
        else matched();
        detail();
    }

    private void toGuide() {
        full(false);
        grid.fill(lists, group, playing);
        grid.home(playing);
    }

    private void toFull(Channel one) {
        play(one, 0);
        full(true);
        about();
    }

    // ---- the remote

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (setup != null) {
            if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP && !lists.none()) { closeSetup(); return true; }
            return super.dispatchKeyEvent(event);
        }
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER, back = code == KeyEvent.KEYCODE_BACK;
        if (ok || back) {  // these do one thing when pressed, and another when held
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) held = false;
                if (event.isLongPress() && !held) { held = true; if (back) settings(); else options(); }
            } else if (event.getAction() == KeyEvent.ACTION_UP && !held && !event.isCanceled()) {
                if (back) back(); else ok();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS) {
            if (event.getAction() == KeyEvent.ACTION_UP) settings();
            return true;
        }
        if (code == KeyEvent.KEYCODE_MEDIA_RECORD) {
            Channel one = full ? playing : grid.channel();
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && one != null && !panel.open()) { record(one, full ? guide.now(one.id) : grid.chosen()); if (full) about(); }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && move(code)) return true;
        return super.dispatchKeyEvent(event);
    }

    /** The guide shows the group that has been moved to in the list, and its first channel starts. */
    private final Runnable looked = new Runnable() {
        @Override public void run() {
            if (full || !panel.open() || !panel.ofGroups() || panel.group().equals(grid.group())) return;
            grid.group(panel.group());
            follow();
        }
    };

    private boolean move(int code) {
        if (panel.open()) {
            if (panel.key(code)) {
                later.removeCallbacks(looked);
                if (!full && panel.ofGroups()) later.postDelayed(looked, 250);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { panel.close(); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { if (!panel.ofGroups()) panel.groups(new ArrayList<>(lists.groups.keySet()), group); return true; }
            return false;
        }
        if (!full) {
            if (grid.key(code)) { follow(); return true; }
            if (code != KeyEvent.KEYCODE_DPAD_LEFT) return false;
            panel.groups(grid.groups(), grid.group());
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_CHANNEL_UP: step(1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_CHANNEL_DOWN: step(-1); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (bar.open() && bar.chosen) { bar.chosen = false; bar.invalidate(); return true; }
                later.removeCallbacks(unbar);
                bar.setVisibility(View.GONE);
                if (lists.groups.containsKey(group)) panel.channels(group, lists.groups.get(group), playing);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (bar.open()) { later.removeCallbacks(unbar); later.postDelayed(unbar, 7000); bar.chosen = true; bar.invalidate(); } else about();
                return true;
            case KeyEvent.KEYCODE_INFO: about(); return true;
            case KeyEvent.KEYCODE_GUIDE: toGuide(); return true;
            default: return false;
        }
    }

    private void ok() {
        if (panel.open()) {
            if (panel.ofGroups()) {
                String wanted = panel.group();
                if (!full) {
                    later.removeCallbacks(looked);
                    panel.close();
                    if (!wanted.equals(grid.group())) { grid.group(wanted); follow(); }
                    return;
                }
                group = wanted;
                panel.channels(group, lists.groups.get(group), playing);
                return;
            }
            Channel one = panel.channel();
            panel.close();
            if (one != null) { play(one, 0); about(); }
            return;
        }
        if (full && bar.open() && bar.chosen) { record(playing, guide.now(playing.id)); about(); return; }
        if (full) { if (bar.open()) { later.removeCallbacks(unbar); bar.hide(); } else about(); return; }
        Channel one = grid.channel();
        if (one == null) return;
        Programme what = grid.chosen();
        long now = System.currentTimeMillis();
        if (what != null && what.start > now) {
            say("That starts " + (Words.day(what.start).equals(Words.day(now)) ? "at " : "on " + Words.day(what.start) + " at ") + Words.time(what.start));
            return;
        }
        group = grid.group();
        toFull(one);
    }

    private void back() {
        if (panel.open()) { panel.close(); return; }
        if (full) { toGuide(); return; }
        if (!grid.atNow()) { grid.home(grid.channel()); follow(); return; }
        if (SystemClock.elapsedRealtime() - backAt < 3000) { finish(); return; }
        backAt = SystemClock.elapsedRealtime();
        say("Press Back again to leave");
    }

    private void say(String words) { Toast.makeText(this, words, Toast.LENGTH_SHORT).show(); }

    // ---- menus

    /** The other channels in the playlists that have the same live event on. */
    private void also(Channel one, java.util.function.Consumer<List<Channel>> answer) {
        Programme what = guide.now(one.id);
        if (what == null || !what.live) { answer.accept(new ArrayList<>()); return; }
        guide.same(what.title, ids -> {
            List<Channel> found = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            String mine = Playlist.plain(one.name);
            for (Channel each : lists.all) {
                String name = Playlist.plain(each.name);
                if (ids.contains(each.id) && !(each.id.equals(one.id) && name.equals(mine)) && seen.add(each.id + name)) found.add(each);
            }
            answer.accept(found);
        });
    }

    private void elsewhere(Channel one, List<Channel> others) {
        Programme what = guide.now(one.id);
        String[] names = new String[others.size()];
        for (int n = 0; n < names.length; n++) names[n] = others.get(n).slot ? others.get(n).group : others.get(n).name;  // an event has only its own name: say whose it is
        new AlertDialog.Builder(this).setTitle(what == null ? "Also showing on" : Words.split(what.title)[0] + " is also on").setItems(names, (d, n) -> {
            Channel chosen = others.get(n);
            group = chosen.group;
            toFull(chosen);
        }).show();
    }

    private void options() {
        Channel one = panel.open() ? panel.channel() : full ? playing : grid.channel();
        if (one != null) also(one, others -> options(one, others));
    }

    private void options(Channel one, List<Channel> others) {
        if (isFinishing() || isDestroyed()) return;
        boolean mine = lists.favourite(one);
        boolean on = playing != null && one.key.equals(playing.key);
        List<String> names = new ArrayList<>(), sounds = on ? watch.sounds() : new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        if (sounds.size() > 1) {
            names.add("Audio:   " + sounds.get(watch.sound()));
            does.add(() -> sounds(one));
        }
        if (on && watch.others()) { names.add("Try another stream"); does.add(watch::other); }
        if (!others.isEmpty()) { names.add("Also showing on…"); does.add(() -> elsewhere(one, others)); }
        Programme what = panel.open() || full ? guide.now(one.id) : grid.chosen();
        Recording taken = what == null ? store.going(one.key) : store.of(one.id, what);
        names.add(taken == null ? "Record" : taken.state == Recording.GOING ? "Stop recording" : "Don't record");
        does.add(() -> record(one, what));
        if (what != null) {
            Series series = store.series(what.title);
            names.add(series == null ? "Record every episode…" : "Stop recording every episode");
            does.add(() -> every(one, what, series));
        }
        names.add("Recordings…");
        does.add(this::recordings);
        names.add(mine ? "Remove from Favourites" : "Add to Favourites");
        does.add(() -> {
            lists.favourite(one, !mine);
            if (!lists.groups.containsKey(group)) group = one.group;
            grid.fill(lists, lists.groups.containsKey(grid.group()) ? grid.group() : one.group, one);
            say(mine ? "Removed from Favourites" : "Added to Favourites");
        });
        if (full) { names.add("Stream details:   " + (setting("details", false) ? "On" : "Off")); does.add(() -> { flip("details", false); detail(); }); }
        new AlertDialog.Builder(this).setTitle(one.name).setItems(names.toArray(new String[0]), (d, n) -> { panel.close(); does.get(n).run(); }).show();
    }

    // ---- recording

    private static final long MINUTE = 60_000;

    private static Series.Showing showing(Channel one, Programme what) {
        Series.Showing made = new Series.Showing();
        made.guide = one.id; made.title = what.title; made.sub = what.sub; made.text = what.text; made.start = what.start; made.stop = what.stop; made.live = what.live;
        return made;
    }

    /** Records a programme, or stops doing so. Without one, it is for as long as is chosen. */
    private void record(Channel one, Programme what) {
        Recording taken = what == null ? store.going(one.key) : store.of(one.id, what);
        if (taken != null && taken.state == Recording.GOING) { Recorder.stop(taken); say("Recording stopped"); return; }
        if (taken != null) { store.remove(taken); new Thread(() -> { Planner.settle(this); Planner.arm(this); }).start(); say("It won't be recorded"); return; }
        long now = System.currentTimeMillis();
        if (what == null) {
            String[] names = {"30 minutes", "1 hour", "2 hours", "3 hours"};
            int[] minutes = {30, 60, 120, 180};
            new AlertDialog.Builder(this).setTitle("Record for").setItems(names, (d, n) -> {
                Programme made = new Programme();
                made.title = one.name; made.start = now; made.stop = now + minutes[n] * MINUTE;
                Recording plan = Planner.plan(this, one, showing(one, made));
                plan.guide = ""; plan.before = plan.after = 0;
                begin(plan);
            }).show();
            return;
        }
        if (what.stop <= now) { say("That has finished"); return; }
        Recording plan = Planner.plan(this, one, showing(one, what));
        if (plan.from() < now) plan.before = plan.start - now;  // from here on
        begin(plan);
    }

    private void begin(Recording plan) {
        if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] {android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        long now = System.currentTimeMillis();
        new Thread(() -> {
            List<Recording> all = new ArrayList<>(store.all()), others = new ArrayList<>();
            all.add(plan);
            List<Recording> over = Clash.settle(all, Planner.suppliers(this), now);
            if (over.isEmpty() || !over.contains(plan) && over.stream().allMatch(r -> r.over)) { runOnUiThread(() -> taken(plan)); return; }
            for (Recording one : all) if (one != plan && one.state <= Recording.GOING && !one.over && one.from() < plan.until() && one.until() > plan.from()) others.add(one);
            runOnUiThread(() -> tooMany(plan, others));
        }).start();
    }

    private void taken(Recording plan) {
        long now = System.currentTimeMillis();
        store.add(plan);
        if (plan.from() > now) say("It will be recorded");
        else {
            boolean free = false;
            java.util.Set<String> used = Recorder.suppliers();
            Channel one = lists.find(plan.key);
            if (one != null) for (Channel each : Playlist.copies(lists.all, one)) { String theirs = Clash.supplier(each.url); free |= !used.contains(theirs) && !theirs.equals(Watch.supplier); }
            say(free || one == null || Watch.supplier.isEmpty() ? "Recording" : "Recording, from the supplier you were watching on");
        }
        new Thread(() -> { Planner.settle(this); if (Recorder.due(this)) Recorder.start(this); Planner.arm(this); }).start();
    }

    /** Each supplier sends one stream at a time, so something has to go. */
    private void tooMany(Recording plan, List<Recording> others) {
        CharSequence[] names = new CharSequence[others.size() + 1];
        names[0] = lines("Don't record " + Words.split(plan.title)[0], "Keep the others as they are");
        for (int n = 0; n < others.size(); n++) {
            Recording one = others.get(n);
            names[n + 1] = lines((one.state == Recording.GOING ? "Stop recording " : "Drop ") + Words.split(one.title)[0], one.channel + "  •  " + when(one.start) + " – " + Words.time(one.stop));
        }
        new AlertDialog.Builder(this).setTitle("Too many recordings at once").setItems(names, (d, n) -> {
            if (n == 0) return;
            Recording one = others.get(n - 1);
            if (one.state == Recording.GOING) { Recorder.stop(one); one.after = Math.min(one.after, plan.from() - one.stop); } else store.remove(one);
            begin(plan);  // there may still be one too many
        }).show();
    }

    private void every(Channel one, Programme what, Series had) {
        if (had != null) { store.remove(had); new Thread(() -> { Planner.settle(this); Planner.arm(this); }).start(); say("No more will be recorded"); return; }
        new AlertDialog.Builder(this).setTitle("Record every " + Words.split(what.title)[0]).setItems(new String[] {"On any channel", "Only on " + one.name}, (d, n) -> {
            Series made = new Series();
            made.title = what.title; made.key = one.key; made.channel = one.name;
            if (n == 1) made.guide = one.id;
            if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] {android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
            store.add(made);
            new Thread(() -> {
                Planner.look(getApplicationContext());
                int found = 0;
                boolean clash = false;
                for (Recording each : store.all()) if (each.series.equals(made.title) && each.state == Recording.PLANNED) { found++; clash |= each.over; }
                int many = found;
                if (clash) { runOnUiThread(() -> { say("Too many recordings at once: look for the clash here"); coming(); }); return; }
                runOnUiThread(() -> say(many == 0 ? "It will be recorded when it's next on" : many == 1 ? "The next one will be recorded" : "The next " + many + " will be recorded"));
            }).start();
        }).show();
    }

    private static String when(long time) { return Words.day(time).equals(Words.day(System.currentTimeMillis())) ? "Today, " + Words.time(time) : Words.day(time) + ", " + Words.time(time); }

    private static CharSequence lines(String first, String second) {
        android.text.SpannableString both = new android.text.SpannableString(first + "\n" + second);
        both.setSpan(new android.text.style.ForegroundColorSpan(Look.GREY), first.length(), both.length(), 0);
        both.setSpan(new android.text.style.RelativeSizeSpan(0.82f), first.length(), both.length(), 0);
        return both;
    }

    private static String size(long bytes) { return bytes >= 1_000_000_000 ? String.format(java.util.Locale.UK, "%.1f GB", bytes / 1e9) : bytes / 1_000_000 + " MB"; }

    private void recordings() {
        List<Recording> made = store.all();
        made.removeIf(r -> r.state == Recording.PLANNED);
        made.sort((a, b) -> Long.compare(b.start, a.start));
        List<CharSequence> names = new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        for (Recording one : made) {
            String trouble = one.trouble();
            names.add(lines(Words.split(one.title)[0], (one.state == Recording.GOING ? "Recording now  •  " : "") + one.channel + "  •  " + when(one.start) + (one.parts.isEmpty() ? "" : "  •  " + Math.max(1, one.length() / MINUTE) + " min  •  " + size(one.bytes())) + (trouble.isEmpty() ? "" : "  •  " + trouble)));
            does.add(() -> recording(one));
        }
        names.add("Coming up…");
        does.add(this::coming);
        if (!store.series().isEmpty()) { names.add("Every episode…"); does.add(this::followed); }
        int extra = getSharedPreferences("settings", MODE_PRIVATE).getInt("extra", 10);
        names.add("Extra time at the end:   " + extra + " minutes");
        does.add(() -> { getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("extra", extra == 5 ? 10 : extra == 10 ? 20 : extra == 20 ? 30 : 5).apply(); new Thread(() -> Planner.look(getApplicationContext())).start(); recordings(); });
        names.add("Test recording from standby");
        does.add(this::test);
        new AlertDialog.Builder(this).setTitle("Recordings   •   " + size(Store.folder(this).getUsableSpace()) + " free").setItems(names.toArray(new CharSequence[0]), (d, n) -> does.get(n).run()).show();
    }

    private void recording(Recording one) {
        List<String> names = new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        if (!one.parts.isEmpty()) {
            if (one.position > 30000) { names.add("Carry on from " + one.position / MINUTE + " min"); does.add(() -> watch(one, false)); }
            names.add(one.position > 30000 ? "Play from the beginning" : "Play");
            does.add(() -> watch(one, true));
        }
        if (one.state == Recording.GOING) { names.add("Stop recording"); does.add(() -> { Recorder.stop(one); say("Recording stopped"); }); }
        else {
            names.add("Delete");
            does.add(() -> {
                AlertDialog sure = new AlertDialog.Builder(this).setTitle("Delete this recording?").setMessage(one.title).setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, n) -> { store.remove(one); recordings(); }).create();
                sure.show();
                sure.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
            });
        }
        new AlertDialog.Builder(this).setTitle(Words.split(one.title)[0]).setItems(names.toArray(new String[0]), (d, n) -> does.get(n).run()).show();
    }

    private void watch(Recording one, boolean again) { startActivity(new android.content.Intent(this, PlayActivity.class).putExtra("id", one.id).putExtra("again", again)); }

    private void coming() {
        List<Recording> plans = store.all();
        plans.removeIf(r -> r.state != Recording.PLANNED);
        if (plans.isEmpty()) { say("Nothing is waiting to be recorded"); return; }
        plans.sort((a, b) -> Long.compare(a.start, b.start));
        CharSequence[] names = new CharSequence[plans.size()];
        for (int n = 0; n < names.length; n++) names[n] = lines(Words.split(plans.get(n).title)[0], plans.get(n).channel + "  •  " + when(plans.get(n).start) + (plans.get(n).series.isEmpty() ? "" : "  •  every episode") + (plans.get(n).over ? "  •  Too many at once" : ""));
        new AlertDialog.Builder(this).setTitle("Coming up").setItems(names, (d, n) -> new AlertDialog.Builder(this).setTitle(plans.get(n).title).setItems(new String[] {"Don't record this one", "Back to the list"}, (x, i) -> {
            if (i == 0) { store.remove(plans.get(n)); new Thread(() -> { Planner.settle(this); Planner.arm(this); }).start(); }
            coming();
        }).show()).show();
    }

    private void followed() {
        List<Series> all = store.series();
        CharSequence[] names = new CharSequence[all.size()];
        for (int n = 0; n < names.length; n++) names[n] = lines(all.get(n).title, all.get(n).any() ? "On any channel" : "Only on " + all.get(n).channel);
        new AlertDialog.Builder(this).setTitle("Every episode").setItems(names, (d, n) -> new AlertDialog.Builder(this).setTitle(all.get(n).title).setItems(new String[] {"Stop recording every episode", "Back"}, (x, i) -> {
            if (i == 0) { store.remove(all.get(n)); new Thread(() -> { Planner.settle(this); Planner.arm(this); }).start(); say("No more will be recorded"); } else followed();
        }).show()).show();
    }

    /** A minute of the channel that is on, in three minutes' time, to see whether the box wakes up for it. */
    private void test() {
        if (playing == null) return;
        long now = System.currentTimeMillis();
        Programme made = new Programme();
        made.title = "Standby test"; made.start = now + 4 * MINUTE; made.stop = made.start + MINUTE;
        Recording plan = Planner.plan(this, playing, showing(playing, made));
        plan.guide = ""; plan.before = plan.after = 0; plan.test = true;
        begin(plan);
        new AlertDialog.Builder(this).setTitle("Standby test").setMessage("A minute of " + playing.name + " will be recorded at " + Words.time(plan.start) + ".\n\nTurn the box to standby now. Turn it back on after " + Words.time(plan.stop + MINUTE) + ", and look in Recordings.").setPositiveButton("OK", null).show();
    }

    private void sounds(Channel one) {
        List<String> all = watch.sounds();
        if (all.isEmpty()) return;
        int now = watch.sound();
        String[] shown = new String[all.size()];
        for (int n = 0; n < shown.length; n++) shown[n] = all.get(n) + (n == now ? "   ✓" : "");
        AlertDialog box = new AlertDialog.Builder(this).setTitle("Audio").setItems(shown, (d, n) -> watch.sound(n)).create();
        box.show();
        box.getListView().setSelection(now);
    }

    private static String site(String link) {
        if (link.isEmpty()) return "Not set";
        String host = Uri.parse(link.split("\n")[0]).getHost();
        return host == null ? "Set" : host;
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private void settings() {
        List<String> names = new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        names.add("Recordings…");
        does.add(this::recordings);
        for (int n = 0; n < Lists.MOST; n++) {
            int slot = n;
            names.add("Playlist " + (n + 1) + ":   " + site(lists.link(n)));
            does.add(() -> setup(slot));
        }
        if (lists.others(-1) > 1) {
            names.add("Compare the suppliers…");
            does.add(this::compare);
            names.add("Show in the guide:   " + (lists.aside() ? "Playlist 1, the rest are backups" : "All playlists"));
            does.add(() -> { flip("aside", false); lists.use(lists.all); filled(); });
        }
        names.add("Match the TV to the picture:   " + (setting("matching", true) ? "On" : "Off"));
        does.add(() -> { flip("matching", true); say(setting("matching", true) ? "The TV will match each channel" : "The TV will stay as it is"); });
        names.add("Hide event channels with nothing on:   " + (lists.hiding() ? "On" : "Off"));
        does.add(() -> { flip("hiding", true); lists.use(lists.all); filled(); });
        names.add("Refresh the channels and guide");
        does.add(() -> { say("Refreshing"); refresh(true); });
        new AlertDialog.Builder(this).setTitle("Live TV " + version()).setItems(names.toArray(new String[0]), (d, n) -> does.get(n).run()).show();
    }

    /** Whether the suppliers pass on the same pictures. Nothing else plays meanwhile, as each may allow only one stream. */
    private void compare() {
        full(false);
        watch.stop();
        TextView told = words(28, 0);
        told.setPadding(px(48), px(20), px(48), px(20));
        told.setLineSpacing(0, 1.2f);
        told.setText("Starting…");
        Compare work = new Compare(lists.all, words -> runOnUiThread(() -> told.setText(words)));
        AlertDialog box = new AlertDialog.Builder(this).setTitle("Compare the suppliers").setView(told).setPositiveButton("Close", null).create();
        box.setOnDismissListener(d -> { work.stop(); if (going && playing != null) { watch.play(playing, Playlist.copies(lists.all, playing)); watch.resume(); } });
        box.show();
        new Thread(work).start();
    }

    // ---- typing in a playlist

    private void setup(int slot) {
        panel.close();
        full(false);
        setup = new FrameLayout(this);
        setup.setBackgroundColor(0xFF000000);
        TextView title = words(56, 2), hint = words(28, 0), told = words(28, 0);
        title.setText(lists.none() ? "Welcome to Live TV" : "Playlist " + (slot + 1));
        hint.setText("Your Xtream codes login. For a playlist link, put it in the first box and leave the others empty.");
        hint.setTextColor(Look.GREY);
        told.setTextColor(Look.GREY);
        String[] had = (lists.link(slot) + "\n\n ").split("\n");
        EditText server = typed("Server", had[0], false), user = typed("Username", had[1], false), password = typed("Password", had[2].trim(), true);
        Button start = new Button(this);
        start.setText(lists.none() ? "Start" : "Save");
        start.setAllCaps(false);
        start.setTextSize(TypedValue.COMPLEX_UNIT_PX, 32 * look.scale);
        start.setTextColor(0xFFFFFFFF);
        start.setTypeface(getResources().getFont(R.font.inter_semibold));
        start.setBackgroundResource(R.drawable.box_button);
        place(title, 300, 90, 1400, 80);
        place(hint, 300, 180, 1400, 46);
        place(server, 300, 256, 1320, 84);
        place(user, 300, 360, 1320, 84);
        place(password, 300, 464, 1320, 84);
        place(start, 292, 570, 260, 100);
        place(told, 590, 602, 1100, 90);
        page.addView(setup, new FrameLayout.LayoutParams(-1, -1));
        password.setOnEditorActionListener((v, what, event) -> {
            if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(password.getWindowToken(), 0);
            start.requestFocus();
            return true;
        });
        start.setOnClickListener(v -> {
            String first = server.getText().toString().trim(), name = user.getText().toString().trim(), word = password.getText().toString().trim();
            if (!first.isEmpty() && name.isEmpty() != word.isEmpty()) { told.setText(name.isEmpty() ? "The username is missing." : "The password is missing."); return; }
            save(slot, first, name.isEmpty() || first.isEmpty() ? "" : "\n" + name + "\n" + word, told, start);
        });
        server.requestFocus();
    }

    private EditText typed(String what, String had, boolean last) {
        EditText typed = new EditText(this);
        typed.setId(View.generateViewId());
        typed.setSingleLine();
        typed.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | (last ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_URI));
        typed.setImeOptions(last ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        typed.setTypeface(getResources().getFont(R.font.inter));
        typed.setTextSize(TypedValue.COMPLEX_UNIT_PX, 32 * look.scale);
        typed.setTextColor(Look.WHITE);
        typed.setHint(what);
        typed.setHintTextColor(Look.DIM);
        typed.setPadding(px(28), 0, px(28), 0);
        typed.setText(had);
        typed.setSelection(had.length());
        typed.setBackground(edged(false));
        typed.setOnFocusChangeListener((v, on) -> v.setBackground(edged(on)));
        return typed;
    }

    private GradientDrawable edged(boolean on) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(0xFF1A1A1F);
        box.setCornerRadius(px(12));
        box.setStroke(px(4), on ? Look.RED : 0xFF33333B);
        return box;
    }

    private void place(View view, int x, int y, int width, int height) {
        FrameLayout.LayoutParams where = new FrameLayout.LayoutParams(px(width), px(height));
        where.leftMargin = px(x);
        where.topMargin = px(y);
        setup.addView(view, where);
    }

    private void closeSetup() { page.removeView(setup); setup = null; }

    private void save(int slot, String link, String login, TextView told, Button start) {
        if (link.isEmpty()) {
            if (lists.others(slot) == 0) { told.setText("There has to be one playlist."); return; }
            lists.link(slot, "");
            closeSetup();
            reread(true);
            return;
        }
        told.setText("Getting your channels…");
        start.setEnabled(false);
        new Thread(() -> {
            String good = "";
            for (String each : link.contains("://") ? new String[] {link} : new String[] {"https://" + link, "http://" + link}) {
                try { lists.fetch(slot, each + login); good = each + login; break; } catch (Exception e) { Log.w("LiveTV", "new playlist: " + e.getClass().getSimpleName()); }
            }
            String found = good;
            runOnUiThread(() -> {
                if (setup == null) return;
                if (found.isEmpty()) { told.setText("No channels were found. Check what you typed and try again."); start.setEnabled(true); start.requestFocus(); return; }
                lists.link(slot, found);
                closeSetup();
                reread(true);
            });
        }).start();
    }

    // ---- keeping up to date

    private void reread(boolean again) {
        new Thread(() -> {
            List<Channel> kept = lists.kept();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                lists.use(kept);
                filled();
                guide.refresh(lists.ids(), again);
                refreshed = SystemClock.elapsedRealtime();
            });
        }).start();
    }

    private void refresh(boolean again) {
        if (fetching || lists.none()) return;
        fetching = true;
        refreshed = SystemClock.elapsedRealtime();
        new Thread(() -> {
            for (int slot = 0; slot < Lists.MOST; slot++) {
                if (lists.link(slot).isEmpty()) continue;
                try { lists.fetch(slot, lists.link(slot)); } catch (Exception e) { Log.w("LiveTV", "playlist " + (slot + 1) + ": " + e.getClass().getSimpleName()); }
            }
            runOnUiThread(() -> { fetching = false; reread(again); });
        }).start();
    }

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            if (!full) grid.tick();
            panel.invalidate();
            bar.invalidate();
            if (++minutes % 5 == 0) events();
            if (setup == null && SystemClock.elapsedRealtime() - refreshed > REFRESH) refresh(false);
            later.postDelayed(this, 60000 - System.currentTimeMillis() % 60000 + 50);
        }
    };

    @Override protected void onStart() {
        super.onStart();
        going = true;
        if (playing != null) { watch.play(playing, Playlist.copies(lists.all, playing)); watch.resume(); }
        if (refreshed == 0) refreshed = SystemClock.elapsedRealtime() - REFRESH;
        later.removeCallbacks(minute);
        later.postDelayed(minute, 3000);  // the channel first
    }

    @Override protected void onStop() {
        super.onStop();
        going = false;
        later.removeCallbacks(minute);
        later.removeCallbacks(begin);
        watch.stop();
    }

    /** Rounds off the picture in the guide. */
    private final class Corners extends View {
        private final Paint black = new Paint(Paint.ANTI_ALIAS_FLAG);

        Corners(Context context) { super(context); black.setColor(0xFF000000); }

        @Override protected void onDraw(Canvas on) {
            Path path = new Path();
            path.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
            path.addRoundRect(0, 0, getWidth(), getHeight(), px(16), px(16), Path.Direction.CCW);
            on.drawPath(path, black);
        }
    }
}
