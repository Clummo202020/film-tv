package filmandtv.live;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Works out what is to be recorded from the guide, and wakes the box for it. */
public final class Planner extends BroadcastReceiver {
    private static final long MINUTE = 60_000, KEEP = 3 * 60 * MINUTE, EARLY = 75_000;  // looks at the guide every 3 hours, and wakes up a little before a recording

    @Override public void onReceive(Context context, Intent intent) {
        Log.i("LiveTV", "woken: " + intent.getAction());
        PowerManager.WakeLock awake = context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "livetv:planner");
        awake.acquire(3 * MINUTE);
        Context app = context.getApplicationContext();
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                if (Recorder.due(app)) Recorder.start(app);
                arm(app);
                if ("keep".equals(intent.getAction()) && wanted(app)) {
                    Thread work = new Thread(() -> {
                        Lists lists = new Lists(app);
                        for (int slot = 0; slot < Lists.MOST; slot++) if (!lists.link(slot).isEmpty()) try { lists.fetch(slot, lists.link(slot)); } catch (Exception e) { Log.w("LiveTV", "playlist " + (slot + 1) + ": " + e.getClass().getSimpleName()); }
                        lists.all = lists.kept();
                        Guide.get(app).refresh(lists.ids(), false);  // and then it plans
                    });
                    work.start();
                    work.join(50_000);  // Android doesn't wait much longer
                }
            } catch (RuntimeException | InterruptedException e) { Log.e("LiveTV", "planner", e); }
            finally { result.finish(); }
        }).start();
    }

    private static boolean wanted(Context context) {
        if (!Store.get(context).series().isEmpty()) return true;
        for (Recording one : Store.get(context).all()) if (one.state == Recording.PLANNED) return true;
        return false;
    }

    static long extra(Context context, boolean live) {
        int minutes = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("extra", 10);
        return (live ? Math.max(15, minutes) : minutes) * MINUTE;
    }

    static Recording plan(Context context, Channel on, Series.Showing what) {
        Recording one = new Recording();
        one.id = Long.toHexString(System.nanoTime()) + Integer.toHexString(what.title.hashCode());
        one.title = what.title; one.sub = what.sub; one.text = what.text; one.live = what.live;
        one.start = what.start; one.stop = what.stop;
        one.channel = on.name; one.key = on.key; one.guide = on.id; one.logo = on.logo;
        one.before = 2 * MINUTE;
        one.after = extra(context, what.live);
        return one;
    }

    /** Looks at the guide again: for new episodes, and for what has been moved. Slow: not for the main thread. */
    static synchronized void look(Context context) {
        Store store = Store.get(context);
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (Recording one : store.all()) {
            if (one.state == Recording.PLANNED && one.until() < now) { one.state = Recording.FAILED; one.series = ""; one.note = "The box was off"; changed = true; }
            if (one.state != Recording.PLANNED && one.state != Recording.GOING || one.guide.isEmpty() || one.test) continue;
            if (one.state == Recording.PLANNED && !one.series.isEmpty()) continue;
            Series.Showing best = null;
            for (Series.Showing each : Guide.get(context).showings(one.title)) if (each.guide.equals(one.guide) && Math.abs(each.start - one.start) < 3 * 60 * MINUTE && (best == null || Math.abs(each.start - one.start) < Math.abs(best.start - one.start))) best = each;
            if (best != null && best.stop > now && (best.start != one.start || best.stop != one.stop)) {
                Log.i("LiveTV", "moved: " + one.title + " to " + Words.time(best.start));
                if (one.state == Recording.PLANNED) one.start = best.start;
                one.stop = best.stop;
                changed = true;
            }
        }
        if (changed) store.save();
        List<Series> series = store.series();
        if (!series.isEmpty()) {
            Lists lists = new Lists(context);
            Map<String, Channel> channels = new HashMap<>();
            Map<String, Integer> ranks = new HashMap<>();
            List<Channel> all = lists.kept();
            for (Channel one : all) if (!one.id.isEmpty() && channels.putIfAbsent(one.id, one) == null) ranks.put(one.id, one.number);
            List<Recording> plans = new ArrayList<>(), had = store.had();
            for (Recording one : store.all()) if (one.state == Recording.PLANNED && one.series.isEmpty()) had.add(one);  // asked for by itself
            for (Series one : series) {
                Channel own = null;
                for (Channel each : all) if (each.key.equals(one.key)) { own = each; break; }
                List<Series.Showing> here = new ArrayList<>();
                for (Series.Showing each : Guide.get(context).showings(one.title)) {
                    if (!channels.containsKey(each.guide)) continue;
                    each.rank = own != null && each.guide.equals(own.id) ? 0 : ranks.get(each.guide);
                    here.add(each);
                }
                for (Series.Showing each : one.choose(here, had, now)) {
                    Recording plan = plan(context, own != null && each.guide.equals(own.id) ? own : channels.get(each.guide), each);
                    plan.series = one.title;
                    plans.add(plan);
                }
            }
            store.plans(plans);
            Log.i("LiveTV", "planned " + plans.size() + " from " + series.size() + " series");
        }
        settle(context);
        if (Recorder.due(context)) Recorder.start(context);
        arm(context);
    }

    /** How many can be recorded at once. Slow. */
    static int suppliers(Context context) { return Math.max(1, Clash.suppliers(new Lists(context).kept()).size()); }

    /** Marks the recordings that there is no supplier left for, and cuts extra minutes where that is enough. Slow. */
    static synchronized List<Recording> settle(Context context) {
        Store store = Store.get(context);
        List<Recording> all = store.all(), over = Clash.settle(all, suppliers(context), System.currentTimeMillis());
        for (Recording one : all) one.over = over.contains(one);
        store.save();
        return over;
    }

    /** Sets the clock that wakes the box. */
    static void arm(Context context) {
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        for (Recording one : Store.get(context).all()) if (one.state == Recording.PLANNED && one.until() > now) {
            long at = one.from() - EARLY;
            next = Math.min(next, at > now ? at : one.from() > now ? one.from() + 2000 : now + 30000);  // the recorder is up by then, and this is only to be sure
        }
        AlarmManager clock = context.getSystemService(AlarmManager.class);
        PendingIntent wake = intent(context, "record"), keep = intent(context, "keep");
        if (next == Long.MAX_VALUE) clock.cancel(wake);
        else clock.setAlarmClock(new AlarmManager.AlarmClockInfo(next, PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)), wake);
        SharedPreferences settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        long at = settings.getLong("keep", 0);
        if (at <= now || at > now + KEEP) { at = now + KEEP; settings.edit().putLong("keep", at).apply(); }
        if (wanted(context)) clock.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, keep); else clock.cancel(keep);
        if (next != Long.MAX_VALUE) Log.i("LiveTV", "next recording wakes the box in " + (next - now) / 1000 + " s");
    }

    private static PendingIntent intent(Context context, String what) { return PendingIntent.getBroadcast(context, 0, new Intent(context, Planner.class).setAction(what), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE); }
}
