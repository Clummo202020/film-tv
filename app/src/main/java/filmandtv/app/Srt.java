package filmandtv.app;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a subtitle file. */
final class Srt {
    private static final Pattern TIME = Pattern.compile("^\\s*(?:(\\d+):)?(\\d+):(\\d+)(?:[,.:](\\d{1,3}))?\\s*-->\\s*(?:(\\d+):)?(\\d+):(\\d+)(?:[,.:](\\d{1,3}))?.*$");

    static final class Line {
        long from, to;  // milliseconds
        String text;  // with <i>, <b> and <u> kept
        boolean top;
    }

    /** The text, whatever it was saved in. */
    static String text(byte[] data) {
        for (Charset kind : new Charset[] {StandardCharsets.UTF_8, Charset.forName("windows-1252")}) {
            try {
                String text = kind.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
                return text.startsWith("\uFEFF") ? text.substring(1) : text;
            } catch (CharacterCodingException e) { /* not in that */ }
        }
        return new String(data, StandardCharsets.ISO_8859_1);
    }

    private static long time(Matcher in, int at) {
        long part = 0;
        for (int n = 0; n < 3; n++) part = part * 60 + (in.group(at + n) == null ? 0 : Long.parseLong(in.group(at + n)));
        String rest = in.group(at + 3) == null ? "" : in.group(at + 3);
        return part * 1000 + (rest.isEmpty() ? 0 : Long.parseLong((rest + "00").substring(0, 3)));
    }

    static List<Line> read(String text) {
        List<Line> found = new ArrayList<>();
        String[] all = text.split("\\r\\n|\\r|\\n", -1);
        Line now = null;
        List<String> said = new ArrayList<>();
        for (int n = 0; n <= all.length; n++) {
            Matcher time = n < all.length ? TIME.matcher(all[n]) : null;
            boolean starts = time != null && time.matches();
            if (starts || n == all.length) {
                if (now != null) {
                    if (starts && !said.isEmpty() && said.get(said.size() - 1).trim().matches("\\d+")) said.remove(said.size() - 1);  // the number of the next one
                    String words = String.join("\n", said).trim();
                    now.top = words.contains("{\\an8}") || words.contains("{\\a6}");
                    now.text = words.replaceAll("\\{\\\\[^}]*\\}", "").replaceAll("(?i)</?(?!/?[ibu]>)[a-z][^>]*>", "").replaceAll("\n\\s*\n+", "\n").trim();
                    if (!now.text.isEmpty() && now.to > now.from) found.add(now);
                }
                said.clear();
                if (!starts) break;
                now = new Line();
                now.from = time(time, 1);
                now.to = time(time, 5);
            } else if (now != null) said.add(all[n]);
        }
        found.sort(Comparator.comparingLong(line -> line.from));
        return found;
    }

    /** What is said at a moment. */
    static List<Line> at(List<Line> lines, long time) {
        List<Line> found = new ArrayList<>();
        int low = 0, high = lines.size();
        while (low < high) { int middle = (low + high) / 2; if (lines.get(middle).from <= time) low = middle + 1; else high = middle; }
        for (int n = Math.max(0, low - 6); n < low; n++) if (lines.get(n).to > time) found.add(lines.get(n));
        return found;
    }

    private Srt() {}
}
