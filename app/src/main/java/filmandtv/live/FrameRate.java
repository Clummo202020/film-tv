package filmandtv.live;

import android.app.Activity;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

/** Sets the TV to the picture's own rate, so that movement is smooth: 50 Hz for British television. */
final class FrameRate {
    private static final float[] USUAL = {24000 / 1001f, 24, 25, 30000 / 1001f, 30, 50, 60000 / 1001f, 60};

    /** The nearest usual rate, or 0 when it isn't near one. */
    static float usual(double rate) {
        float best = 0;
        for (float one : USUAL) if (Math.abs(one - rate) < Math.abs(best - rate)) best = one;
        return Math.abs(best - rate) / best < 0.004 ? best : 0;
    }

    /** From when each of a run of frames is shown, in microseconds. Some may have been left out. */
    static float of(long[] times) {
        long[] gaps = new long[times.length - 1];
        for (int n = 0; n < gaps.length; n++) gaps[n] = times[n + 1] - times[n];
        long[] sorted = gaps.clone();
        java.util.Arrays.sort(sorted);
        double usual = sorted[sorted.length / 2];
        long all = 0;
        for (long gap : gaps) all += Math.max(1, Math.round(gap / usual));
        return usual(1e6 * all / (times[times.length - 1] - times[0]));
    }

    /** Which of these rates shows every frame for the same time, or -1. The closest first; 25 and 30 are shown twice. */
    static int suited(float[] rates, float rate) {
        int best = -1;
        float bestScore = 1;
        for (int n = 0; n < rates.length; n++) {
            int times = Math.round(rates[n] / rate);
            if (times < 1) continue;
            float off = Math.abs(rates[n] / (rate * times) - 1);
            if (off > 0.0015f) continue;
            float score = (off < 0.0003f ? 0 : 0.5f) + (times == (rate > 24.5f && rate < 31 ? 2 : 1) ? 0 : 0.1f * times);
            if (score < bestScore) { bestScore = score; best = n; }
        }
        return best;
    }

    static void match(Activity activity, float rate) {
        if (rate <= 0) return;
        Display display = activity.getWindowManager().getDefaultDisplay();
        Display.Mode now = display.getMode();
        Display.Mode[] all = java.util.Arrays.stream(display.getSupportedModes()).filter(m -> m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()).toArray(Display.Mode[]::new);
        float[] rates = new float[all.length];
        for (int n = 0; n < all.length; n++) rates[n] = all[n].getRefreshRate();
        int best = suited(rates, rate);
        Log.i("LiveTV", "picture at " + rate + ", TV at " + now.getRefreshRate() + (best < 0 ? ", nothing to match it" : ", wants " + rates[best]));
        if (best < 0 || all[best].getModeId() == now.getModeId()) return;
        WindowManager.LayoutParams window = activity.getWindow().getAttributes();
        window.preferredDisplayModeId = all[best].getModeId();
        activity.getWindow().setAttributes(window);
    }
}
