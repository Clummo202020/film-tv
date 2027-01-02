package filmandtv.live;

import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Takes some of the same channel from every supplier at once, and says which of them are passing on the same pictures. */
final class Compare implements Runnable {
    private static final int SECONDS = 40, CHANNELS = 3, ALIKE = 25;
    private static final String[] FIRST = {"bbc one", "itv1", "itv 1", "sky sports main event", "sky sports news", "tnt sports 1", "channel 4", "sky sports premier league", "bbc two"};
    private final List<Channel> all;
    private final Consumer<String> told;
    private volatile boolean stopped;

    Compare(List<Channel> all, Consumer<String> told) { this.all = new ArrayList<>(all); this.told = told; }

    void stop() { stopped = true; }

    private static boolean tidy(Channel one) { return one.url.startsWith("http") && !one.slot; }

    /** The channels that the most suppliers have, the well-known ones first: name, and then a stream by playlist. */
    static Map<String, Map<Integer, Channel>> choose(List<Channel> all, int many) {
        Map<String, Map<Integer, Channel>> names = new LinkedHashMap<>();
        for (Channel one : all) if (tidy(one)) names.computeIfAbsent(one.name.toLowerCase(Locale.ROOT).trim(), k -> new TreeMap<>()).putIfAbsent(one.list, one);
        Map<String, Map<Integer, Channel>> plain = new LinkedHashMap<>();
        for (Channel one : all) if (tidy(one)) plain.computeIfAbsent(Playlist.plain(one.name), k -> new TreeMap<>()).putIfAbsent(one.list, one);
        int lists = 0;
        for (Map<Integer, Channel> each : plain.values()) lists = Math.max(lists, each.size());
        Map<String, Map<Integer, Channel>> found = new LinkedHashMap<>();
        for (int size = lists; size > 1 && found.size() < many; size--) {
            for (String first : FIRST) for (Map.Entry<String, Map<Integer, Channel>> one : names.entrySet()) if (found.size() < many && one.getValue().size() == size && Playlist.plain(one.getKey()).equals(first)) { if (!has(found, first)) found.put(one.getKey(), one.getValue()); }
            for (String first : FIRST) { Map<Integer, Channel> one = plain.get(first); if (found.size() < many && one != null && one.size() == size && !has(found, first)) found.put(first, one); }
            for (Map.Entry<String, Map<Integer, Channel>> one : names.entrySet()) if (found.size() < many && one.getValue().size() == size && !has(found, Playlist.plain(one.getKey()))) found.put(one.getKey(), one.getValue());
        }
        return found;
    }

    private static boolean has(Map<String, Map<Integer, Channel>> found, String plain) { for (String one : found.keySet()) if (Playlist.plain(one).equals(plain)) return true; return false; }

    @Override public void run() {
        Map<String, Map<Integer, Channel>> channels = choose(all, CHANNELS);
        if (channels.isEmpty()) { told.accept("No channel is in more than one of the playlists."); return; }
        Map<String, String> answers = new TreeMap<>();
        for (Map<Integer, Channel> one : channels.values()) for (int a : one.keySet()) for (int b : one.keySet()) if (a < b) answers.putIfAbsent(pair(a, b), "");
        int at = 0;
        for (Map<Integer, Channel> channel : channels.values()) {
            if (stopped) return;
            String name = channel.values().iterator().next().name;
            at++;
            Map<Integer, Feed> feeds = new TreeMap<>();
            Map<Integer, String> wrong = new TreeMap<>();
            List<Thread> work = new ArrayList<>();
            long until = System.currentTimeMillis() + SECONDS * 1000L;
            for (Map.Entry<Integer, Channel> one : channel.entrySet()) {
                Feed feed = new Feed();
                feeds.put(one.getKey(), feed);
                Thread each = new Thread(() -> { String bad = take(one.getValue().url, feed, until); synchronized (wrong) { wrong.put(one.getKey(), bad); } });
                work.add(each);
                each.start();
            }
            for (long left; (left = until - System.currentTimeMillis()) > 0 && !stopped; ) {
                told.accept("Taking " + name + " from each supplier, " + (left + 999) / 1000 + " seconds to go.\nChannel " + at + " of up to " + channels.size() + "." + written(answers));
                try { Thread.sleep(500); } catch (InterruptedException e) { return; }
            }
            try { for (Thread each : work) each.join(15000); } catch (InterruptedException e) { return; }
            if (stopped) return;
            for (int a : feeds.keySet()) for (int b : feeds.keySet()) {
                if (a >= b) continue;
                Feed one = feeds.get(a), two = feeds.get(b);
                int shared = Feed.shared(one, two), most = Math.min(one.marks.size(), two.marks.size());
                Log.i("LiveTV", "compare " + (a + 1) + " and " + (b + 1) + ": " + shared + " shared of " + one.marks.size() + " and " + two.marks.size() + ", " + one.bytes / 1000 + " and " + two.bytes / 1000 + " kB " + wrong);
                String had = answers.get(pair(a, b));
                if (had.startsWith("the SAME")) continue;
                if (shared >= ALIKE) answers.put(pair(a, b), "the SAME feed  (" + name + ")");
                else if (most < 100) { if (had.isEmpty()) answers.put(pair(a, b), "couldn't tell, as playlist " + ((one.marks.size() < two.marks.size() ? a : b) + 1) + " sent no picture"); }
                else answers.put(pair(a, b), "different feeds");
            }
            boolean sure = true;
            for (String one : answers.values()) sure &= one.startsWith("the SAME");
            if (sure) break;
            try { Thread.sleep(2500); } catch (InterruptedException e) { return; }  // for the suppliers to notice that the last ones have gone
        }
        told.accept("Finished." + written(answers) + "\n\nThe same feed means both go down together. Different feeds could still be one source, if a supplier re-makes the picture.");
    }

    private static String pair(int a, int b) { return "Playlists " + (a + 1) + " and " + (b + 1); }

    private static String written(Map<String, String> answers) {
        StringBuilder all = new StringBuilder();
        for (Map.Entry<String, String> one : answers.entrySet()) if (!one.getValue().isEmpty()) all.append(all.length() == 0 ? "\n\n" : "\n").append(one.getKey()).append(":   ").append(one.getValue());
        return all.toString();
    }

    private String take(String link, Feed feed, long until) {
        HttpURLConnection ask = null;
        try {
            ask = Net.open(link, 10000, 8000);
            byte[] some = new byte[65536];
            try (InputStream in = ask.getInputStream()) { for (int n; !stopped && System.currentTimeMillis() < until && (n = in.read(some)) > 0; ) feed.add(some, n); }
            return "";
        } catch (IOException | RuntimeException e) { return e.getClass().getSimpleName(); }
        finally { if (ask != null) ask.disconnect(); }
    }
}
