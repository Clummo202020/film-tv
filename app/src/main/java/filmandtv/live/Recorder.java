package filmandtv.live;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Makes the recordings, whether or not the app is open. Nobody is watching, so it never gives up before the end. */
public final class Recorder extends Service {
    private static final long SPACE = 700L << 20;  // what has to stay free on the box
    private static final Map<String, Job> jobs = new HashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock awake;
    private WifiManager.WifiLock wifi;
    private List<Channel> channels;
    private Lists lists;

    static boolean due(Context context) {
        long now = System.currentTimeMillis();
        for (Recording one : Store.get(context).all()) if (one.state <= Recording.GOING && one.from() - 120_000 < now && one.until() > now) return true;
        return false;
    }

    static void start(Context context) { context.startForegroundService(new Intent(context, Recorder.class)); }

    /** Stops one that is going on, and keeps what there is. */
    static void stop(Recording one) { synchronized (jobs) { Job job = jobs.get(one.id); if (job != null) job.stop = true; } }

    static boolean working(String id) { synchronized (jobs) { return jobs.containsKey(id); } }

    /** Those that recordings are using now. */
    static Set<String> suppliers() { Set<String> used = new HashSet<>(); synchronized (jobs) { for (Job each : jobs.values()) if (!each.supplier.isEmpty()) used.add(each.supplier); } return used; }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "livetv:recorder");
        awake.acquire();
        wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "livetv:recorder");
        wifi.acquire();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("recording", "Recording", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "recording").setSmallIcon(android.R.drawable.presence_video_online).setContentTitle("Live TV is recording").build());
        main.removeCallbacks(look);
        main.post(look);
        return START_STICKY;
    }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        synchronized (jobs) { for (Job each : jobs.values()) each.stop = true; }
        if (wifi.isHeld()) wifi.release();
        if (awake.isHeld()) awake.release();
        super.onDestroy();
    }

    private boolean loading;

    private final Runnable look = new Runnable() {
        @Override public void run() {
            if (channels == null) {
                if (!loading) { loading = true; new Thread(() -> { Lists here = new Lists(getApplicationContext()); List<Channel> all = here.kept(); main.post(() -> { here.all = all; lists = here; channels = all; }); }).start(); }
                main.postDelayed(this, 300);
                return;
            }
            Store store = Store.get(Recorder.this);
            long now = System.currentTimeMillis();
            boolean soon = false;
            synchronized (jobs) {
                for (Recording one : store.all()) {
                    if (jobs.containsKey(one.id)) continue;
                    if (one.due(now)) { Job job = new Job(one); jobs.put(one.id, job); new Thread(job, "recording").start(); }
                    else if (one.state == Recording.GOING) { one.state = one.parts.isEmpty() ? Recording.FAILED : Recording.MADE; store.save(); }  // the box was turned off
                    else if (one.state == Recording.PLANNED && one.from() > now && one.from() - now < 180_000) soon = true;
                }
                if (jobs.isEmpty() && !soon) {
                    Planner.arm(Recorder.this);
                    stopForeground(true);
                    stopSelf();
                    return;
                }
            }
            main.postDelayed(this, soon ? 1000 : 5000);
        }
    };

    /** One recording, from its beginning to its end. */
    private final class Job implements Runnable {
        final Recording of;
        volatile boolean stop;
        volatile String supplier = "";
        private long last;  // when something last came
        private File file;
        private Recording.Part part;
        private boolean full;

        Job(Recording of) { this.of = of; }

        private boolean over() { return stop || full || System.currentTimeMillis() >= of.until(); }

        @Override public void run() {
            Store store = Store.get(Recorder.this);
            long now = System.currentTimeMillis();
            if (of.began == 0) of.began = now;
            last = of.parts.isEmpty() ? now : of.ended;
            if (of.parts.isEmpty() && now - of.from() > 120_000) of.missing += now - Math.max(of.from(), of.start);  // the box was off
            of.state = Recording.GOING;
            store.save();
            Log.i("LiveTV", "recording " + of.title + ", " + (now - of.from()) / 1000 + " s after it was due");
            try { work(store); } catch (RuntimeException e) { Log.e("LiveTV", "recording", e); }
            of.ended = System.currentTimeMillis();
            if (!stop && !full && of.ended - last > 1000) of.missing += of.ended - last;
            if (full) of.note = "the box is full";
            of.state = of.parts.isEmpty() ? Recording.FAILED : Recording.MADE;
            store.save();
            Log.i("LiveTV", "recorded " + of.title + ": " + of.bytes() / 1000000 + " MB, " + of.length() / 1000 + " s in " + of.parts.size() + " parts. " + of.trouble());
            synchronized (jobs) { jobs.remove(of.id); }
            try { Planner.look(getApplicationContext()); } catch (RuntimeException e) { Log.e("LiveTV", "planner", e); }  // if it failed there may be a repeat
            main.post(look);
        }

        /** Its streams: as good a picture first, and from a supplier that nothing else is using. The first playlist is the one that is watched from, so it comes after the others. */
        private List<Channel> streams() {
            Channel one = lists.find(of.key);
            if (one == null) for (Channel each : channels) if (!of.guide.isEmpty() && each.id.equals(of.guide)) { one = each; break; }
            if (one == null) return new ArrayList<>();
            List<Channel> all = new ArrayList<>(Playlist.copies(channels, one));
            Set<String> poor = getSharedPreferences("streams", MODE_PRIVATE).getStringSet("poor", new HashSet<>());
            all.sort(java.util.Comparator.comparing((Channel each) -> poor.contains(each.key)).thenComparing(each -> each.list == 0));
            return all;
        }

        private boolean busy;
        private String from = "", kept = "";  // the stream that is coming, and the one that the last part was from

        /** The next stream from this one on that hasn't failed and that no recording's supplier sends, or -1. Watched is whether it can be from the supplier that is being watched. */
        private int claim(List<Channel> all, int first, Set<Integer> failed, boolean watched) {
            synchronized (jobs) {
                Set<String> used = suppliers();
                for (int n = 0; n < all.size(); n++) {
                    int which = (first + n) % all.size();
                    String theirs = Clash.supplier(all.get(which).url);
                    if (failed.contains(which) || used.contains(theirs) || !watched && theirs.equals(Watch.supplier)) continue;
                    supplier = theirs;
                    return which;
                }
            }
            return -1;
        }

        /** Other channels with the same thing on. */
        private List<Channel> elsewhere(List<Channel> but) {
            List<Channel> found = new ArrayList<>();
            Set<String> had = new HashSet<>();
            for (Channel each : but) had.add(each.key);
            Set<String> ids = Guide.get(Recorder.this).alike(of);
            for (Channel each : channels) if (!each.id.isEmpty() && !each.slot && (each.id.equals(of.guide) || ids.contains(each.id)) && !had.contains(each.key)) found.add(each);
            found.sort(java.util.Comparator.comparing(each -> !each.id.equals(of.guide)));  // the same channel by another name first
            return found;
        }

        private void work(Store store) {
            List<Channel> all = streams();
            if (all.isEmpty()) { of.note = "The channel has gone from the playlist"; return; }
            int at = 0, tries = 0;
            boolean asked = false;
            Set<Integer> failed = new HashSet<>();  // the streams that have been given up on, for now
            while (!over()) {
                int free = claim(all, at, failed, false);
                if (free < 0 && !asked) { asked = true; all.addAll(elsewhere(all)); continue; }
                if (free < 0) free = claim(all, at, failed, true);  // only now from the supplier that is being watched
                if (free < 0) {  // none will do, or others are recording from all of them: wait, and go round again
                    busy = failed.isEmpty();
                    failed.clear();
                    asked = busy;
                    pause(busy ? 3000 : 10000);
                    continue;
                }
                if (free != at) tries = 0;
                at = free;
                Channel one = all.get(at);
                long had = of.bytes();
                String why;
                from = one.key;
                try { why = take(one, store); } catch (IOException | RuntimeException e) { why = e.getMessage() == null || !e.getMessage().startsWith("answer") ? e.getClass().getSimpleName() : e.getMessage(); }
                shut(store);
                supplier = "";
                if (over()) break;
                long got = of.bytes() - had;
                if (got > 20_000_000) { tries = 0; failed.clear(); asked = false; }  // it was working
                tries++;
                Log.i("LiveTV", "recording " + of.title + ": stream " + (at + 1) + " of " + all.size() + " (playlist " + (one.list + 1) + ") " + why + " after " + got / 1000 + " kB");
                if (tries > (why.endsWith("404") || why.endsWith("410") || got > 0 ? 1 : 3) || why.startsWith("too slow")) { tries = 0; failed.add(at); }
                pause(tries == 0 ? 300 : 1000L * tries);
            }
            if (!stop && of.parts.isEmpty() && of.note.isEmpty() && !full) { of.note = busy ? "No supplier was free" : "None of the streams worked"; }
        }

        private void pause(long time) { for (long until = System.currentTimeMillis() + time; System.currentTimeMillis() < until && !over(); ) try { Thread.sleep(200); } catch (InterruptedException e) { return; } }

        private OutputStream out;
        private long begun, checked;

        private void open() throws IOException {
            String name = (of.title + " " + new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm", java.util.Locale.UK).format(new java.util.Date(of.start))).replaceAll("[^\\p{L}\\p{N} ._-]+", " ").replaceAll(" +", " ").trim();
            file = new File(Store.folder(Recorder.this), name + " " + of.id.substring(Math.max(0, of.id.length() - 4)) + (of.parts.isEmpty() ? "" : " part " + (of.parts.size() + 1)) + ".ts");
            out = new BufferedOutputStream(new FileOutputStream(file), 1 << 18);
            part = new Recording.Part();
            part.file = file.getPath();
            begun = System.currentTimeMillis();
            if (!kept.isEmpty() && !kept.equals(from)) of.swaps++;
            kept = from;
        }

        private void keep(byte[] some, int count, Store store) throws IOException {
            long now = System.currentTimeMillis();
            if (out == null) { open(); if (now - last > 1000) of.missing += now - last; }
            out.write(some, 0, count);
            last = now;
            part.bytes += count;
            part.length = now - begun;
            if (part.bytes > 400_000 && !of.parts.contains(part)) { synchronized (of.parts) { of.parts.add(part); } store.save(); }
            if (now - checked > 15000) {
                checked = now;
                of.ended = now;
                store.save();  // in case the box is turned off
                if (file.getParentFile().getUsableSpace() < SPACE) { full = true; Log.w("LiveTV", "the box is full"); }
            }
        }

        private void shut(Store store) {
            if (out == null) return;
            try { out.close(); } catch (IOException e) { Log.w("LiveTV", "recording: " + e.getClass().getSimpleName()); }
            out = null;
            if (!of.parts.contains(part)) file.delete();
            of.ended = System.currentTimeMillis();
            store.save();
        }

        /** Keeps what comes until it stops, and says why it did. */
        private String take(Channel one, Store store) throws IOException {
            HttpURLConnection ask = Net.open(one.url, 10000, 10000);
            try (InputStream in = ask.getInputStream()) {
                byte[] some = new byte[65536];
                int n = in.read(some);
                if (n <= 0) return "nothing came";
                if (n > 6 && new String(some, 0, 7, java.nio.charset.StandardCharsets.ISO_8859_1).equals("#EXTM3U")) return pieces(ask.getURL().toString(), store);
                long since = System.currentTimeMillis(), came = 0;
                do {
                    keep(some, n, store);
                    came += n;
                    long now = System.currentTimeMillis();
                    if (now - since > 30000) { if (came < 900_000) return "too slow"; since = now; came = 0; }
                } while (!over() && (n = in.read(some)) > 0);
                return "ended";
            } finally { ask.disconnect(); }
        }

        /** A stream that comes in pieces, with a list of them that is renewed all the time. */
        private String pieces(String list, Store store) throws IOException {
            Set<String> had = new HashSet<>();
            long fresh = System.currentTimeMillis();
            while (!over()) {
                String better = null;
                List<String> all = new ArrayList<>();
                int best = -1, speed = -1;
                HttpURLConnection ask = Net.open(list, 10000, 10000);
                String base = ask.getURL().toString();
                try (BufferedReader lines = new BufferedReader(new InputStreamReader(ask.getInputStream()))) {
                    for (String line; (line = lines.readLine()) != null; ) {
                        line = line.trim();
                        if (line.startsWith("#EXT-X-KEY") && !line.contains("METHOD=NONE") || line.startsWith("#EXT-X-MAP")) return "can't be recorded";
                        if (line.startsWith("#EXT-X-STREAM-INF")) { java.util.regex.Matcher m = java.util.regex.Pattern.compile("[:,]BANDWIDTH=(\\d+)").matcher(line); speed = m.find() ? Integer.parseInt(m.group(1)) : 0; }
                        else if (!line.isEmpty() && !line.startsWith("#")) {
                            if (speed >= 0) { if (speed > best) { best = speed; better = new URL(new URL(base), line).toString(); } speed = -1; }
                            else all.add(new URL(new URL(base), line).toString());
                        }
                    }
                } finally { ask.disconnect(); }
                if (better != null) { list = better; continue; }
                for (String piece : all) {
                    if (over() || !had.add(piece)) continue;
                    HttpURLConnection get = Net.open(piece, 10000, 10000);
                    try (InputStream in = get.getInputStream()) { byte[] some = new byte[65536]; for (int n; (n = in.read(some)) > 0; ) keep(some, n, store); }
                    finally { get.disconnect(); }
                    fresh = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - fresh > 30000) return "nothing new";
                pause(2000);
            }
            return "ended";
        }
    }
}
