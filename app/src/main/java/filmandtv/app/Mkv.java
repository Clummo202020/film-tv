package filmandtv.app;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads the subtitles in an MKV file, with the number of lines in each. The same rules as the Kodi add-on. */
final class Mkv {
    private static final int LIMIT = 4 << 20;

    static final class Sub {
        long number, uid, lines;
        long kind, channels = 1, transfer;  // kind 1 is a picture, 2 is sound, 17 is subtitles
        int width, height;
        boolean forced, deaf, described, commentary, text, vision;
        String language = "eng", name = "", codec = "";
        boolean english() { return language.toLowerCase(Locale.UK).startsWith("en"); }
    }

    private interface Each { void take(long id, byte[] data, int from, int to); }

    /** The subtitles in the file, in order. Empty for any other kind of file. */
    static List<Sub> subtitles(File film) {
        List<Sub> found = tracks(film);
        found.removeIf(track -> !track.text);
        return found;
    }

    /** The sound tracks and subtitles in the file. */
    static List<Sub> tracks(File film) {
        List<Sub> found = all(film);
        found.removeIf(track -> track.kind != 2 && track.kind != 0x11);
        return found;
    }

    /** Every track in the file. */
    static List<Sub> all(File film) {
        List<Sub> found = new ArrayList<>();
        if (!film.getName().toLowerCase(Locale.UK).endsWith(".mkv")) return found;
        try {
            Map<Long, byte[]> parts = parts(film, 0x1654AE6BL, 0x1254C367L);
            byte[] tracks = parts.get(0x1654AE6BL), tags = parts.get(0x1254C367L);
            if (tracks == null) return found;
            Map<Long, Long> lines = tags == null ? new HashMap<>() : lines(tags);
            children(tracks, 0, tracks.length, (id, data, from, to) -> {
                if (id != 0xAE) return;
                Sub sub = new Sub();
                children(data, from, to, (field, d, a, b) -> {
                    if (field == 0x83) sub.kind = whole(d, a, b);
                    if (field == 0xE0) children(d, a, b, (part, e, q, r) -> {
                        if (part == 0xB0) sub.width = (int) whole(e, q, r);
                        if (part == 0xBA) sub.height = (int) whole(e, q, r);
                        if (part == 0x55B0) children(e, q, r, (colour, f, x, y) -> { if (colour == 0x55BA) sub.transfer = whole(f, x, y); });
                    });
                    if (field == 0xE1) children(d, a, b, (part, e, q, r) -> { if (part == 0x9F) sub.channels = whole(e, q, r); });
                    if (field == 0x41E4) children(d, a, b, (part, e, q, r) -> { if (part == 0x41E7) sub.vision |= whole(e, q, r) == 0x64766343L || whole(e, q, r) == 0x64767643L; });  // dvcC, dvvC
                    if (field == 0xD7) sub.number = whole(d, a, b);
                    if (field == 0x73C5) sub.uid = whole(d, a, b);
                    if (field == 0x55AA) sub.forced = whole(d, a, b) != 0;
                    if (field == 0x55AB) sub.deaf = whole(d, a, b) != 0;
                    if (field == 0x55AC) sub.described = whole(d, a, b) != 0;
                    if (field == 0x55AF) sub.commentary = whole(d, a, b) != 0;
                    if (field == 0x86) sub.codec = text(d, a, b);
                    if (field == 0x536E) sub.name = text(d, a, b);
                    if (field == 0x22B59C) sub.language = text(d, a, b);
                });
                sub.text = sub.kind == 0x11;
                Long count = lines.get(sub.uid);
                sub.lines = count == null ? 0 : sub.codec.contains("PGS") ? count / 2 : count;  // pictures count when they come and when they go
                found.add(sub);
            });
        } catch (IOException | RuntimeException e) {  // damaged, or not MKV after all
            return found;
        }
        return found;
    }

