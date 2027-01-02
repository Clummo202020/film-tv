package filmandtv.live;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.SeekParameters;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.ui.PlayerView;
import java.util.ArrayList;
import java.util.List;

/** Plays a recording, which can still be going on. */
@OptIn(markerClass = UnstableApi.class)
public final class PlayActivity extends Activity {
    private final Handler later = new Handler(Looper.getMainLooper());
    private Look look;
    private Recording what;
    private ExoPlayer player;
    private PlayerView view;
    private Over over;
    private List<Long> lengths = new ArrayList<>();
    private long wanted = -1;  // where it is going to, while it is being moved
    private final long[] times = new long[100];
    private volatile int frames, measured;
    private volatile float rate;

    private List<String> labels() {
        androidx.media3.common.Format picture = player.getVideoFormat(), sound = player.getAudioFormat();
        int transfer = picture == null || picture.colorInfo == null ? 0 : picture.colorInfo.colorTransfer;
        return Labels.of(picture == null ? 0 : picture.width, picture == null ? 0 : picture.height, rate, transfer == C.COLOR_TRANSFER_ST2084 ? "HDR" : transfer == C.COLOR_TRANSFER_HLG ? "HLG" : "",
                sound == null || sound.sampleMimeType == null ? "" : sound.sampleMimeType, sound == null ? 0 : sound.channelCount);
    }


    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        look = new Look(this);
        what = Store.get(this).find(String.valueOf(getIntent().getStringExtra("id")));
        if (what == null || what.parts.isEmpty()) { finish(); return; }
        FrameLayout page = new FrameLayout(this);
        view = new PlayerView(this);
        view.setUseController(false);
        view.setFocusable(false);
        page.addView(view, new FrameLayout.LayoutParams(-1, -1));
        over = new Over(this);
        over.setVisibility(View.GONE);
        page.addView(over, new FrameLayout.LayoutParams(-1, -1));
        setContentView(page);
        if (getIntent().getBooleanExtra("again", false)) what.position = 0;
    }

    @Override protected void onStart() { super.onStart(); if (what != null && player == null) { begin(what.position); glance(); } }

    @Override protected void onStop() {
        super.onStop();
        later.removeCallbacksAndMessages(null);
        if (player == null) return;
        long here = here(), all = total();
        what.position = all - here < 60000 && what.state != Recording.GOING ? 0 : here;
        what.seen = true;
        Store.get(this).save();
        player.release();
        player = null;
        view.setPlayer(null);
    }

    private void begin(long from) {
        DefaultRenderersFactory renderers = new DefaultRenderersFactory(this).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true);
        DefaultExtractorsFactory readers = new DefaultExtractorsFactory().setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES).setTsExtractorTimestampSearchBytes(4000 * 188);
        player = new ExoPlayer.Builder(this, renderers).setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(this), readers)).setSeekParameters(SeekParameters.CLOSEST_SYNC)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).build();
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setPreferredAudioLanguage("en").build());
        player.setVideoFrameMetadataListener((time, release, format, media) -> measure(time));
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) wanted = -1;
                if (state != Player.STATE_ENDED) return;
                if (what.state == Recording.GOING && what.length() > total() + 5000) { load(total() - 500); return; }  // there is more of it by now
                if (what.state == Recording.GOING) { later.postDelayed(() -> { if (player != null) load(total() - 500); }, 6000); return; }
                finish();
            }
            @Override public void onPlayerError(PlaybackException e) {
                Log.w("LiveTV", "recording: " + e.getErrorCodeName());
                int next = player.getCurrentMediaItemIndex() + 1;
                if (next < player.getMediaItemCount()) { player.seekTo(next, 0); player.prepare(); return; }
                Toast.makeText(PlayActivity.this, "This recording can't be played any further.", Toast.LENGTH_LONG).show();
                finish();
            }
            @Override public void onRenderedFirstFrame() { Log.i("LiveTV", "recording is playing at " + here() / 1000 + " of " + total() / 1000 + " s"); }
        });
        view.setPlayer(player);
        load(from);
        player.play();
    }

    /** All its parts, as long as they are now. */
    private void load(long from) {
        List<MediaItem> items = new ArrayList<>();
        lengths = new ArrayList<>();
        synchronized (what.parts) { for (Recording.Part one : what.parts) { items.add(MediaItem.fromUri(Uri.fromFile(new java.io.File(one.file)))); lengths.add(one.length); } }
        player.setMediaItems(items);
        to(from);
        player.prepare();
    }

    private long total() { long all = 0; for (long one : lengths) all += one; return all; }

    private long here() {
        if (wanted >= 0) return wanted;
        long all = Math.max(0, player.getCurrentPosition());
        for (int n = 0; n < Math.min(lengths.size(), player.getCurrentMediaItemIndex()); n++) all += lengths.get(n);
        return all;
    }

    private void to(long time) {
        wanted = Math.max(0, Math.min(Math.max(0, total() - 2000), time));
        long left = wanted;
        int part = 0;
        while (part < lengths.size() - 1 && left >= lengths.get(part)) left -= lengths.get(part++);
        player.seekTo(part, left);
    }

    private void measure(long time) {
        if (measured != 0) return;
        if (frames > 0 && (time <= times[frames - 1] || time > times[frames - 1] + 400000)) frames = 0;
        times[frames++] = time;
        if (frames < times.length) return;
        measured = 1;
        rate = FrameRate.of(times);
        later.post(() -> { if (player != null && getSharedPreferences("settings", MODE_PRIVATE).getBoolean("matching", true)) FrameRate.match(this, rate); });
    }

    // ---- the remote

    private final Runnable hide = () -> { if (player != null && player.getPlayWhenReady()) over.setVisibility(View.GONE); };
    private final Runnable draw = new Runnable() { @Override public void run() { if (over.getVisibility() != View.VISIBLE) return; over.invalidate(); later.postDelayed(this, 500); } };

    private void glance() {
        over.setVisibility(View.VISIBLE);
        later.removeCallbacks(draw);
        draw.run();
        later.removeCallbacks(hide);
        later.postDelayed(hide, 5000);
    }

    private final Runnable go = new Runnable() { @Override public void run() { if (player != null && wanted >= 0) to(wanted); } };

    private void move(long by) {
        if (player == null) return;
        wanted = Math.max(0, Math.min(Math.max(0, total() - 2000), here() + by));
        later.removeCallbacks(go);
        later.postDelayed(go, 350);  // once the button is let go
        glance();
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (player == null) return super.onKeyDown(code, event);
        int fast = event.getRepeatCount() > 12 ? 4 : event.getRepeatCount() > 4 ? 2 : 1;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MEDIA_REWIND: move(-10000L * fast); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: move(30000L * fast); return true;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_CHANNEL_UP: case KeyEvent.KEYCODE_MEDIA_NEXT: move(300000); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_CHANNEL_DOWN: case KeyEvent.KEYCODE_MEDIA_PREVIOUS: move(-300000); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (event.getRepeatCount() == 0) { player.setPlayWhenReady(!player.getPlayWhenReady()); glance(); }
                return true;
            case KeyEvent.KEYCODE_MEDIA_STOP: finish(); return true;
            default: return super.onKeyDown(code, event);
        }
    }

    private static String clock(long time) {
        long all = time / 1000;
        return (all >= 3600 ? all / 3600 + ":" + (all / 60 % 60 < 10 ? "0" : "") : "") + all / 60 % 60 + ":" + (all % 60 < 10 ? "0" : "") + all % 60;
    }

    private final class Over extends View {
        private final TextPaint title = look.words(56, Look.WHITE, 2), name = look.words(30, Look.WHITE, 1), small = look.words(26, Look.GREY, 0), label = look.words(21, Look.WHITE, 1);
        private final Paint shade = new Paint();

        Over(Context context) {
            super(context);
            shade.setShader(new LinearGradient(0, 560, 0, 1080, new int[] {0x00000000, 0xD9000000, 0xFF000000}, new float[] {0, .6f, 1}, Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas on) {
            if (player == null) return;
            on.save();
            on.scale(look.scale, look.scale);
            on.drawRect(0, 560, 1920, 1080, shade);
            float x = Look.write(on, what.channel, 96, 825, 800, name);
            x = Look.write(on, "  •  " + Words.day(what.start) + ", " + Words.time(what.start), x, 825, 700, small) + 24;
            for (String one : labels()) {
                float wide = label.measureText(one) + 24;
                RectF where = new RectF(x, 807, x + wide, 843);
                look.edge(on, where, 7, 0x90FFFFFF, 2);
                on.drawText(one, x + 12, 832, label);
                x += wide + 12;
            }
            Look.write(on, Words.split(what.title)[0], 96, 888, 1728, title);
            long here = here(), all = Math.max(1, total());
            look.bar(on, 96, 944, 1728, 8, here / (float) all);
            look.dot(on, 96 + 1728 * Math.min(1, here / (float) all), 948, 11, Look.RED);
            Look.write(on, clock(here) + (player.getPlayWhenReady() ? "" : "  •  Paused"), 96, 988, 600, small);
            String left = (what.state == Recording.GOING ? "Still recording  •  " : "") + clock(Math.max(0, all - here)) + " to go";
            on.drawText(left, 1824 - small.measureText(left), 997, small);
            on.restore();
        }
    }
}
