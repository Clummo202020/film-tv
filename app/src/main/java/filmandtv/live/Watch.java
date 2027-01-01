package filmandtv.live;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.ui.PlayerView;
import java.util.HashSet;
import java.util.Set;

/** Plays one channel at a time, and keeps trying when it stops: nobody should have to do anything about it. */
@OptIn(markerClass = UnstableApi.class)
final class Watch implements Player.Listener {
    interface Told { void trouble(String words); }

    private static final int STALLED = 8000, STUCK = 2500;  // without anything coming, and with plenty here but not playing
    private final Context context;
    private final PlayerView view;
    private final Told told;
    private final Handler later = new Handler(Looper.getMainLooper());
    private final Set<String> playlists = new HashSet<>();  // addresses that turned out to be HLS
    private ExoPlayer player;
    private Channel channel;
    private int tries;
    private long waiting;

    Watch(Context context, PlayerView view, Told told) { this.context = context; this.view = view; this.told = told; }

    Channel channel() { return channel; }

    void play(Channel one) {
        if (channel != null && channel.key.equals(one.key) && player != null) { channel = one; return; }
        channel = one;
        tries = 0;
        told.trouble("");
        begin();
    }

    /** Coming back to the app. */
    void resume() { if (player == null && channel != null) { tries = 0; begin(); } }

    void stop() {
        later.removeCallbacksAndMessages(null);
        if (player != null) player.release();
        player = null;
        view.setPlayer(null);
    }

    private void begin() {
        later.removeCallbacksAndMessages(null);
        if (player == null) {
            DefaultRenderersFactory renderers = new DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true);
            DefaultExtractorsFactory readers = new DefaultExtractorsFactory().setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES);
            DefaultHttpDataSource.Factory web = new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10000).setReadTimeoutMs(10000);
            player = new ExoPlayer.Builder(context, renderers).setMediaSourceFactory(new DefaultMediaSourceFactory(web, readers))
                    .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(15000, 50000, 1000, 3000).build())
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).build();
            player.addListener(this);
            view.setPlayer(player);
        }
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(channel.url));
        if (playlists.contains(channel.url)) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player.setMediaItem(item.build());
        player.prepare();
        player.play();
        waiting = SystemClock.elapsedRealtime();
        later.postDelayed(check, 1000);
    }

    private final Runnable check = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            if (player.getPlaybackState() != Player.STATE_BUFFERING) waiting = SystemClock.elapsedRealtime();
            else if (SystemClock.elapsedRealtime() - waiting > (player.getBufferedPosition() - player.getCurrentPosition() > 4000 ? STUCK : STALLED)) { again("nothing coming, at " + player.getCurrentPosition() + " with up to " + player.getBufferedPosition() + counted("picture", player.getVideoDecoderCounters()) + counted("sound", player.getAudioDecoderCounters())); return; }
            later.postDelayed(this, 1000);
        }
    };

    private static String counted(String what, androidx.media3.exoplayer.DecoderCounters c) {
        if (c == null) return ", no " + what;
        c.ensureUpdated();
        return ", " + what + " in " + c.queuedInputBufferCount + " out " + c.renderedOutputBufferCount + " dropped " + c.droppedBufferCount;
    }

    private void again(String why) {
        Log.i("LiveTV", "trying again (" + ++tries + "): " + why);
        later.removeCallbacksAndMessages(null);
        if (tries >= 3) told.trouble("This channel isn't working right now.\nTry another one.");
        later.postDelayed(this::begin, tries < 2 ? 300 : tries < 4 ? 2000 : 8000);
    }

    @Override public void onPlayerError(PlaybackException e) {
        if (player == null) return;
        boolean odd = e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED;
        if (odd && playlists.add(channel.url)) { begin(); return; }
        if (odd) playlists.remove(channel.url);
        again(e.getErrorCodeName());
    }

    @Override public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) again("the stream ended");
        if (state == Player.STATE_READY) told.trouble("");
    }

    @Override public void onRenderedFirstFrame() {
        Log.i("LiveTV", "playing after " + (SystemClock.elapsedRealtime() - waiting) + " ms");
        later.postDelayed(() -> tries = 0, 10000);
    }
}
