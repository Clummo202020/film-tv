package filmandtv.soundtest;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Chooses the sound track: English if there is one, and never audio description or a commentary by itself. */
@OptIn(markerClass = UnstableApi.class)
final class Voices {
    private static final Pattern DESCRIBED = Pattern.compile("audio.?descri|descriptive|described|visually|narrat|\\bad\\b|\\bdvs\\b");
    private static final Pattern COMMENTARY = Pattern.compile("comment|director.?s track|isolated|music only|score only");

    /** What makes a track one to leave out, or an empty string. */
    static String unwanted(Format format, List<Mkv.Sub> inFile) {
        String name = format.label == null ? "" : format.label.toLowerCase(Locale.UK), language = format.language == null ? "" : format.language;
        boolean described = (format.roleFlags & C.ROLE_FLAG_DESCRIBES_VIDEO) != 0 || DESCRIBED.matcher(name).find() || language.equals("nar") || language.equals("qad");
        boolean commentary = (format.roleFlags & C.ROLE_FLAG_COMMENTARY) != 0 || COMMENTARY.matcher(name).find();
        String number = format.id == null ? "" : format.id.replaceAll(".*:", "");
        for (Mkv.Sub track : inFile) if (number.equals(String.valueOf(track.number))) { described |= track.described; commentary |= track.commentary; }
        return described ? "audio description" : commentary ? "commentary" : "";
    }

    /** Selects the best track. Returns {its language, what to say about it}. */
    static String[] choose(ExoPlayer player, Tracks tracks, List<Mkv.Sub> inFile) {
        Tracks.Group best = null;
        int bestRank = 99, n = 0, bestNumber = 0;
        StringBuilder all = new StringBuilder();
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            n++;
            Format format = group.getTrackFormat(0);
            String language = format.language == null ? "und" : format.language, not = unwanted(format, inFile);
            all.append(n > 1 ? ",  " : "").append(n).append(" ").append(language).append(format.label == null ? "" : " \"" + format.label + "\"").append(not.isEmpty() ? "" : " (" + not + ")");
            if (!group.isTrackSupported(0)) continue;
            int rank = (not.isEmpty() ? 0 : 20) + (language.startsWith("en") ? 0 : language.equals("und") ? 4 : 8) + ((format.selectionFlags & C.SELECTION_FLAG_DEFAULT) != 0 ? 0 : 1);
            if (rank < bestRank) { best = group; bestRank = rank; bestNumber = n; }
        }
        if (best == null) return new String[] {"", "none that can play"};
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon()
                .setOverrideForType(new TrackSelectionOverride(best.getMediaTrackGroup(), 0)).build());
        String language = best.getTrackFormat(0).language;
        return new String[] {language == null ? "" : language, n == 1 ? "only one" : all + ".   Chose " + bestNumber};
    }

    private Voices() {}
}
