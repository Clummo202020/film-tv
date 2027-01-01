package filmandtv.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Short names for a film's picture and sound, as on the front of a box. */
final class Badges {
    private static final int LOOK = 16 << 20, PART = 1 << 20, KEEP = 96;

    /** What only the film itself shows. The file's own description does not mention these. */
    static final class Seen { int atmos, master, object, dynamic, joint, vision; }

    /** Looks through the first 16 MB of a file. Slow: not for the main thread. */
    static Seen look(File film) {
        Seen seen = new Seen();
        byte[] data = new byte[PART + 128];
        try (InputStream in = new FileInputStream(film)) {
            int held = 0;
            for (int done = 0; done < LOOK; ) {
                int n = in.read(data, held, data.length - held);
                if (n <= 0) break;
                done += n;
                held += n;
                int keep = Math.min(KEEP, held);
                count(data, held - keep, held, seen);
                System.arraycopy(data, held - keep, data, 0, keep);
                held = keep;
            }
        } catch (IOException e) { android.util.Log.i("FilmTV", "badges: " + e); }
        return seen;
    }

    /** Counts the marks that start before an end. */
    static void count(byte[] d, int end, int length, Seen seen) {
        for (int n = 0; n < end; n++) {
            switch (d[n]) {
                case (byte) 0xF8:  // the start of TrueHD. Atmos is in a fourth part
                    if (n + 18 <= length && d[n + 1] == 0x72 && d[n + 2] == 0x6F && d[n + 3] == (byte) 0xBA && d[n + 8] == (byte) 0xB7 && d[n + 9] == 0x52
                            && (d[n + 16] & 0xF0) == 0x40 && (d[n + 17] & 0x80) != 0) seen.atmos++;
                    break;
                case 0x41: if (is(d, n, length, 0xA2, 0x95, 0x47)) seen.master++; break;  // DTS-HD Master Audio
                case 0x02: if (is(d, n, length, 0x00, 0x08, 0x50)) seen.object++; break;  // DTS:X
                case (byte) 0xB5: if (is(d, n, length, 0x00, 0x3C, 0x00, 0x01, 0x04)) seen.dynamic++; break;  // HDR10+
                case 0x7C: if (is(d, n, length, 0x01, 0x19, 0x08, 0x09)) seen.vision++; break;  // Dolby Vision
                case 0x0B: if (n + 1 < length && d[n + 1] == 0x77 && joint(d, n, Math.min(length, n + 80))) seen.joint++; break;  // the start of DD or DD+
                default:
            }
        }
    }

    /** Whether the DD+ that starts here carries Atmos. */
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private static boolean joint(byte[] d, int from, int to) {
        if (to - from < 16 || (d[from + 5] & 0xFF) >> 3 <= 10 || (d[from + 5] & 0xFF) >> 3 > 16) return false;
        try {
            androidx.media3.common.util.ParsableBitArray bits = new androidx.media3.common.util.ParsableBitArray(java.util.Arrays.copyOfRange(d, from, to));
            return "audio/eac3-joc".equals(androidx.media3.extractor.Ac3Util.parseAc3SyncframeInfo(bits).mimeType);
        } catch (RuntimeException e) { return false; }
    }

    private static boolean is(byte[] d, int at, int length, int... next) {
        if (at + next.length >= length) return false;
        for (int n = 0; n < next.length; n++) if ((d[at + 1 + n] & 0xFF) != next[n]) return false;
        return true;
    }

    /** Transfer is "pq", "hlg" or "". */
    static List<String> picture(int width, int height, boolean vision, String transfer, Seen seen) { return picture(width, height, vision, transfer, seen, false); }

    /** Recordings are HD or SD, as television sends half of the lines at a time. */
    static List<String> picture(int width, int height, boolean vision, String transfer, Seen seen, boolean recorded) {
        if (recorded && width > 0 && width <= 2600 && height <= 1600) return new ArrayList<>(java.util.Collections.singletonList(height > 600 ? "HD" : "SD"));
        vision |= seen != null && seen.vision > 2;
        List<String> found = new ArrayList<>();
        if (width > 0) found.add(width > 2600 || height > 1600 ? "2160p" : width > 1400 || height > 800 ? "1080p" : width > 1100 || height > 600 ? "720p" : height > 500 ? "576p" : "480p");
        if (vision) found.add("Dolby Vision");
        if (seen != null && seen.dynamic > 0 && (vision || transfer.equals("pq"))) found.add("HDR10+");
        else if (!vision && transfer.equals("pq")) found.add("HDR10");
        else if (!vision && transfer.equals("hlg")) found.add("HLG");
        return found;
    }

    /** Alone is whether there is only one track of this kind, so that what was seen must be about this one. */
    static List<String> sound(String mime, int channels, boolean alone, Seen seen) {
        List<String> found = new ArrayList<>();
        String kind = mime == null ? "" : mime.toLowerCase(Locale.ROOT).replaceFirst("^audio/(x-|vnd\\.)?", ""), name;
        boolean known = alone && seen != null;
        if (kind.startsWith("eac3")) name = "DD+";
        else if (kind.equals("ac3")) name = "DD";
        else if (kind.equals("true-hd")) name = "TrueHD";
        else if (kind.startsWith("dts")) name = known && seen.object > 2 || kind.contains("uhd") || kind.contains("x") ? "DTS:X" : known && seen.master > 2 ? "DTS-HD MA" : kind.contains("hd") ? "DTS-HD" : "DTS";
        else if (kind.startsWith("mp4a") || kind.startsWith("aac")) name = "AAC";
        else if (kind.startsWith("mpeg")) name = kind.equals("mpeg") ? "MP3" : "MPEG";
        else if (kind.equals("raw")) name = "PCM";
        else name = kind.toUpperCase(Locale.ROOT);
        if (kind.contains("joc") || kind.startsWith("eac3") && known && seen.joint > 2 || kind.equals("true-hd") && known && seen.atmos > 0) found.add("Dolby Atmos");
        if (!name.isEmpty()) found.add(name + (channels == 0 ? "" : channels == 8 ? " 7.1" : channels == 7 ? " 6.1" : channels == 6 ? " 5.1" : " " + channels + ".0"));
        return found;
    }

    private Badges() {}
}
