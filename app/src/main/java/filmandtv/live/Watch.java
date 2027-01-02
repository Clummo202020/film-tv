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
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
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
final class Watch implements AnalyticsListener {
    interface Told { void trouble(String words); void rate(float rate); void failed(); }

    static volatile String supplier = "";  // that the picture is coming from now, so that a recording can use another
    private static final int STALLED = 10000, STUCK = 4000, START = 12000;  // without anything coming, and with plenty here but not playing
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
    private final ArrayDeque<long[]> stops = new ArrayDeque<>();  // when it has had to wait, in the last minute
    private boolean given;  // it has been said that none of them work
    private long stoppedAt;
    private boolean shown;  // there has been a picture from this stream
    private long waiting, began, furthest;  // since when nothing has come, since when it has waited, and how far has come

    Watch(Context context, PlayerView view, Told told) { this.context = context; this.view = view; this.told = told; }

    Channel channel() { return channel; }

    void play(Channel one, List<Channel> copies) {
        if (channel != null && channel.key.equals(one.key) && player != null) { channel = one; return; }
        channel = one;
        this.copies = copies;
        openedAt = SystemClock.elapsedRealtime();
        notice = 0;
        Set<String> poor = poor();  // those found to be below 1080 come last
        if (copies.size() > 2) copies.subList(1, copies.size()).sort(java.util.Comparator.comparing(each -> poor.contains(each.key)));
        if (taken(copies.get(0))) copies.sort(java.util.Comparator.comparing(this::taken));  // a recording keeps the supplier that it has
        at = moved = 0;
        given = false;
        stops.clear();
        countedAt = 0;
        rate = 0;
        tries = 0;
        told.trouble("");
        view.setKeepContentOnPlayerReset(false);
        begin();
    }

    private boolean taken(Channel one) { return Recorder.suppliers().contains(Clash.supplier(one.url)); }

    /** Coming back to the app. */
    void resume() { if (player == null && channel != null) { tries = moved = 0; begin(); } }

    void stop() {
        later.removeCallbacksAndMessages(null);
        supplier = "";
        if (player != null) player.release();
        player = null;
        view.setPlayer(null);
    }

    private Set<String> poor() { return context.getSharedPreferences("streams", Context.MODE_PRIVATE).getStringSet("poor", new HashSet<>()); }

    /** Labels can be wrong, so the picture itself says how good it is. One that was swapped to has to be 1080 or better, while there are more to try. */
    @Override public void onVideoSizeChanged(EventTime when, VideoSize size) {
        if (player == null || size.height == 0) return;
        boolean low = size.height < 900 && size.width < 1700;
        Set<String> poor = new HashSet<>(poor());
        String key = copies.get(at).key;
        if (low ? poor.add(key) : poor.remove(key)) context.getSharedPreferences("streams", Context.MODE_PRIVATE).edit().putStringSet("poor", poor).apply();
        if (low && moved > 0 && moved < copies.size() - 1) next("only " + size.width + " x " + size.height);
    }

    boolean others() { return copies.size() > 1; }

    /** Asked for: the next stream of this channel. */
    void other() {
        if (player == null || !others()) return;
        moved = 0;
        next("asked for");
    }

    private String reason = "", last = "none";
    private long openedAt, notice;  // when it was last said that another is being tried

    private static String plain(String why) {
        return (why.equals("asked for") ? "" : why.startsWith("waiting") ? "This stream keeps buffering.\n" : why.startsWith("nothing") || why.startsWith("stuck") || why.contains("ended") ? "This stream has stopped.\n"
                : why.startsWith("only") ? "The picture quality was too low.\n" : why.startsWith("didn't") ? "This stream didn't start.\n" : "This stream isn't available.\n") + (why.equals("asked for") ? "Trying another stream…" : "Trying another one…");
    }

    /** Lets go of what is playing at once: a provider may allow only one at a time, and takes a moment to notice. */
    void drop() {
        later.removeCallbacksAndMessages(null);
        view.setKeepContentOnPlayerReset(false);
        if (player != null) { player.stop(); player.clearMediaItems(); }
        supplier = "";
        channel = null;
        told.trouble("");
    }