    /** Whether each is for the foreign parts only. Full ones have about ten lines a minute. */
    static boolean[] partial(List<Sub> subs, double minutes) {
        long longest = 0;
        for (Sub sub : subs) longest = Math.max(longest, sub.lines);
        boolean allShort = longest < (minutes > 0 ? minutes * 3 : 150);
        boolean[] found = new boolean[subs.size()];
        for (int n = 0; n < found.length; n++) {
            Sub sub = subs.get(n);
            found[n] = sub.forced || Subs.named(sub.name, Subs.FORCED) || (allShort ? sub.lines > 0 : sub.lines > 0 && sub.lines < longest * 0.35);
        }
        return found;
    }

    /** The file's chapters, in order. */
    static List<Skips.Mark> chapters(File film) {
        List<Skips.Mark> found = new ArrayList<>();
        if (!film.getName().toLowerCase(Locale.UK).endsWith(".mkv")) return found;
        try {
            byte[] all = parts(film, 0x1043A770L).get(0x1043A770L);
            if (all == null) return found;
            children(all, 0, all.length, (id, data, from, to) -> {
                if (id != 0x45B9 || !found.isEmpty()) return;  // further editions are other ways to play the same file
                children(data, from, to, (atom, d, a, b) -> {
                    if (atom != 0xB6) return;
                    double[] start = {-1};
                    String[] name = {""};
                    children(d, a, b, (field, e, q, r) -> {
                        if (field == 0x91) start[0] = whole(e, q, r) / 1e9;
                        if (field == 0x80) children(e, q, r, (part, f, x, y) -> { if (part == 0x85) name[0] = text(f, x, y); });
                    });
                    if (start[0] >= 0) found.add(new Skips.Mark(start[0], name[0]));
                });
            });
        } catch (IOException | RuntimeException e) { found.clear(); }
        found.sort(java.util.Comparator.comparingDouble(mark -> mark.start));
        return found;
    }

    /** Reads what the player will want first, so that the drive has it at hand: the start, the index, and where it will go on from. */
    static void warm(File film, double place) {
        long size = film.length();
        try (RandomAccessFile file = new RandomAccessFile(film, "r")) {
            byte[] some = new byte[1 << 20];
            long[] head = new long[3];
            read(file, some, 0, 4);
            if (film.getName().toLowerCase(Locale.UK).endsWith(".mkv")) {
                element(file, 0, head);
                element(file, head[2] + head[1], head);
                long base = head[2], at = base;
                for (int n = 0; n < 12 && at < size - 16; n++) {
                    element(file, at, head);
                    if (head[0] == 0x1F43B675L || head[1] < 0) break;
                    if (head[0] == 0x114D9B74L && head[1] <= LIMIT) {
                        Long index = places(bytes(file, head), base).get(0x1C53BB6BL);
                        if (index != null && index > 0 && index < size - 16) { element(file, index, head); read(file, some, index, (int) Math.min(16, head[1] / some.length + 1)); }
                        break;
                    }
                    at = head[2] + head[1];
                }
            }
            if (place > 0) read(file, some, (long) (size * Math.min(0.99, place)), 8);
        } catch (IOException | RuntimeException e) { /* the player will read it in its own time */ }
    }

    private static void read(RandomAccessFile file, byte[] into, long at, int times) throws IOException {
        file.seek(at);
        for (int n = 0; n < times && file.read(into) > 0; n++) { /* only to have it in memory */ }
    }

    /** Some of the parts that come before the film itself, or that the file says are elsewhere. */
    private static Map<Long, byte[]> parts(File film, long... wanted) throws IOException {
        Map<Long, byte[]> found = new HashMap<>();
        try (RandomAccessFile file = new RandomAccessFile(film, "r")) {
            long[] head = new long[3];
            element(file, 0, head);
            if (head[0] != 0x1A45DFA3L) return found;
            element(file, head[2] + head[1], head);
            if (head[0] != 0x18538067L) return found;
            long base = head[2], at = base, end = file.length();
            Map<Long, Long> places = new HashMap<>();
            for (int n = 0; n < 40 && at < end - 16; n++) {
                element(file, at, head);
                if (head[0] == 0x1F43B675L || head[1] < 0) break;
                if (head[1] <= LIMIT) {
                    for (long id : wanted) if (head[0] == id) found.put(id, bytes(file, head));
                    if (head[0] == 0x114D9B74L) places.putAll(places(bytes(file, head), base));
                }
                at = head[2] + head[1];
            }
            for (long id : wanted) {
                Long there = places.get(id);
                if (found.containsKey(id) || there == null || there <= base || there >= end - 16) continue;  // often at the end of the file
                element(file, there, head);
                if (head[0] == id && head[1] <= LIMIT && head[1] >= 0) found.put(id, bytes(file, head));
            }
        }
        return found;
    }

