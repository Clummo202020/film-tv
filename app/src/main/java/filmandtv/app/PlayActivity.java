package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.PlayerView;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Plays a film or an episode: the sound untouched, the TV matched to its frame rate, and forced subtitles by themselves. */
@OptIn(markerClass = UnstableApi.class)
public class PlayActivity extends Activity implements AnalyticsListener {
    private static final int[] STEPS = {10, 30, 60, 300, 600};  // seconds, for one click of Left or Right, two, and so on
    private static final int HIGH = 480, MENU = 118;  // of the controls, and of the part of them that is only for the menu
    private final Handler later = new Handler(Looper.getMainLooper());
    private Item item;
    private ExoPlayer player;
    private Subs subs;
    private TextView hint, panel, name, line, times, left;
    private Buttons buttons;
    private Offset offset;
    private boolean tuning;  // Left and Right move the sound
    private android.widget.LinearLayout badges;
    private String badged = "";
    private volatile Badges.Seen seen;
    private boolean menu;  // the buttons are showing, and have the remote
    private View bar, done;
    private FrameLayout controls;
    private float scale;
    private volatile List<Mkv.Sub> inFile = new ArrayList<>();
    private volatile List<File> beside = new ArrayList<>();
    private androidx.media3.ui.SubtitleView words;  // for subtitle files
    private boolean known, stopped, saved, technical, matching;
    private int clicks, way, dropped, gaps;
    private long savedAt;
    private Format audio, video;
    private AudioSink.AudioTrackConfig output;
    private String decoder = "", problem = "", voices = "", tv = "", before = "";
    private float rate;
    private boolean sure;  // the file says what its frame rate is
    private volatile boolean measured;
    private int frames;
    private long firstFrame, lastFrame = Long.MIN_VALUE;

    /** Asks where to start, if some has been watched, and plays it. */
    static void open(Activity from, Item item) {
        if (!new File(item.path).exists()) {
            Toast.makeText(from, "That file can't be found. Is the drive plugged in?", Toast.LENGTH_LONG).show();
            return;
        }
        if (item.position <= 0) { go(from, item, false); return; }
        new AlertDialog.Builder(from).setTitle(item.title)
                .setItems(new String[] {"Resume from " + clock((long) (item.position * 1000)), "Start from the beginning"}, (d, n) -> go(from, item, n == 0)).show();
    }