    private void next(String why) {
        do { at = (at + 1) % copies.size(); moved++; } while (moved < copies.size() && taken(copies.get(at)));
        tries = 0;
        stops.clear();
        countedAt = 0;
        rate = 0;
        Log.i("LiveTV", "stream " + (at + 1) + " of " + copies.size() + ": " + why);
        later.removeCallbacksAndMessages(null);
        boolean all = moved >= copies.size();  // none of them will do: wait, and go round again
        last = why;
        notice = SystemClock.elapsedRealtime();
        told.trouble(all ? BROKEN : plain(why));
        view.setKeepContentOnPlayerReset(false);
        later.postDelayed(this::begin, all ? 6000 : 100);
        if (all && !given) { given = true; told.failed(); }
    }

    private void begin() {
        shown = false;
        stoppedAt = 0;
        later.removeCallbacksAndMessages(null);
        if (taken(copies.get(at))) {  // playing it would break the recording
            if (player != null) { player.stop(); player.clearMediaItems(); }
            supplier = "";
            told.trouble(copies.size() > 1 ? "Your suppliers are busy recording." : "The supplier is busy recording.");
            later.postDelayed(this::begin, 5000);
            return;
        }
        if (player == null) {
            DefaultRenderersFactory renderers = new DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true).forceEnableMediaCodecAsynchronousQueueing();
            DefaultExtractorsFactory readers = new DefaultExtractorsFactory().setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES);
            DefaultHttpDataSource.Factory web = new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(10000).setReadTimeoutMs(10000).setTransferListener(traffic);
            player = new ExoPlayer.Builder(context, renderers).setMediaSourceFactory(new DefaultMediaSourceFactory(web, readers))
                    .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(30000, 60000, 2000, 5000).setTargetBufferBytes(100 << 20).setPrioritizeTimeOverSizeThresholds(false).build())
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).build();
            player.addAnalyticsListener(this);
            player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
            player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setPreferredAudioLanguage("en").build());
            view.setPlayer(player);
        }
        supplier = Clash.supplier(copies.get(at).url);
        String url = copies.get(at).url;
        MediaItem.Builder item = new MediaItem.Builder().setUri(Uri.parse(url));
        if (playlists.contains(url)) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player.setMediaItem(item.build());
        measured = frames = 0;
        player.setVideoFrameMetadataListener((time, release, format, media) -> measure(time));
        applied = false;
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build());
        player.prepare();
        player.play();
        waiting = began = SystemClock.elapsedRealtime();
        furthest = Long.MIN_VALUE;
        later.postDelayed(check, 1000);
    }

    private final Runnable check = new Runnable() {
        @Override public void run() {
            if (player == null) return;
            long now = SystemClock.elapsedRealtime(), here = player.getBufferedPosition();
            if (player.getPlaybackState() != Player.STATE_BUFFERING) { waiting = began = now; furthest = here; }
            else {
                if (!shown && now - openedAt > 2500 && notice == 0) { notice = 1; told.trouble("Connecting…"); }
                boolean plenty = here - player.getCurrentPosition() > 4000;
                if (!plenty && here > furthest + 200) { furthest = here; waiting = now; }  // filling up again: give it time
                if (now - waiting > (plenty ? STUCK : shown ? STALLED : START) || now - began > 25000) {
                    String why = (plenty ? "stuck" : "nothing coming") + ", at " + player.getCurrentPosition() + " with up to " + here + counted("picture", player.getVideoDecoderCounters()) + counted("sound", player.getAudioDecoderCounters());
                    reason = plenty ? "stuck with plenty here" : shown ? "nothing arriving for 10 seconds" : "didn't start in 12 seconds";
                    Log.i("LiveTV", why);
                    if (!plenty && others()) next(reason); else again(reason);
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
            int shown = c.renderedOutputBufferCount + c.droppedBufferCount + c.skippedOutputBufferCount;
            if (countedAt == 0 || shown < counted) { counted = shown; countedAt = now; rate = 0; }
            else if (now - countedAt >= 2000) { rate = (shown - counted) * 1000f / (now - countedAt); counted = shown; countedAt = now; }
        }
        int transfer = picture == null || picture.colorInfo == null ? 0 : picture.colorInfo.colorTransfer;
        List<String> all = Labels.of(picture == null ? 0 : picture.width, picture == null ? 0 : picture.height, rate, transfer == C.COLOR_TRANSFER_ST2084 ? "HDR" : transfer == C.COLOR_TRANSFER_HLG ? "HLG" : "",
                sound == null || sound.sampleMimeType == null ? "" : sound.sampleMimeType, sound == null ? 0 : sound.channelCount);
        if (sound != null && tracks().size() > 1 && !Labels.language(sound.language, false).isEmpty()) all.add(Labels.language(sound.language, false));
        return all;
    }

    private static String counted(String what, DecoderCounters c) {
        if (c == null) return ", no " + what;
        c.ensureUpdated();
        return ", " + what + " in " + c.queuedInputBufferCount + " out " + c.renderedOutputBufferCount + " dropped " + c.droppedBufferCount;
    }

    /** The same stream again, or after that another. */
    private void again(String why) {
        if (++tries > (why.endsWith("404") || why.endsWith("410") ? 1 : 3) && others()) { next(why); return; }  // not there at all, or perhaps only for now
        Log.i("LiveTV", "trying again (" + tries + "): " + why);
        later.removeCallbacksAndMessages(null);
        if (tries > 3) { told.trouble(BROKEN); if (!given) { given = true; told.failed(); } }
        view.setKeepContentOnPlayerReset(true);
        later.postDelayed(this::begin, tries < 2 ? 500 : tries < 4 ? 2000 : 8000);
    }

    @Override public void onPlayerError(EventTime when, PlaybackException e) {
        if (player == null) return;
        boolean odd = e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED;
        String url = copies.get(at).url;
        if (odd && playlists.add(url)) { begin(); return; }
        if (odd) playlists.remove(url);
        String why = e.getErrorCodeName().replace("ERROR_CODE_", "").replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        if (e.getCause() instanceof HttpDataSource.InvalidResponseCodeException) why = "the server answered " + ((HttpDataSource.InvalidResponseCodeException) e.getCause()).responseCode;
        again(why);
    }

    @Override public void onPlaybackStateChanged(EventTime when, int state) {
        if (state == Player.STATE_BUFFERING && shown) waits++;
        long now = SystemClock.elapsedRealtime();
        if (state == Player.STATE_BUFFERING && shown) stoppedAt = now;
        if (state == Player.STATE_READY && stoppedAt != 0) {  // a short wait is nothing, but not when it is mostly waiting
            stops.add(new long[] {now, now - stoppedAt});
            stoppedAt = 0;
            long all = 0;
            while (now - stops.peek()[0] > 60000) stops.remove();
            for (long[] one : stops) all += one[1];
            if (all > 20000 && others()) { next("waiting for a third of the last minute"); return; }
        }
        if (state == Player.STATE_ENDED && player.getMediaItemCount() > 0) again("the stream ended");
        if (state == Player.STATE_READY) later.postDelayed(() -> told.trouble(""), Math.max(0, notice + 3500 - SystemClock.elapsedRealtime()));  // long enough to read
    }

    @Override public void onRenderedFirstFrame(EventTime when, Object output, long time) {
        Log.i("LiveTV", "playing after " + (SystemClock.elapsedRealtime() - waiting) + " ms");
        shown = true;
        waits = 0;
        later.postDelayed(() -> tries = moved = 0, 10000);
    }

    // ---- the picture's rate, from the times of 100 frames in a row. Called on the player's own thread.

    private volatile int frames, measured;
    private final long[] times = new long[100];

    private void measure(long time) {
        if (measured != 0) return;
        if (frames > 0 && (time <= times[frames - 1] || time > times[frames - 1] + 400000)) frames = 0;
        times[frames++] = time;
        if (frames < times.length) return;
        measured = 1;
        float found = FrameRate.of(times);
        later.post(() -> { if (player != null) { exact = found; told.rate(found); } });
    }

    private float exact;

    /** The rate of what is playing, once it is known. */
    float exact() { return measured == 0 ? 0 : exact; }

    // ---- the sound, where there is a choice

    private boolean applied;

    private final class Sound { TrackGroup group; int track; String name; boolean on; }

    private List<Sound> tracks() {
        List<Sound> all = new ArrayList<>();
        if (player == null) return all;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int n = 0; n < group.length; n++) {
                if (!group.isTrackSupported(n)) continue;
                Format format = group.getTrackFormat(n);
                Sound one = new Sound();
                one.group = group.getMediaTrackGroup();
                one.track = n;
                one.on = group.isTrackSelected(n);
                String name = Labels.language(format.language, (format.roleFlags & C.ROLE_FLAG_DESCRIBES_VIDEO) != 0);
                one.name = name.isEmpty() ? "Audio " + (all.size() + 1) : name;
                List<String> kind = Labels.of(0, 0, 0, "", String.valueOf(format.sampleMimeType), Math.max(0, format.channelCount));
                if (!kind.isEmpty()) one.name += "   " + kind.get(0);
                all.add(one);
            }
        }
        for (int n = 0; n < all.size(); n++) {  // two of the same have to be told apart
            int same = 1;
            for (int m = 0; m < n; m++) if (all.get(m).name.equals(all.get(n).name)) same++;
            if (same > 1) all.get(n).name += "   (" + same + ")";
        }
        return all;
    }

    List<String> sounds() { List<String> names = new ArrayList<>(); for (Sound one : tracks()) names.add(one.name); return names; }

    int sound() { List<Sound> all = tracks(); for (int n = 0; n < all.size(); n++) if (all.get(n).on) return n; return 0; }

    private String memory() { return "sound " + Playlist.plain(channel.name); }

    /** Chosen from the list, and kept for this channel. */
    void sound(int which) {
        List<Sound> all = tracks();
        if (which >= all.size()) return;
        context.getSharedPreferences("sounds", Context.MODE_PRIVATE).edit().putString(memory(), all.get(which).name).apply();
        use(all.get(which));
    }

    private void use(Sound one) { player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setOverrideForType(new TrackSelectionOverride(one.group, one.track)).build()); }

    @Override public void onTracksChanged(EventTime when, Tracks tracks) {
        List<Sound> all = tracks();
        if (applied || all.isEmpty()) return;
        applied = true;
        String wanted = context.getSharedPreferences("sounds", Context.MODE_PRIVATE).getString(memory(), "");
        for (Sound one : all) if (one.name.equals(wanted) && !one.on) { use(one); return; }
    }

    // ---- the details, for finding out what is wrong

    private volatile long bytes;
    private long bytesThen, bytesAt;
    private float speed;
    private int waits;
    private String decoder = "", soundDecoder = "";

    private final TransferListener traffic = new TransferListener() {
        @Override public void onTransferInitializing(DataSource from, DataSpec what, boolean network) { }
        @Override public void onTransferStart(DataSource from, DataSpec what, boolean network) { }
        @Override public void onBytesTransferred(DataSource from, DataSpec what, boolean network, int count) { bytes += count; }
        @Override public void onTransferEnd(DataSource from, DataSpec what, boolean network) { }
    };

    @Override public void onVideoDecoderInitialized(EventTime when, String name, long at, long took) { decoder = name; }

    @Override public void onAudioDecoderInitialized(EventTime when, String name, long at, long took) { soundDecoder = name; }

    String details(float tv) {
        if (player == null) return "";
        long now = SystemClock.elapsedRealtime(), all = bytes;
        if (now - bytesAt > 1900) { speed = (all - bytesThen) * 8f / 1000 / (now - bytesAt); bytesThen = all; bytesAt = now; }
        Format picture = player.getVideoFormat(), sound = player.getAudioFormat();
        DecoderCounters c = player.getVideoDecoderCounters();
        if (c != null) c.ensureUpdated();
        Runtime box = Runtime.getRuntime();
        return String.format(java.util.Locale.UK, "Picture   %s\nDecoder   %s\nRate   %s, TV %.2f Hz\nSound   %s\nDecoder   %s\nFrames   %d shown, %d dropped\nReady   %.1f seconds\nComing in   %.1f Mb/s\nWaits   %d\nStream   %d of %d\nLast swap   %s\nMemory   %d of %d MB",
                picture == null ? "-" : picture.width + " x " + picture.height + "  " + String.valueOf(picture.sampleMimeType).replace("video/", "") + (picture.codecs == null ? "" : "  " + picture.codecs), decoder,
                exact() > 0 ? String.format(java.util.Locale.UK, "%.3f", exact()) : "not known", tv,
                sound == null ? "-" : String.valueOf(sound.sampleMimeType).replace("audio/", "") + "  " + sound.channelCount + " channels", soundDecoder,
                c == null ? 0 : c.renderedOutputBufferCount, c == null ? 0 : c.droppedBufferCount, (player.getBufferedPosition() - player.getCurrentPosition()) / 1000f, speed, waits, at + 1, copies.size(), last,
                (box.totalMemory() - box.freeMemory()) >> 20, box.maxMemory() >> 20);
    }
}
