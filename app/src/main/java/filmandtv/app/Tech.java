package filmandtv.app;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONException;
import org.json.JSONObject;

/** The best picture and sound in each file, in a few words, for the home screen. Each file is read once. */
final class Tech {
    private static final Map<String, String> known = new ConcurrentHashMap<>();
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static volatile boolean loaded, wanted;
    private static final List<String> SOUNDS = Arrays.asList("DD", "DTS", "DD+", "PCM", "FLAC", "DTS-HD", "DTS-HD MA", "TrueHD", "DTS:X", "Dolby Atmos");  // from good to best

    /** Such as "2160p  Dolby Vision  Dolby Atmos", or "" until the file has been read. */
    static String of(String path) { return known.getOrDefault(path, ""); }

    private static File file(Context context) { return new File(context.getFilesDir(), "tech.json"); }

    /** Slow: not for the main thread. */
    static synchronized void load(Context context) {
        if (loaded) return;
        loaded = true;
        try {
            if (!file(context).exists()) return;
            JSONObject held = new JSONObject(new String(Library.read(file(context)), StandardCharsets.UTF_8));
            for (java.util.Iterator<String> i = held.keys(); i.hasNext(); ) { String path = i.next(); known.put(path, held.optString(path)); }
        } catch (IOException | JSONException e) { Log.i("FilmTV", "tech: " + e); }
    }

    static void stop() { wanted = false; }

    /** Reads the files that have not been read yet, those first on the home screen first, until stop. Then is run now and again when there is more to show. */
    static void start(Context context, List<String> paths, java.util.function.Predicate<String> recorded, Runnable then) {
        wanted = true;
        if (!busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            Thread.currentThread().setPriority(Thread.MIN_PRIORITY);
            int read = 0;
            long began = System.currentTimeMillis(), told = began;
            boolean fresh = false;
            try {
                for (String path : paths) {
                    if (!wanted) break;
                    if (known.containsKey(path) || !new File(path).canRead()) continue;
                    known.put(path, read(new File(path), recorded.test(path)));
                    read++;
                    fresh = true;
                    if (System.currentTimeMillis() - told < 15000) continue;
                    told = System.currentTimeMillis();
                    fresh = false;
                    save(context, paths);
                    then.run();
                }
                if (fresh) { save(context, paths); then.run(); }
            } finally { busy.set(false); }
            if (read > 0) Log.i("FilmTV", "tech: read " + read + " files in " + (System.currentTimeMillis() - began) + " ms");
        }).start();
    }

    private static void save(Context context, List<String> paths) {
        try {
            JSONObject all = new JSONObject();
            for (String path : paths) if (known.containsKey(path)) all.put(path, known.get(path));
            Library.write(file(context), all);
        } catch (IOException | JSONException e) { Log.i("FilmTV", "tech: " + e); }
    }

    static String read(File film, boolean recorded) {
        try {
            List<Mkv.Sub> tracks = Mkv.all(film);
            return tracks.isEmpty() ? other(film, recorded) : words(tracks, needed(tracks) ? Badges.look(film) : null, recorded);
        } catch (IOException | RuntimeException e) { Log.i("FilmTV", "tech: " + film.getName() + " " + e); return ""; }
    }

    private static boolean needed(List<Mkv.Sub> tracks) {
        for (Mkv.Sub track : tracks) if (track.codec.matches("V_MPEGH.*|A_TRUEHD|A_EAC3|A_DTS.*")) return true;
        return false;
    }

    private static String mime(String codec) {
        String[][] all = {{"A_TRUEHD", "audio/true-hd"}, {"A_EAC3", "audio/eac3"}, {"A_AC3", "audio/ac3"}, {"A_DTS", "audio/vnd.dts"}, {"A_AAC", "audio/mp4a-latm"}, {"A_PCM", "audio/raw"}, {"A_MPEG", "audio/mpeg"}, {"A_FLAC", "audio/flac"}, {"A_OPUS", "audio/opus"}, {"A_VORBIS", "audio/vorbis"}};
        for (String[] one : all) if (codec.startsWith(one[0])) return one[1];
        return "";
    }

    /** The picture, and the best of the sound tracks. English ones, if there are any. */
    static String words(List<Mkv.Sub> tracks, Badges.Seen seen, boolean recorded) {
        List<String> picture = new ArrayList<>();
        boolean english = false;
        for (Mkv.Sub track : tracks) english |= track.kind == 2 && track.english() && !track.commentary && !track.described;
        String best = "";
        for (Mkv.Sub track : tracks) {
            if (track.kind == 1 && picture.isEmpty()) picture = Badges.picture(track.width, track.height, track.vision, track.transfer == 16 ? "pq" : track.transfer == 18 ? "hlg" : "", seen, recorded);
            if (track.kind != 2 || track.commentary || track.described || english && !track.english()) continue;
            best = better(best, Badges.sound(mime(track.codec), (int) track.channels, true, seen));
        }
        return join(picture, best);
    }

    private static int rank(String sound) { return SOUNDS.indexOf(sound.replaceFirst(" \\d\\.\\d$", "")) * 20 + (sound.matches(".*\\d\\.\\d$") ? sound.charAt(sound.length() - 3) - '0' : 0); }

    private static String better(String best, List<String> sound) {
        String one = sound.isEmpty() ? "" : sound.get(0);  // Atmos comes before what carries it
        return one.isEmpty() || !best.isEmpty() && rank(best) >= rank(one) ? best : one;
    }

    private static String join(List<String> picture, String sound) {
        List<String> all = new ArrayList<>(picture.subList(0, Math.min(2, picture.size())));  // one kind of picture is enough
        if (!sound.isEmpty()) all.add(sound);
        return String.join("  ", all);
    }

    /** For files that are not MKV, going by what Android makes of them. */
    private static String other(File film, boolean recorded) throws IOException {
        MediaExtractor in = new MediaExtractor();
        try {
            in.setDataSource(film.getPath());
            List<String> picture = new ArrayList<>();
            String best = "";
            Badges.Seen seen = null;
            for (int n = 0; n < in.getTrackCount(); n++) {
                MediaFormat format = in.getTrackFormat(n);
                String mime = String.valueOf(format.getString(MediaFormat.KEY_MIME)).toLowerCase(Locale.ROOT);
                if (seen == null && mime.matches("video/(hevc|dolby-vision)|audio/eac3.*")) seen = Badges.look(film);
                if (mime.startsWith("video/") && picture.isEmpty()) {
                    int transfer = format.containsKey(MediaFormat.KEY_COLOR_TRANSFER) ? format.getInteger(MediaFormat.KEY_COLOR_TRANSFER) : 0;
                    picture = Badges.picture(number(format, MediaFormat.KEY_WIDTH), number(format, MediaFormat.KEY_HEIGHT), mime.contains("dolby-vision"), transfer == MediaFormat.COLOR_TRANSFER_ST2084 ? "pq" : transfer == MediaFormat.COLOR_TRANSFER_HLG ? "hlg" : "", seen, recorded);
                }
                if (mime.startsWith("audio/")) best = better(best, Badges.sound(mime, number(format, MediaFormat.KEY_CHANNEL_COUNT), true, seen));
            }
            return join(picture, best);
        } finally { in.release(); }
    }

    private static int number(MediaFormat format, String name) { return format.containsKey(name) ? format.getInteger(name) : 0; }

    private Tech() {}
}
