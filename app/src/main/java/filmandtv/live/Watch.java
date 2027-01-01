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
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory;
import androidx.media3.ui.PlayerView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Plays one channel at a time, and keeps trying when it stops: nobody should have to do anything about it. */
@OptIn(markerClass = UnstableApi.class)
final class Watch implements Player.Listener {
    interface Told { void trouble(String words); }

    private static final int STALLED = 8000, STUCK = 2500, SLOW = 4000;  // without anything coming, and with plenty here but not playing
    private static final String BROKEN = "This channel isn't working right now.\nTry another one.";
    private final Context context;
    private final PlayerView view;
    private final Told told;
    private final Handler later = new Handler(Looper.getMainLooper());
    private final Set<String> playlists = new HashSet<>();  // addresses that turned out to be HLS
    private ExoPlayer player;
    private Channel channel;
    private List<Channel> copies = new ArrayList<>();  // the streams of this channel
    private int at, tries, moved;  // which of them, how often it has failed, and how many have been given up on
    private final ArrayDeque<Long> stops = new ArrayDeque<>();  // when it has had to wait, in the last minute
    private boolean shown;  // there has been a picture from this stream
    private long waiting;

    Watch(Context context, PlayerView view, Told told) { this.context = context; this.view = view; this.told = told; }

    Channel channel() { return channel; }

    void play(Channel one, List<Channel> copies) {
        if (channel != null && channel.key.equals(one.key) && player != null) { channel = one; return; }
        channel = one;
        this.copies = copies;
        at = moved = 0;
        stops.clear();
        countedAt = 0;
        rate = 0;
        tries = 0;
        told.trouble("");
        begin();
    }

    /** Coming back to the app. */
    void resume() { if (player == null && channel != null) { tries = moved = 0; begin(); } }

    void stop() {
        later.removeCallbacksAndMessages(null);
        if (player != null) player.release();
        player = null;
        view.setPlayer(null);
    }

    boolean others() { return copies.size() > 1; }

    /** Asked for: the next stream of this channel. */
    void other() {
        if (player == null || !others()) return;
        moved = 0;
        next("asked for");
    }

    private void next(String why) {
        at = (at + 1) % copies.size();
        moved++;
        tries = 0;
        stops.clear();
        countedAt = 0;
        rate = 0;
        Log.i("LiveTV", "stream " + (at + 1) + " of " + copies.size() + ": " + why);
        later.removeCallbacksAndMessages(null);
        boolean all = moved >= copies.size();  // none of them will do: wait, and go round again
        told.trouble(all ? BROKEN : "Trying another stream…");
        later.postDelayed(this::begin, all ? 6000 : 100);
    }

    private void begin() {
        shown = false;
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
        String url = copies.get(at).url;
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(url));
        if (playlists.contains(url)) item.setMimeType(MimeTypes.APPLICATION_M3U8);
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
            else {
                long waited = SystemClock.elapsedRealtime() - waiting;
                boolean plenty = player.getBufferedPosition() - player.getCurrentPosition() > 4000;
                if (waited > (plenty ? STUCK : !others() ? STALLED : shown ? SLOW : 7000)) {
                    String why = (plenty ? "stuck" : "nothing coming") + ", at " + player.getCurrentPosition() + " with up to " + player.getBufferedPosition() + counted("picture", player.getVideoDecoderCounters()) + counted("sound", player.getAudioDecoderCounters());
                    if (!plenty && others()) next(why); else again(why);
                    return;
                }
            }
            later.postDelayed(this, 1000);
        }
    };

    private int counted;
    private long countedAt;
    private float rate;

    /** What is playing now. Asked about once a second, it also works out how many pictures a second there are. */
    List<String> labels() {
        if (player == null || player.getPlaybackState() != Player.STATE_READY) { countedAt = 0; return new ArrayList<>(); }
        Format picture = player.getVideoFormat(), sound = player.getAudioFormat();
        DecoderCounters c = player.getVideoDecoderCounters();
        long now = SystemClock.elapsedRealtime();
        if (c != null) {
            c.ensureUpdated();
            int all = c.renderedOutputBufferCount + c.droppedBufferCount + c.skippedOutputBufferCount;
            if (countedAt == 0 || all < counted) { counted = all; countedAt = now; rate = 0; }
            else if (now - countedAt >= 2000) { rate = (all - counted) * 1000f / (now - countedAt); counted = all; countedAt = now; }
        }
        int transfer = picture == null || picture.colorInfo == null ? 0 : picture.colorInfo.colorTransfer;
        return Labels.of(picture == null ? 0 : picture.width, picture == null ? 0 : picture.height, rate, transfer == C.COLOR_TRANSFER_ST2084 ? "HDR" : transfer == C.COLOR_TRANSFER_HLG ? "HLG" : "",
                sound == null || sound.sampleMimeType == null ? "" : sound.sampleMimeType, sound == null ? 0 : sound.channelCount);
    }

    private static String counted(String what, DecoderCounters c) {
        if (c == null) return ", no " + what;
        c.ensureUpdated();
        return ", " + what + " in " + c.queuedInputBufferCount + " out " + c.renderedOutputBufferCount + " dropped " + c.droppedBufferCount;
    }

    /** The same stream again, or after that another. */
    private void again(String why) {
        if (++tries > 1 && others()) { next(why); return; }
        Log.i("LiveTV", "trying again (" + tries + "): " + why);
        later.removeCallbacksAndMessages(null);
        if (tries >= 3) told.trouble(BROKEN);
        later.postDelayed(this::begin, tries < 2 ? 300 : tries < 4 ? 2000 : 8000);
    }

    @Override public void onPlayerError(PlaybackException e) {
        if (player == null) return;
        boolean odd = e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED;
        String url = copies.get(at).url;
        if (odd && playlists.add(url)) { begin(); return; }
        if (odd) playlists.remove(url);
        again(e.getErrorCodeName());
    }

    @Override public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_BUFFERING && shown && others()) {
            long now = SystemClock.elapsedRealtime();
            stops.add(now);
            while (now - stops.peek() > 60000) stops.remove();
            if (stops.size() >= 3) { next("keeps stopping"); return; }
        }
        if (state == Player.STATE_ENDED) again("the stream ended");
        if (state == Player.STATE_READY) told.trouble("");
    }

    @Override public void onRenderedFirstFrame() {
        Log.i("LiveTV", "playing after " + (SystemClock.elapsedRealtime() - waiting) + " ms");
        shown = true;
        later.postDelayed(() -> tries = moved = 0, 10000);
    }
}