    private static void go(Activity from, Item item, boolean resume) {
        Library.playing = item;
        from.startActivity(new Intent(from, PlayActivity.class).putExtra("start", resume ? (long) (item.position * 1000) : 0));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        item = Library.playing;
        if (item == null || Library.get() == null) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        scale = getResources().getDisplayMetrics().widthPixels / 1920f;
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.BLACK);
        PlayerView view = new PlayerView(this);
        view.setUseController(false);
        page.addView(view, new FrameLayout.LayoutParams(-1, -1));
        words = new androidx.media3.ui.SubtitleView(this);
        page.addView(words, new FrameLayout.LayoutParams(-1, -1));
        controls(page);
        hint = text(40, true);
        hint.setBackground(round(0xB0101014, 18));
        hint.setPadding(px(34), px(20), px(34), px(20));
        page.addView(hint, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        ((FrameLayout.LayoutParams) hint.getLayoutParams()).topMargin = px(80);
        hint.setVisibility(View.GONE);
        offer = text(32, true);
        GradientDrawable box = round(0xE0101014, 14);
        box.setStroke(px(4), Look.RED);
        offer.setBackground(box);
        offer.setPadding(px(40), px(22), px(40), px(22));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        corner.setMargins(0, 0, px(70), px(270));
        page.addView(offer, corner);
        offer.setVisibility(View.GONE);
        panel = text(24, false);
        panel.setBackground(round(0xD0101014, 18));
        panel.setPadding(px(30), px(24), px(30), px(24));
        page.addView(panel, new FrameLayout.LayoutParams(-2, -2));
        ((FrameLayout.LayoutParams) panel.getLayoutParams()).setMargins(px(50), px(50), px(50), 0);
        panel.setVisibility(View.GONE);
        setContentView(page);
        DiskSource.forget();
        before = FrameRate.now(this);
        File film = new File(item.path);
        new Thread(() -> {
            float inside = FrameRate.inFile(film), held = getSharedPreferences("rates", MODE_PRIVATE).getFloat(item.recorded ? "recordings" : film.getName(), 0);
            float found = inside > 0 ? inside : held;  // television keeps to one rate, so it will be as it was the last time
            long start = getIntent().getLongExtra("start", 0);
            new Thread(() -> Mkv.warm(film, start > 0 && item.percent > 0 ? item.percent / 100.0 : 0)).start();
            inFile = Mkv.tracks(film);
            beside = OpenSub.beside(this, film);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                rate = found;
                sure = inside > 0;
                matching = Library.get().setting("matching");
                if (!matching) { tv = "matching is off"; begin(view, film); }
                else FrameRate.match(this, found, what -> { tv = what; begin(view, film); });
            });
        }).start();
    }

    private int px(float size) { return Math.round(size * scale); }

    private GradientDrawable round(int colour, int curve) { GradientDrawable d = new GradientDrawable(); d.setColor(colour); d.setCornerRadius(px(curve)); return d; }

    private TextView text(int size, boolean bold) {
        TextView view = new TextView(this);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * scale);
        view.setTextColor(Look.WHITE);
        view.setTypeface(getResources().getFont(bold ? R.font.inter_semibold : R.font.inter));
        return view;
    }

    /** The title, a bar, the times, and for the menu the buttons and what the film is made of, along the bottom. */
    private void controls(FrameLayout page) {
        controls = new FrameLayout(this);
        controls.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xE0000000, 0x80000000, 0x00000000}));
        page.addView(controls, new FrameLayout.LayoutParams(-1, px(HIGH), Gravity.BOTTOM));
        name = text(42, true);
        line = text(28, false);
        times = text(26, false);
        line.setTextColor(Look.GREY);
        times.setTextColor(Look.GREY);
        bar = new View(this);
        done = new View(this);
        bar.setBackground(round(0x50FFFFFF, 4));
        done.setBackground(round(0xFFE0263F, 4));
        left = text(26, false);
        left.setTextColor(Look.GREY);
        left.setGravity(Gravity.END);
        View[] parts = {name, line, bar, done, times, left};
        int[][] at = {{120, -2}, {182, -2}, {252, 7}, {252, 7}, {278, -2}, {278, -2}};
        for (int n = 0; n < parts.length; n++) {
            FrameLayout.LayoutParams spot = new FrameLayout.LayoutParams(n == 3 ? 0 : px(1780), at[n][1] < 0 ? -2 : px(at[n][1]));
            spot.leftMargin = px(70);
            spot.topMargin = px(at[n][0]);
            controls.addView(parts[n], spot);
        }
        name.setText(item.title);
        line.setText(item.heading);
        offset = new Offset(this);
        buttons = new Buttons(this);
        FrameLayout.LayoutParams spot = new FrameLayout.LayoutParams(-2, px(72));
        spot.leftMargin = px(70);
        spot.topMargin = px(346);
        controls.addView(buttons, spot);
        badges = new android.widget.LinearLayout(this);
        badges.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(-2, px(72), Gravity.END);
        right.rightMargin = px(70);
        right.topMargin = px(346);
        controls.addView(badges, right);
        controls.setVisibility(View.GONE);
    }

    /** What the picture and the sound are, as small labels. */
    private void badges() {
        List<String> all = new ArrayList<>();
        if (video != null) {
            int transfer = video.colorInfo == null ? 0 : video.colorInfo.colorTransfer;
            all.addAll(Badges.picture(video.width, video.height, String.valueOf(video.sampleMimeType).contains("dolby-vision"), transfer == C.COLOR_TRANSFER_ST2084 ? "pq" : transfer == C.COLOR_TRANSFER_HLG ? "hlg" : "", seen, item.recorded));
        }
        if (audio != null && audio.sampleMimeType != null) {
            String family = audio.sampleMimeType.replaceFirst("(vnd\\.dts).*", "$1");
            int same = 0;
            for (Tracks.Group group : player.getCurrentTracks().getGroups()) if (group.getType() == C.TRACK_TYPE_AUDIO && String.valueOf(group.getTrackFormat(0).sampleMimeType).startsWith(family)) same++;
            all.addAll(Badges.sound(audio.sampleMimeType, Math.max(0, audio.channelCount), same < 2, seen));
        }
        if (String.join("|", all).equals(badged)) return;
        badged = String.join("|", all);
        badges.removeAllViews();
        for (String one : all) {
            TextView label = text(23, true);
            label.setText(one);
            label.setIncludeFontPadding(false);
            GradientDrawable edge = round(0x30000000, 8);
            edge.setStroke(px(2), 0x90FFFFFF);
            label.setBackground(edge);
            label.setPadding(px(16), px(10), px(16), px(10));
            android.widget.LinearLayout.LayoutParams gap = new android.widget.LinearLayout.LayoutParams(-2, -2);
            gap.leftMargin = px(14);
            badges.addView(label, gap);
        }
    }

    private void openMenu() {
        menu = true;
        buttons.choose(player.getPlayWhenReady() ? Buttons.PAUSE : Buttons.PLAY);
        glance();
    }

    private void closeMenu() { menu = false; tune(false); controls.setVisibility(View.GONE); }

    private void press() {
        switch (buttons.chosen()) {
            case Buttons.PAUSE: player.pause(); buttons.choose(Buttons.PLAY); glance(); return;
            case Buttons.PLAY: player.play(); closeMenu(); return;
            case Buttons.OFFSET: tune(!tuning); glance(); return;
            default: finish();
        }
    }

    private void tune(boolean on) {
        tuning = on;
        buttons.name(Buttons.OFFSET, on ? "\u2039   " + offset.words() + "   \u203a" : "Audio offset");
    }

    private void begin(PlayerView view, File film) {
        if (stopped) return;
        DefaultRenderersFactory renderers = offset.renderers()
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderers).setMediaSourceFactory(new DefaultMediaSourceFactory(DiskSource::new)).setAudioAttributes(Sound.FILM, true).build();
        player.addAnalyticsListener(this);
        subs = new Subs(player, inFile, beside);
        view.setPlayer(player);
        for (androidx.media3.ui.SubtitleView one : new androidx.media3.ui.SubtitleView[] {view.getSubtitleView(), words}) {
            one.setStyle(new CaptionStyleCompat(0xFFE8E8E8, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, getResources().getFont(R.font.inter)));
            one.setFractionalTextSize(0.05f);
        }
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(film)), getIntent().getLongExtra("start", 0));
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        player.setVideoFrameMetadataListener((time, release, format, media) -> { if (!sure) measure(time); offset.picture(time, release); });
        player.prepare();
        player.play();
        savedAt = SystemClock.elapsedRealtime();
        later.post(tick);
        later.post(spell);
        new Thread(() -> seen = Badges.look(film)).start();
    }

    /** Works out the frame rate from the times of 120 frames in a row. Called on the player's own thread. */
    private void measure(long time) {
        if (measured) return;
        if (frames > 1 && Math.abs(time - lastFrame) > 3 * (lastFrame - firstFrame) / (frames - 1) / 2 || time <= lastFrame) frames = 0;
        if (frames == 0) firstFrame = time;
        lastFrame = time;
        if (++frames < 120) return;
        measured = true;
        float found = FrameRate.usual(1e6 * (frames - 1) / (lastFrame - firstFrame));
        later.post(() -> {
            if (player == null) return;
            if (found > 0) getSharedPreferences("rates", MODE_PRIVATE).edit().putFloat(item.recorded ? "recordings" : new File(item.path).getName(), found).apply();
            if (found > 0 && found == rate) return;
            rate = found;
            if (!matching) return;
            if (found == 0) { tv = "no steady frame rate"; return; }
            boolean going = player.getPlayWhenReady();
            player.pause();
            FrameRate.match(this, found, what -> { tv = what; if (player != null && going) player.play(); });
        });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            subs.tick();
            checkPlaces();
            if (controls.getVisibility() == View.VISIBLE) draw();
            if (technical) panel.setText(report());
            if (player.isPlaying() && SystemClock.elapsedRealtime() - savedAt > 30000) save(false);
            later.postDelayed(this, 500);
        }
    };

    private List<Srt.Line> spelt = new ArrayList<>();

    /** Draws the lines of a subtitle file as they come. */
    private final Runnable spell = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            List<Srt.Line> now = subs.words();
            if (now == null) now = new ArrayList<>();
            if (!now.equals(spelt)) {
                spelt = now;
                List<androidx.media3.common.text.Cue> cues = new ArrayList<>();
                for (Srt.Line line : now) {
                    androidx.media3.common.text.Cue.Builder cue = new androidx.media3.common.text.Cue.Builder().setText(android.text.Html.fromHtml(line.text.replace("\n", "<br>"), android.text.Html.FROM_HTML_MODE_LEGACY));
                    if (line.top) cue.setLine(0.05f, androidx.media3.common.text.Cue.LINE_TYPE_FRACTION).setLineAnchor(androidx.media3.common.text.Cue.ANCHOR_TYPE_START);
                    cues.add(cue.build());
                }
                words.setCues(cues);
            }
            later.postDelayed(this, 80);
        }
    };

    // ---- subtitles from OpenSubtitles

    private boolean fetching;

    private interface Got { void file(File file); }

    /** Gets the best subtitles on another thread. Careful leaves out those that may not fit. */
    private void fetch(boolean forced, boolean careful, Got then) {
        OpenSub site = new OpenSub(this);
        if (fetching || !site.ready()) return;
        fetching = true;
        File film = new File(item.path);
        new Thread(() -> {
            File saved = null;
            String problem = "";
            try {
                List<OpenSub.Found> found = site.search(item, forced);
                if (careful) found.removeIf(one -> !(one.exact || one.cut && (one.group || one.same)));
                if (found.isEmpty()) problem = "OpenSubtitles has none for this";
                else {
                    byte[] data = site.download(found.get(0).file);
                    if (forced && Srt.read(Srt.text(data)).size() > 300) problem = "OpenSubtitles has none for this";  // full ones with the wrong label
                    else saved = site.save(film, forced, data);
                }
                if (careful || saved == null) site.looking(film);
            } catch (java.io.IOException e) { problem = e.getMessage(); }
            File got = saved;
            String said = problem;
            Log.i("FilmTV", "subtitles: " + (got == null ? said : "got " + (forced ? "forced" : "full")));
            later.post(() -> {
                fetching = false;
                if (player == null) return;
                if (got != null) then.file(got); else if (!careful) say(said, 3000);
            });
        }).start();
    }

    /** Soon after the start: full subtitles for a foreign film, and otherwise those for the foreign parts. */
    private final Runnable look = () -> {
        if (player == null || !subs.wanting() || !Library.get().setting("os_auto") || new OpenSub(this).looked(new File(item.path))) return;
        boolean foreign = subs.foreign();
        fetch(!foreign, true, file -> { if (subs.isOff()) { subs.add(file, "from OpenSubtitles"); say((foreign ? "English" : "Forced") + " subtitles added", 2500); } });
    };

    /** Lets the user choose from what there is. */
    private void find(boolean forced) {
        OpenSub site = new OpenSub(this);
        if (!site.ready()) { say("Add your OpenSubtitles account in Settings first", 4000); return; }
        say("Looking on OpenSubtitles...", 8000);
        new Thread(() -> {
            List<OpenSub.Found> found = new ArrayList<>();
            String problem = "OpenSubtitles has none for this";
            try { found = site.search(item, forced); } catch (java.io.IOException e) { problem = e.getMessage(); }
            List<OpenSub.Found> all = found.subList(0, Math.min(30, found.size()));
            String said = problem;
            later.post(() -> {
                if (player == null) return;
                hint.setVisibility(View.GONE);
                if (all.isEmpty()) { say(said, 3500); return; }
                CharSequence[] names = new CharSequence[all.size()];
                for (int n = 0; n < names.length; n++) {
                    android.text.SpannableString one = new android.text.SpannableString(all.get(n).release + "\n" + all.get(n).about());
                    one.setSpan(new android.text.style.ForegroundColorSpan(Look.GREY), all.get(n).release.length(), one.length(), 0);
                    one.setSpan(new android.text.style.RelativeSizeSpan(0.82f), all.get(n).release.length(), one.length(), 0);
                    names[n] = one;
                }
                new AlertDialog.Builder(this).setTitle((forced ? "Forced" : "Full") + " subtitles, best first").setItems(names, (d, n) -> take(site, all.get(n), forced)).show();
            });
        }).start();
    }

    private void take(OpenSub site, OpenSub.Found one, boolean forced) {
        say("Getting it...", 8000);
        new Thread(() -> {
            File saved = null;
            String problem = "";
            try { saved = site.save(new File(item.path), forced, site.download(one.file)); } catch (java.io.IOException e) { problem = e.getMessage(); }
            File got = saved;
            String said = problem;
            later.post(() -> { if (player == null) return; if (got == null) { say(said, 4000); return; } subs.add(got, "chosen"); say("Subtitles on", 1500); });
        }).start();
    }

    private void draw() {
        long at = player.getCurrentPosition(), end = player.getDuration();
        if (end == C.TIME_UNSET || end <= 0) return;
        done.getLayoutParams().width = Math.round(px(1780) * Math.min(1f, (float) at / end));
        done.requestLayout();
        String finish = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, Locale.UK).format(new java.util.Date(System.currentTimeMillis() + end - at));
        times.setText(clock(at) + " played");
        left.setText(clock(end - at) + " to go   \u2022   ends at " + finish);
        if (menu) badges();
    }

    private final Runnable hideControls = () -> { if (player != null && player.getPlayWhenReady()) closeMenu(); };
    private final Runnable hideHint = () -> hint.setVisibility(View.GONE);

    private void glance() {
        buttons.setVisibility(menu ? View.VISIBLE : View.GONE);
        badges.setVisibility(menu ? View.VISIBLE : View.GONE);
        controls.setTranslationY(menu ? 0 : px(MENU));
        controls.setVisibility(View.VISIBLE);
        draw();
        later.removeCallbacks(hideControls);
        later.postDelayed(hideControls, tuning ? 20000 : menu ? 6000 : 3000);
    }

    private void say(String what, int time) {
        hint.setText(what);
        hint.setVisibility(View.VISIBLE);
        later.removeCallbacks(hideHint);
        later.postDelayed(hideHint, time);
    }

    static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.UK, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(Locale.UK, "%d:%02d", s / 60, s % 60);
    }

    // ---- the remote

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (player == null) return super.dispatchKeyEvent(event);
        boolean press = event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.isLongPress()) { held = true; options(); }
                else if (press) held = false;
                else if (event.getAction() == KeyEvent.ACTION_UP && !held) { if (offer.getVisibility() == View.VISIBLE) takeOffer(); else if (menu) press(); else openMenu(); }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (press && tuning) { tune(false); glance(); closed = true; return true; }
                if (press && menu) { closeMenu(); closed = true; return true; }
                if (press && offer.getVisibility() == View.VISIBLE) { offer.setVisibility(View.GONE); closed = true; return true; }
                if (closed && event.getAction() == KeyEvent.ACTION_UP) { closed = false; return true; }
                return super.dispatchKeyEvent(event);
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE: if (press) pause(); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: if (tuning) shift(event, 1); else if (press && menu) { buttons.move(1); glance(); } else if (press) click(1); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: if (tuning) shift(event, -1); else if (press && menu) { buttons.move(-1); glance(); } else if (press) click(-1); return true;
            case KeyEvent.KEYCODE_DPAD_UP: if (press && !menu) { say("+10 minutes", 1200); skip(600); } return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (press && !menu) { say("\u221210 minutes", 1200); skip(-600); } return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND: if (press) missed(); return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: if (press) { subs.next(); say(subs.now(), 2000); } return true;
            case KeyEvent.KEYCODE_MEDIA_STOP: if (press) finish(); return true;
            default: return super.dispatchKeyEvent(event);
        }
    }

    private boolean held, closed;

    private void shift(KeyEvent event, int way) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return;
        offset.move(way);
        tune(true);
        glance();
    }

    /** What did they say? Gets full subtitles first if there are none. */
    private void missed() {
        long from = player.getCurrentPosition();
        String what = subs.missedWords();
        boolean get = what.equals(Subs.NONE) && new OpenSub(this).ready();
        if (!what.isEmpty()) say(get ? "Getting subtitles..." : what, 2500);
        if (get) fetch(false, false, file -> subs.addForMissed(file, from + 4000));
    }

    // ---- intros, recaps and credits

    private TextView offer;  // Skip intro, while there is one to skip
    private org.json.JSONObject places;  // what is still to be offered
    private boolean asked;
    private double offerEnd, noteAt;
    private long offerUntil;
    private String note = "";

    /** Finds the places on another thread, as a recap may start at once. */
    private void findPlaces(double total) {
        asked = true;
        boolean film = item.show.isEmpty();
        if (!Library.get().setting(film ? "credits_note" : "skip_popup")) return;
        new Thread(() -> {
            try {
                org.json.JSONObject found = new Web(this).skips(item, total);
                Log.i("FilmTV", "skips: " + found);
                later.post(() -> { if (film) { note = Skips.note(found); noteAt = Skips.noteAt(found, total); } else places = found; });
            } catch (Exception e) { Log.i("FilmTV", "no skip times: " + e); }  // it is only a convenience
        }).start();
    }

    private void checkPlaces() {
        long length = player.getDuration();
        if (length == C.TIME_UNSET || length <= 0) return;
        if (!asked) findPlaces(length / 1000.0);
        double at = player.getCurrentPosition() / 1000.0;
        if (!note.isEmpty() && at >= noteAt - 2) { say("Before you go:   " + note, 9000); note = ""; }
        if (offer.getVisibility() == View.VISIBLE) {
            if (at >= offerEnd - 1 || SystemClock.elapsedRealtime() > offerUntil) offer.setVisibility(View.GONE);
            return;
        }
        if (places == null) return;
        for (String kind : Skips.KINDS) {
            org.json.JSONArray place = places.optJSONArray(kind);
            if (place == null || at < place.optDouble(0) || at >= place.optDouble(1) - 3) continue;
            places.remove(kind);  // offered once
            offerEnd = place.optDouble(1);
            offerUntil = SystemClock.elapsedRealtime() + 20000;
            offer.setText("Skip " + kind);
            offer.setVisibility(View.VISIBLE);
            return;
        }
    }

    private void takeOffer() {
        offer.setVisibility(View.GONE);
        player.seekTo((long) (offerEnd * 1000));
    }

    private void pause() {
        if (player.getPlayWhenReady()) player.pause(); else player.play();
        if (menu && !tuning) buttons.choose(player.getPlayWhenReady() ? Buttons.PAUSE : Buttons.PLAY);
        glance();
    }

    private final Runnable jump = () -> { int by = way * STEPS[Math.min(clicks, STEPS.length) - 1]; clicks = 0; skip(by); };

    /** One click of Left or Right is 10 seconds, two are 30, three a minute, four 5 minutes. */
    private void click(int direction) {
        if (direction != way) clicks = 0;
        way = direction;
        clicks++;
        int step = STEPS[Math.min(clicks, STEPS.length) - 1];
        say((way > 0 ? "+" : "\u2212") + (step < 60 ? step + " seconds" : Library.count(step / 60, "minute")), 1200);
        later.removeCallbacks(jump);
        later.postDelayed(jump, 600);
    }

    private void skip(int seconds) {
        if (player == null) return;
        long end = player.getDuration(), to = player.getCurrentPosition() + seconds * 1000L;
        if (end != C.TIME_UNSET && to >= end) { save(true); finish(); return; }  // past the end closes it
        player.seekTo(Math.max(0, to));
        glance();
    }

    private void options() {
        String[] names = {"Next sound track", "Next subtitles", "Find subtitles...", "Find forced subtitles...", technical ? "Hide technical details" : "Technical details"};
        new AlertDialog.Builder(this).setItems(names, (d, n) -> {
            if (player == null) return;
            if (n == 0) nextSound();
            if (n == 1) { subs.next(); say(subs.now(), 2000); }
            if (n == 2 || n == 3) find(n == 3);
            if (n == 4) { technical = !technical; panel.setVisibility(technical ? View.VISIBLE : View.GONE); if (technical) panel.setText(report()); }
        }).show();
    }

    private void nextSound() {
        List<Tracks.Group> groups = new ArrayList<>();
        int now = -1;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            if (group.isSelected()) now = groups.size();
            groups.add(group);
        }
        if (groups.size() < 2) { say("Only one sound track", 2000); return; }
        Format next = groups.get((now + 1) % groups.size()).getTrackFormat(0);
        output = null;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(new TrackSelectionOverride(groups.get((now + 1) % groups.size()).getMediaTrackGroup(), 0)).build());
        say((next.label == null ? "" : next.label + ", ") + Sound.inFile(next), 2500);
    }

    // ---- what the player reports

    private String report() {
        return new File(item.path).getName()
                + "\n\nSound in the file:   " + (audio == null ? "..." : Sound.inFile(audio))
                + "\nSent out as:   " + (output == null ? "..." : Sound.sent(output.encoding) + (Sound.decoded(output.encoding) ? ", " + Sound.layout(Sound.channels(output.channelConfig)) + ", decoded by " + decoder : ", untouched"))
                + "\nSound tracks:   " + voices + "\nSound gaps:   " + gaps + "\nAudio offset:   " + offset.report()
                + "\n\nPicture:   " + (video == null ? "..." : video.width + " x " + video.height + (String.valueOf(video.sampleMimeType).contains("dolby-vision") ? ", Dolby Vision" : ""))
                + "\nFrame rate:   " + (rate == 0 ? "not known" : String.format(Locale.UK, "%.3f", rate)) + "\nTV:   " + FrameRate.now(this) + ",  " + tv + "\nFrames dropped:   " + dropped
                + subs.report() + (problem.isEmpty() ? "" : "\n\nPROBLEM:   " + problem);
    }

    @Override public void onTracksChanged(EventTime when, Tracks tracks) {
        if (known || tracks.isEmpty()) return;
        known = true;
        later.post(() -> {
            if (player == null) return;
            String[] voice = Voices.choose(player, player.getCurrentTracks(), inFile);
            voices = voice[1];
            subs.begin(player.getCurrentTracks(), voice[0]);
            later.postDelayed(look, 4000);
        });
    }
    @Override public void onPlaybackStateChanged(EventTime when, int state) { if (state == Player.STATE_ENDED) later.post(() -> { save(true); finish(); }); }
    @Override public void onAudioInputFormatChanged(EventTime when, Format format, DecoderReuseEvaluation reuse) { audio = format; }
    @Override public void onVideoInputFormatChanged(EventTime when, Format format, DecoderReuseEvaluation reuse) { video = format; }
    @Override public void onAudioDecoderInitialized(EventTime when, String what, long at, long took) { decoder = what; }
    @Override public void onAudioTrackInitialized(EventTime when, AudioSink.AudioTrackConfig config) { output = config; }
    @Override public void onAudioUnderrun(EventTime when, int size, long ms, long since) { gaps++; }
    @Override public void onDroppedVideoFrames(EventTime when, int count, long ms) { dropped += count; }
    @Override public void onRenderedFirstFrame(EventTime when, Object where, long ms) { Log.i("FilmTV", "picture after " + (SystemClock.elapsedRealtime() - DiskSource.began) + " ms"); }
    @Override public void onAudioSinkError(EventTime when, Exception error) { problem = "sound: " + error.getMessage(); }
    @Override public void onPlayerError(EventTime when, PlaybackException error) {
        problem = error.getErrorCodeName() + (error.getCause() == null ? "" : ", " + error.getCause().getMessage());
        Log.e("FilmTV", problem, error);
        technical = true;
        panel.setVisibility(View.VISIBLE);
        panel.setText(report());
    }

    private void save(boolean ended) {
        savedAt = SystemClock.elapsedRealtime();
        if (player == null || saved || player.getDuration() == C.TIME_UNSET) return;
        double total = player.getDuration() / 1000.0;
        boolean watched = Library.get().history.played(item, ended ? total : player.getCurrentPosition() / 1000.0, total, ended);
        if (watched && item.recorded) Library.finished = item;
        if (watched && ended) saved = true;
    }

    /** Saves first, as the page behind shows itself before this one has stopped. */
    @Override public void finish() {
        if (player != null) save(false);
        super.finish();
    }

    @Override protected void onStop() {
        super.onStop();
        stopped = true;
        later.removeCallbacksAndMessages(null);
        if (player != null) { save(false); player.release(); player = null; }
        finish();
    }
}