    private static Map<Long, Long> places(byte[] seeks, long base) {
        Map<Long, Long> places = new HashMap<>();
        children(seeks, 0, seeks.length, (id, data, from, to) -> {
            long[] pair = {0, 0};
            if (id == 0x4DBB) children(data, from, to, (field, d, a, b) -> {
                if (field == 0x53AB) pair[0] = whole(d, a, b);
                if (field == 0x53AC) pair[1] = whole(d, a, b);
            });
            places.put(pair[0], base + pair[1]);
        });
        return places;
    }

    private static Map<Long, Long> lines(byte[] tags) {
        Map<Long, Long> lines = new HashMap<>();
        children(tags, 0, tags.length, (id, data, from, to) -> {
            if (id != 0x7373) return;
            List<Long> uids = new ArrayList<>();
            long[] count = {-1};
            children(data, from, to, (field, d, a, b) -> {
                if (field == 0x63C0) children(d, a, b, (part, e, p, q) -> { if (part == 0x63C5) uids.add(whole(e, p, q)); });
                if (field == 0x67C8) {
                    String[] pair = {"", ""};
                    children(d, a, b, (part, e, p, q) -> { if (part == 0x45A3) pair[0] = text(e, p, q); if (part == 0x4487) pair[1] = text(e, p, q); });
                    if (pair[0].startsWith("NUMBER_OF_FRAMES") && pair[1].matches("\\d{1,9}")) count[0] = Long.parseLong(pair[1]);
                }
            });
            if (count[0] >= 0) for (long uid : uids) lines.put(uid, count[0]);
        });
        return lines;
    }

    /** Fills head with the id of the element at a position, its size (-1 if open) and where its contents start. */
    private static void element(RandomAccessFile file, long at, long[] head) throws IOException {
        byte[] start = new byte[12];
        file.seek(at);
        file.readFully(start);
        int[] p = {0};
        head[0] = number(start, p, false);
        head[1] = number(start, p, true);
        head[2] = at + p[0];
    }

    private static byte[] bytes(RandomAccessFile file, long[] head) throws IOException {
        byte[] data = new byte[(int) head[1]];
        file.seek(head[2]);
        file.readFully(data);
        return data;
    }

    private static void children(byte[] data, int from, int to, Each each) {
        int[] at = {from};
        while (at[0] < to) {
            long id = number(data, at, false), size = number(data, at, true);
            if (size < 0 || at[0] + size > to) return;
            each.take(id, data, at[0], (int) (at[0] + size));
            at[0] += size;
        }
    }

    private static long number(byte[] data, int[] at, boolean size) {
        int first = data[at[0]++] & 0xFF, more = Integer.numberOfLeadingZeros(first) - 24;
        if (more > 7) throw new IllegalArgumentException("not Matroska");
        long value = size ? first & (0x7F >> more) : first;
        boolean open = size && value == 0x7F >> more;
        for (int n = 0; n < more; n++) { int b = data[at[0]++] & 0xFF; open &= b == 0xFF; value = value << 8 | b; }
        return open ? -1 : value;
    }

    private static long whole(byte[] data, int from, int to) { long value = 0; for (int n = from; n < to; n++) value = value << 8 | data[n] & 0xFF; return value; }

    private static String text(byte[] data, int from, int to) { return new String(data, from, to - from, StandardCharsets.UTF_8).replace("\0", "").trim(); }

    private Mkv() {}
}
