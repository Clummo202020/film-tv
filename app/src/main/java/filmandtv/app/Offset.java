package filmandtv.app;

import android.content.Context;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;
import java.util.Locale;

/**
 * Moves the sound later or earlier. The picture follows the sound's clock, so it is the clock that is moved,
 * and the sound itself goes out untouched, Atmos included.
 */
@OptIn(markerClass = UnstableApi.class)
final class Offset {
    static final int STEP = 25, MOST = 500;
    private volatile int ms;  // above 0 is later
    private volatile long heard, heardAt;
    private volatile int lead;
    private final Context context;

    Offset(Context context) {
        this.context = context;
        ms = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("audio_offset", 0);
    }

    void move(int way) {
        ms = Math.max(-MOST, Math.min(MOST, ms + way * STEP));
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("audio_offset", ms).apply();
    }

    static String words(int ms) { return ms == 0 ? "0 ms" : (ms > 0 ? "+" : "\u2212") + Math.abs(ms) + " ms"; }
    String words() { return words(ms); }

    String report() { return words() + String.format(Locale.UK, ",  measured %s", words(lead)); }

    /** A picture that is about to be shown, to measure how far it is ahead of the sound. */
    void picture(long time, long release) {
        if (heardAt == 0) return;
        long now = System.nanoTime(), ahead = time - (release - now) / 1000 - heard - (now - heardAt) / 1000;
        ahead -= Math.round(ahead / 1e12) * 1_000_000_000_000L;  // the player counts the sound from there
        lead = (int) (lead * 0.9 + ahead / 1000.0 * 0.1);
    }

    DefaultRenderersFactory renderers() {
        return new DefaultRenderersFactory(context) {
            @Override protected AudioSink buildAudioSink(Context context, boolean floats, boolean speeds) {
                AudioSink usual = super.buildAudioSink(context, floats, speeds);
                return usual == null ? null : new ForwardingAudioSink(usual) {
                    @Override public long getCurrentPositionUs(boolean ended) {
                        long at = super.getCurrentPositionUs(ended);
                        if (at == CURRENT_POSITION_NOT_SET) return at;
                        heard = at;
                        heardAt = System.nanoTime();
                        return at + ms * 1000L;
                    }
                };
            }
        };
    }
}
