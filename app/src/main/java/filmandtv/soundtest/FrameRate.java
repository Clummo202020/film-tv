package filmandtv.soundtest;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Locale;

/** Finds a film's frame rate, and sets the TV to match it. */
final class FrameRate {
    private static final float[] USUAL = {24000 / 1001f, 24, 25, 30000 / 1001f, 30, 48000 / 1001f, 48, 50, 60000 / 1001f, 60};

    interface Done { void ready(String what); }

    /** The nearest usual rate, or 0 when it isn't near one. */
    static float usual(double rate) {
        float best = 0;
        for (float one : USUAL) if (Math.abs(one - rate) < Math.abs(best - rate)) best = one;
        return Math.abs(best - rate) / best < 0.004 ? best : 0;
    }

    // ---- reading it from an MKV file

    /** The rate that an MKV file gives for its picture, or 0. */
    static float inFile(File film) {
        if (!film.getName().toLowerCase(Locale.UK).matches(".*\\.(mkv|webm)$")) return 0;
        try (RandomAccessFile file = new RandomAccessFile(film, "r")) {
            long[] element = new long[2];  // its id and its size
            if (!next(file, element) || element[0] != 0x1A45DFA3L) return 0;
            file.seek(file.getFilePointer() + element[1]);
            if (!next(file, element) || element[0] != 0x18538067L) return 0;
            for (int n = 0; n < 200 && next(file, element); n++) {
                if (element[0] == 0x1F43B675L || element[1] < 0) return 0;  // the film itself has begun
                if (element[0] == 0x1654AE6BL && element[1] < 16 << 20) {
                    byte[] tracks = new byte[(int) element[1]];
                    file.readFully(tracks);
                    return tracks(tracks);
                }
                file.seek(file.getFilePointer() + element[1]);
            }
        } catch (IOException | RuntimeException e) {
            Log.i("SoundTest", "no frame rate in the file: " + e);
        }
        return 0;
    }

    private static boolean next(RandomAccessFile file, long[] element) throws IOException {
        int first = file.read();
        if (first <= 0) return false;
        int more = Integer.numberOfLeadingZeros(first) - 24;
        long id = first;
        for (int n = 0; n < more; n++) id = id << 8 | file.readUnsignedByte();
        first = file.readUnsignedByte();
        more = Integer.numberOfLeadingZeros(first) - 24;
        long size = first & (0x7F >> more);
        boolean open = size == 0x7F >> more;
        for (int n = 0; n < more; n++) { int b = file.readUnsignedByte(); open &= b == 0xFF; size = size << 8 | b; }
        element[0] = id;
        element[1] = open ? -1 : size;
        return true;
    }

    private static float tracks(byte[] data) {
        int[] at = {0};
        while (at[0] < data.length) {
            long id = number(data, at, false);
            int size = (int) number(data, at, true), end = at[0] + size;
            if (id == 0xAE) {
                long kind = 0, each = 0;
                while (at[0] < end) {
                    long field = number(data, at, false);
                    int length = (int) number(data, at, true);
                    long value = 0;
                    if (field == 0x83 || field == 0x23E383) for (int n = 0; n < length; n++) value = value << 8 | data[at[0] + n] & 0xFF;
                    if (field == 0x83) kind = value;
                    if (field == 0x23E383) each = value;
                    at[0] += length;
                }
                if (kind == 1) return each > 0 ? usual(1e9 / each) : 0;
            }
            at[0] = end;
        }
        return 0;
    }

    private static long number(byte[] data, int[] at, boolean size) {
        int first = data[at[0]++] & 0xFF, more = Integer.numberOfLeadingZeros(first) - 24;
        long value = size ? first & (0x7F >> more) : first;
        for (int n = 0; n < more; n++) value = value << 8 | data[at[0]++] & 0xFF;
        return value;
    }

    // ---- setting the TV

    static String now(Activity activity) {
        Display.Mode mode = activity.getWindowManager().getDefaultDisplay().getMode();
        return String.format(Locale.UK, "%d x %d at %.3f Hz", mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate());
    }

    /** The mode that suits a film: the size that is on now, showing every frame for the same time. */
    static Display.Mode suited(Display display, float rate) {
        Display.Mode now = display.getMode(), best = null;
        float bestScore = 1;
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() != now.getPhysicalWidth() || mode.getPhysicalHeight() != now.getPhysicalHeight()) continue;
            int times = Math.round(mode.getRefreshRate() / rate);
            if (times < 1) continue;
            float off = Math.abs(mode.getRefreshRate() / (rate * times) - 1);
            if (off > 0.0015f) continue;
            // the closest first, and among equals 25 and 30 are shown twice, so that menus stay smooth
            boolean twice = rate > 24.5f && rate < 31;
            float score = (off < 0.0003f ? 0 : 0.5f) + (times == (twice ? 2 : 1) ? 0 : 0.1f * times);
            if (score < bestScore) { bestScore = score; best = mode; }
        }
        return best;
    }

    /** Sets the TV, and calls back when both its picture and its sound are there again. */
    static void match(Activity activity, float rate, Done done) {
        Display display = activity.getWindowManager().getDefaultDisplay();
        Display.Mode wanted = rate == 0 ? null : suited(display, rate);
        if (wanted == null) { done.ready(rate == 0 ? "not known yet" : "the TV has nothing to match it"); return; }
        if (wanted.getModeId() == display.getMode().getModeId()) { done.ready("matched already"); return; }
        String sound = Sound.accepted(activity);
        WindowManager.LayoutParams window = activity.getWindow().getAttributes();
        window.preferredDisplayModeId = wanted.getModeId();
        activity.getWindow().setAttributes(window);
        long began = SystemClock.elapsedRealtime();
        Handler later = new Handler(Looper.getMainLooper());
        later.postDelayed(new Runnable() {
            long changed;
            @Override public void run() {
                if (activity.isDestroyed() || activity.isFinishing()) return;
                long time = SystemClock.elapsedRealtime();
                boolean there = display.getMode().getModeId() == wanted.getModeId();
                if (there && changed == 0) changed = time;
                if (there && time - changed > 1200 && Sound.accepted(activity).equals(sound)) {
                    done.ready(String.format(Locale.UK, "matched in %.1fs", (time - began) / 1000f));
                } else if (time - began > 7000) {
                    done.ready(there ? "matched, but the sound system had changed" : "the TV did not change");
                } else later.postDelayed(this, 200);
            }
        }, 200);
    }

    private FrameRate() {}
}
