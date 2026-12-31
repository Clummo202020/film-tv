package filmandtv.soundtest;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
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

/** Plays one file, and says what happens to its sound. */
@OptIn(markerClass = UnstableApi.class)
public class PlayActivity extends Activity implements AnalyticsListener, Player.Listener {
    private final Handler later = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private PlayerView view;
    private TextView panel;
    private boolean pinned;
    private Format audio, video;
    private AudioSink.AudioTrackConfig output;
    private String decoder = "", problem = "";
    private int dropped, gaps;
    private final StringBuilder stages = new StringBuilder();
    private boolean known, seen, matching, stopped;
    private volatile List<Mkv.Sub> inFile = new ArrayList<>();
    private Subs subs;
    private String voices = "";
    private float rate;
    private String source = "", tv = "", before = "";
    private volatile boolean measured;
    private int frames;
    private long firstFrame, lastFrame = Long.MIN_VALUE;

    private void stage(String what) {
        float after = (android.os.SystemClock.elapsedRealtime() - DiskSource.began) / 1000f;
        stages.append(stages.length() == 0 ? "" : ",  ").append(what).append(String.format(Locale.UK, " %.1fs", after));
        note(what + " after " + after);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.BLACK);
        view = new PlayerView(this);
        view.setUseController(false);  // the keys are handled here
        panel = new TextView(this);
        panel.setTextSize(15);
        panel.setTextColor(Color.WHITE);
        panel.setBackgroundColor(0xCC101018);
        int edge = Math.round(18 * getResources().getDisplayMetrics().density);
        panel.setPadding(edge, edge / 2, edge, edge / 2);
        page.addView(view, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        corner.setMargins(edge, edge, edge, edge);
        page.addView(panel, corner);
        setContentView(page);

        DiskSource.forget();
        panel.setText("Getting ready...");
        File film = new File(getIntent().getStringExtra("path"));
        matching = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("matching", true);
        before = FrameRate.now(this);
        new Thread(() -> {
            float found = FrameRate.inFile(film);
            inFile = Mkv.tracks(film);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                rate = found;
                if (found > 0) source = "in the file";
                if (!matching) { tv = "matching is off"; begin(film); }
                else FrameRate.match(this, found, what -> { tv = what; stage("TV ready"); begin(film); });
            });
        }).start();
    }

    private void begin(File film) {
        if (stopped) return;
        // The sound goes to the sound system untouched where it can take it. FFmpeg decodes whatever is left.
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderers).setMediaSourceFactory(new DefaultMediaSourceFactory(DiskSource::new)).setAudioAttributes(Sound.FILM, true).build();
        player.addAnalyticsListener(this);
        subs = new Subs(player, inFile);
        view.setPlayer(player);
        view.getSubtitleView().setStyle(new CaptionStyleCompat(0xFFE8E8E8, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null));
        view.getSubtitleView().setFractionalTextSize(0.05f);
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(film)));
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        if (rate == 0) player.setVideoFrameMetadataListener((time, release, format, media) -> measure(time));
        player.prepare();
        player.play();
        pin(true);
        later.postDelayed(tick, 500);
    }

    /** Works the rate out from the times of 120 frames in a row. Called on the player's own thread. */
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
            rate = found;
            source = "measured";
            note("frame rate measured " + found);
            if (!matching || found == 0) { if (found == 0) tv = "no steady frame rate"; return; }
            boolean going = player.getPlayWhenReady();
            player.pause();
            FrameRate.match(this, found, what -> { tv = what; if (player != null && going) player.play(); });
        });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() { if (player != null) subs.tick(); write(); later.postDelayed(this, 500); }
    };
    private final Runnable hide = () -> { if (!pinned && problem.isEmpty()) panel.setVisibility(TextView.GONE); };

    private void pin(boolean on) {
        pinned = on;
        panel.setVisibility(on ? TextView.VISIBLE : TextView.GONE);
    }

    private void glance() {
        if (pinned) return;
        panel.setVisibility(TextView.VISIBLE);
        later.removeCallbacks(hide);
        later.postDelayed(hide, 3000);
    }

    private static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.UK, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    private void write() {
        if (player == null) return;
        String verdict, way = "waiting...";
        if (output == null) verdict = audio == null ? "NO SOUND YET" : "STARTING";
        else if (Sound.decoded(output.encoding)) {
            int channels = Sound.channels(output.channelConfig);
            verdict = "DECODED BY THE SHIELD";
            way = Sound.sent(output.encoding) + ", " + Sound.layout(channels) + ", " + output.sampleRate / 1000f + " kHz";
        } else {
            verdict = "UNTOUCHED TO THE SOUND SYSTEM";
            way = Sound.sent(output.encoding);
        }
        String text = new File(getIntent().getStringExtra("path")).getName()
                + "\n\n" + verdict
                + "\nIn the file:   " + (audio == null ? "none found yet" : Sound.inFile(audio))
                + "\nSent out as:   " + way
                + (decoder.isEmpty() || output == null || !Sound.decoded(output.encoding) ? "" : "\nDecoder:   " + decoder)
                + "\nSound tracks:   " + voices
                + "\nSound gaps:   " + gaps
                + "\n\nPicture:   " + (video == null ? "..." : video.width + " x " + video.height
                    + (video.colorInfo != null && C.COLOR_TRANSFER_ST2084 == video.colorInfo.colorTransfer ? ", HDR" : "")
                    + (video.sampleMimeType != null && video.sampleMimeType.contains("dolby-vision") ? ", Dolby Vision" : ""))
                + "\nFrame rate:   " + (rate == 0 ? measured ? "not steady" : "measuring..." : String.format(Locale.UK, "%.3f a second, %s", rate, source))
                + "\nTV:   " + FrameRate.now(this) + ",  " + tv + (before.equals(FrameRate.now(this)) ? "" : "   (was " + before.replaceAll(".* at ", "") + ")")
                + "\nFrames dropped:   " + dropped
                + "\n" + clock(player.getCurrentPosition()) + " of " + clock(player.getDuration()) + (player.isPlaying() ? "" : "   (" + (player.getPlaybackState() == Player.STATE_BUFFERING ? "loading" : "paused") + ")")
                + "\n\nTimings:   " + (stages.length() == 0 ? String.format(Locale.UK, "waiting, %.0fs so far", (android.os.SystemClock.elapsedRealtime() - DiskSource.began) / 1000f) : stages)
                + subs.report()
                + (problem.isEmpty() ? "" : "\n\nPROBLEM: " + problem)
                + "\n\nSelect: pause    Left / Right: 10 seconds    Up: 10 minutes on    Down: next sound track\nRewind: what did they say?    Fast forward: next subtitles    Play: hide this";
        panel.setText(text);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (player == null) return super.dispatchKeyEvent(event);
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                if (down && event.getRepeatCount() == 0) { if (player.getPlayWhenReady()) player.pause(); else player.play(); glance(); }
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (down && event.getRepeatCount() == 0) {
                    String say = subs.missedWords();
                    note("rewind pressed, " + say);
                    if (!say.isEmpty()) Toast.makeText(this, say, Toast.LENGTH_SHORT).show();
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down && event.getRepeatCount() == 0) { subs.next(); glance(); }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) skip(-10000);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) skip(10000);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down && event.getRepeatCount() == 0) skip(600000);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down && event.getRepeatCount() == 0) nextTrack();
                return true;
            case KeyEvent.KEYCODE_MENU: case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (down && event.getRepeatCount() == 0) pin(!pinned);
                return true;
            default: return super.dispatchKeyEvent(event);
        }
    }

    private void skip(long by) {
        long end = player.getDuration();
        long to = Math.max(0, player.getCurrentPosition() + by);
        player.seekTo(end == C.TIME_UNSET ? to : Math.min(to, Math.max(0, end - 5000)));
        glance();
    }

    private void nextTrack() {
        List<Tracks.Group> groups = new ArrayList<>();
        int now = -1;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            if (group.isSelected()) now = groups.size();
            groups.add(group);
        }
        if (groups.size() < 2) { Toast.makeText(this, "This file has only one sound track", Toast.LENGTH_SHORT).show(); return; }
        Tracks.Group next = groups.get((now + 1) % groups.size());
        voices = voices.replaceAll("Chose \\d+", "") + "Now " + ((now + 1) % groups.size() + 1);
        voices = voices.replaceAll("Now \\d+(?=Now)", "");
        output = null;
        decoder = "";
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(new TrackSelectionOverride(next.getMediaTrackGroup(), 0)).build());
        glance();
    }

    // ---- what the player reports
    @Override public void onTracksChanged(EventTime when, Tracks tracks) { if (!known && !tracks.isEmpty()) { known = true; stage("file understood"); later.post(() -> { if (player != null) { String[] voice = Voices.choose(player, player.getCurrentTracks(), inFile); voices = voice[1]; note("sound tracks: " + voices); subs.begin(player.getCurrentTracks(), voice[0]); note(subs.report().trim()); } }); } }
    @Override public void onRenderedFirstFrame(EventTime when, Object where, long ms) { if (!seen) { seen = true; stage("picture"); } }
    @Override public void onAudioInputFormatChanged(EventTime when, Format format, DecoderReuseEvaluation reuse) { audio = format; note("in the file " + Sound.inFile(format)); }
    @Override public void onVideoInputFormatChanged(EventTime when, Format format, DecoderReuseEvaluation reuse) { video = format; }
    @Override public void onAudioDecoderInitialized(EventTime when, String name, long at, long took) { decoder = name; note("decoder " + name); }
    @Override public void onAudioTrackInitialized(EventTime when, AudioSink.AudioTrackConfig config) {
        if (output == null) stage("sound");
        output = config;
        note("sent out as " + Sound.sent(config.encoding) + " " + Sound.channels(config.channelConfig) + " channels " + config.sampleRate);
    }
    @Override public void onAudioUnderrun(EventTime when, int size, long ms, long since) { gaps++; }
    @Override public void onDroppedVideoFrames(EventTime when, int count, long ms) { dropped += count; }
    @Override public void onAudioSinkError(EventTime when, Exception error) { problem = "sound: " + error.getMessage(); note(problem); }
    @Override public void onAudioCodecError(EventTime when, Exception error) { problem = "sound: " + error.getMessage(); note(problem); }
    @Override public void onPlayerError(EventTime when, PlaybackException error) {
        problem = error.getErrorCodeName() + (error.getCause() == null ? "" : ", " + error.getCause().getMessage());
        note(problem);
        panel.setVisibility(TextView.VISIBLE);
    }

    private static void note(String text) { Log.i("SoundTest", text); }

    @Override protected void onStop() {
        super.onStop();
        stopped = true;
        later.removeCallbacksAndMessages(null);
        if (player != null) { player.release(); player = null; }
        finish();
    }
}
