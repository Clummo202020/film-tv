package filmandtv.live;

import java.util.ArrayList;
import java.util.List;

/** What the picture and the sound are, in a few short labels: "1080p", "50fps", "DD+ 5.1". */
final class Labels {
    static List<String> of(int width, int height, float rate, String range, String sound, int channels) {
        List<String> all = new ArrayList<>();
        if (height > 0) {
            int lines = width > 2600 || height > 1500 ? 2160 : width > 1300 || height > 800 ? 1080 : width > 1000 || height > 600 ? 720 : height;
            all.add(lines + "p");
        }
        if (!range.isEmpty()) all.add(range);
        int usual = 0;
        for (int each : new int[] {24, 25, 30, 50, 60}) if (Math.abs(rate - each) < each * 0.06 && (usual == 0 || Math.abs(rate - each) < Math.abs(rate - usual))) usual = each;
        if (usual > 0) all.add(usual + "fps");
        String heard = sound(sound, channels);
        if (!heard.isEmpty()) all.add(heard);
        return all;
    }

    private static String sound(String kind, int channels) {
        String wide = channels == 1 ? "1.0" : channels == 2 ? "2.0" : channels == 6 ? "5.1" : channels == 8 ? "7.1" : "";
        if (kind.endsWith("eac3-joc")) return "Dolby Atmos";
        if (kind.endsWith("/eac3")) return ("DD+ " + wide).trim();
        if (kind.endsWith("/ac3") || kind.endsWith("/ac4")) return ("DD " + wide).trim();
        if (kind.contains("dts")) return ("DTS " + wide).trim();
        return channels == 1 ? "Mono" : channels == 2 ? "Stereo" : wide;
    }

    static String language(String code, boolean described) {
        if (described || "nar".equals(code)) return "Audio description";
        if (code == null || code.isEmpty() || code.startsWith("und") || code.startsWith("q") || code.startsWith("mis") || code.startsWith("mul") || code.startsWith("zxx")) return "";
        String name = java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH);
        return name.equals(code) ? "" : name;
    }
}
