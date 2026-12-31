package filmandtv.soundtest;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Chooses the subtitles: forced ones by themselves, and full ones for a moment when some words were missed. */
@OptIn(markerClass = UnstableApi.class)
final class Subs {
    static final String[] FORCED = {"forced", "foreign", "non-english", "non english", "parts only"};
    private static final String[] NOT_FULL = {"sign", "song", "commentary"};
    private static final long BACK = 15000, AFTER = 4000;

    private static final class Track {
        Tracks.Group group;
        String language, name, kind;
        boolean partial, deaf;
        long lines;
        boolean english() { return language.startsWith("en"); }
        boolean unknown() { return language.isEmpty() || language.equals("und"); }
        String text() {
            return (language.isEmpty() ? "no language" : new Locale(language).getDisplayLanguage(Locale.UK)) + (partial ? ", FORCED" : deaf ? ", for the hard of hearing" : "")
                    + (name.isEmpty() ? "" : ", \"" + name + "\"") + ", " + kind + (lines > 0 ? ", " + lines + " lines" : "");
        }
    }

    private final ExoPlayer player;
    private final List<Mkv.Sub> inFile;
    private final List<Track> tracks = new ArrayList<>();
    private int shown = -1, before = -1;
    private String mode = "", why = "";
    private long until;

    Subs(ExoPlayer player, List<Mkv.Sub> inFile) { this.player = player; this.inFile = inFile; show(-1); }

    static boolean named(String name, String[] words) {
        for (String word : words) if (name.toLowerCase(Locale.UK).contains(word)) return true;
        return false;
    }

    /** Called once the tracks are known. */
    void begin(Tracks found) {
        boolean[] partial = Mkv.partial(inFile, player.getDuration() == C.TIME_UNSET ? 0 : player.getDuration() / 60000.0);
        String speech = "";
        for (Tracks.Group group : found.getGroups()) {
            if (group.getType() == C.TRACK_TYPE_AUDIO && group.isSelected() && group.getTrackFormat(0).language != null) speech = group.getTrackFormat(0).language;
            if (group.getType() != C.TRACK_TYPE_TEXT) continue;
            Format format = group.getTrackFormat(0);
            Track track = new Track();
            track.group = group;
            track.language = format.language == null ? "" : format.language;
            track.name = format.label == null ? "" : format.label;
            track.partial = (format.selectionFlags & C.SELECTION_FLAG_FORCED) != 0 || named(track.name, FORCED);
            track.deaf = named(track.name, new String[] {"sdh", "hearing"}) || (format.roleFlags & C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND) != 0;
            String kind = format.codecs != null ? format.codecs : String.valueOf(format.sampleMimeType);
            track.kind = kind.contains("pgs") ? "PGS pictures" : kind.contains("vobsub") ? "DVD pictures" : kind.contains("dvb") ? "TV pictures" : kind.contains("ssa") ? "ASS" : kind.contains("subrip") ? "SRT" : kind.replaceAll(".*/", "");
            String number = format.id == null ? "" : format.id.replaceAll(".*:", "");
            for (int n = 0; n < inFile.size(); n++) {
                if (!number.equals(String.valueOf(inFile.get(n).number))) continue;
                track.partial = partial[n];
                track.deaf |= inFile.get(n).deaf;
                track.lines = inFile.get(n).lines;
            }
            tracks.add(track);
        }
        boolean foreign = !speech.isEmpty() && !speech.startsWith("en") && !speech.equals("und");
        int pick = foreign ? full() : forced();
        why = pick < 0 ? (foreign ? "no English ones for this foreign film" : "off, as there are no forced ones") : foreign ? "on by itself, as the film isn't in English" : "on by itself, for the foreign parts";
        show(pick);
    }

    private int forced() {
        for (int n = 0; n < tracks.size(); n++) if (tracks.get(n).partial && (tracks.get(n).english() || tracks.get(n).unknown())) return n;
        return -1;
    }

    private int full() {
        int best = -1, bestRank = 9;
        for (int n = 0; n < tracks.size(); n++) {
            Track track = tracks.get(n);
            if (track.partial || named(track.name, NOT_FULL) || !(track.english() || track.unknown())) continue;
            int rank = (track.english() ? 0 : 2) + (track.deaf ? 1 : 0);
            if (rank < bestRank) { best = n; bestRank = rank; }
        }
        return best;
    }

    private void show(int n) {
        shown = n;
        androidx.media3.common.TrackSelectionParameters.Builder wanted = player.getTrackSelectionParameters().buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, n < 0);
        if (n >= 0) wanted.setOverrideForType(new TrackSelectionOverride(tracks.get(n).group.getMediaTrackGroup(), 0));
        player.setTrackSelectionParameters(wanted.build());
    }

    /** The Rewind button. Returns something to say, or an empty string. */
    String missedWords() {
        if (mode.equals("short")) { mode = "on"; why = "staying on"; return "Subtitles staying on. Press again to turn them off"; }
        if (mode.equals("on")) { restore(); return "Subtitles off"; }
        long now = player.getCurrentPosition();
        int track = full();
        if (track >= 0 && track != shown) { mode = "short"; before = shown; until = now + AFTER; why = "on for a moment"; show(track); }
        player.seekTo(Math.max(0, now - BACK));
        return track < 0 ? "No full English subtitles in this file" : "";
    }

    /** The next subtitles in the file, and off after the last. */
    void next() {
        mode = "";
        show(shown + 1 < tracks.size() ? shown + 1 : -1);
        why = shown < 0 ? "turned off" : "chosen";
    }

    void tick() { if (mode.equals("short") && player.getCurrentPosition() >= until) restore(); }

    private void restore() { mode = ""; why = "back as they were"; show(before); }

    String report() {
        StringBuilder text = new StringBuilder("\n\nSUBTITLES:   ").append(shown < 0 ? "none showing" : "showing number " + (shown + 1)).append(why.isEmpty() ? "" : "   (" + why + ")");
        int n = 0;
        for (Track track : tracks) {
            if (++n > 8) { text.append("\n     ...and ").append(tracks.size() - 8).append(" more"); break; }
            text.append(n == shown + 1 ? "\n>>  " : "\n     ").append(n).append(".  ").append(track.text());
        }
        return tracks.isEmpty() ? "\n\nSUBTITLES:   none in this file" : text.toString();
    }
}
