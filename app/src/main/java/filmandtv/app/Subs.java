package filmandtv.app;

import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import java.io.File;
import java.io.IOException;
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
        Tracks.Group group;  // null for a file beside the video
        List<Srt.Line> said;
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
    private final List<Mkv.Sub> inFile = new ArrayList<>();
    private final List<Track> tracks = new ArrayList<>();
    private int shown = -1, before = -1;
    private String mode = "", why = "";
    private long until;

    /** Files are the subtitle files beside the video. */
    Subs(ExoPlayer player, List<Mkv.Sub> inFile, List<File> files) {
        this.player = player;
        for (File file : files) { Track track = read(file); if (track != null) beside.add(track); }
        begin(inFile);
    }

    private static Track read(File file) {
        try {
            Track track = new Track();
            String name = file.getName().toLowerCase(Locale.UK).replaceFirst("\\.srt$", "");
            track.said = Srt.read(Srt.text(Library.read(file)));
            track.partial = name.matches(".*[. _-](forced|foreign)([. _-].*)?");
            track.deaf = name.matches(".*[. _-](sdh|cc|hi)([. _-].*)?");
            java.util.regex.Matcher in = java.util.regex.Pattern.compile("[. _-](en|eng|english|[a-z]{2})(?:[. _-](?:forced|foreign|sdh|cc|hi))*$").matcher(name);
            track.language = !in.find() ? "" : in.group(1).startsWith("en") ? "en" : in.group(1);
            track.name = "";
            track.kind = "file beside the video";
            track.lines = track.said.size();
            return track.said.isEmpty() ? null : track;
        } catch (IOException e) { return null; }
    }

    /** Takes in a file that has just been downloaded, and shows it. */
    void add(File file, String because) {
        Track track = read(file);
        if (track == null) return;
        tracks.add(track);
        mode = "";
        why = because;
        show(tracks.size() - 1);
    }

    /** As add, but only for the words that were missed. */
    void addForMissed(File file, long until) {
        Track track = read(file);
        if (track == null) return;
        tracks.add(track);
        if (player.getCurrentPosition() >= until) return;
        mode = "short"; before = shown; this.until = until; why = "on for a moment";
        show(tracks.size() - 1);
    }

    /** What to draw now from a subtitle file, or null if none is showing. */
    List<Srt.Line> words() { return shown < 0 || tracks.get(shown).said == null ? null : Srt.at(tracks.get(shown).said, player.getCurrentPosition()); }

    boolean hasFull() { return full() >= 0; }
    boolean isOff() { return shown < 0; }
    String speech() { return speech; }

    /** Whether it would help to look for some: nothing is there, and no track could be it without saying so. */
    boolean wanting() {
        int plain = 0;
        for (Track track : tracks) if (track.english() && !track.deaf && track.lines == 0 && !named(track.name, new String[] {"commentary"})) plain++;
        return foreign ? full() < 0 : forced() < 0 && plain < 2;
    }
    boolean foreign() { return foreign; }

    private final List<Track> beside = new ArrayList<>();
    private String speech = "";
    private boolean foreign;

    private void begin(List<Mkv.Sub> inFile) { for (Mkv.Sub sub : inFile) if (sub.text) this.inFile.add(sub); show(-1); }

    static boolean named(String name, String[] words) {
        for (String word : words) if (name.toLowerCase(Locale.UK).contains(word)) return true;
        return false;
    }

    /** Called once the tracks are known. */
    void begin(Tracks found, String speech) {
        boolean[] partial = Mkv.partial(inFile, player.getDuration() == C.TIME_UNSET ? 0 : player.getDuration() / 60000.0);
        for (Tracks.Group group : found.getGroups()) {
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
        tracks.addAll(beside);
        this.speech = speech;
        foreign = !speech.isEmpty() && !speech.startsWith("en") && !speech.equals("und");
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
                .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, n < 0 || tracks.get(n).group == null);
        if (n >= 0 && tracks.get(n).group != null) wanted.setOverrideForType(new TrackSelectionOverride(tracks.get(n).group.getMediaTrackGroup(), 0));
        player.setTrackSelectionParameters(wanted.build());
    }

    static final String NONE = "No full English subtitles in this file";

    /** The Rewind button. Returns something to say, or an empty string. */
    String missedWords() {
        if (mode.equals("short")) { mode = "on"; why = "staying on"; return "Subtitles staying on. Press again to turn them off"; }
        if (mode.equals("on")) { restore(); return "Subtitles off"; }
        long now = player.getCurrentPosition();
        int track = full();
        if (track >= 0 && track != shown) { mode = "short"; before = shown; until = now + AFTER; why = "on for a moment"; show(track); }
        player.seekTo(Math.max(0, now - BACK));
        return track < 0 ? NONE : "";
    }

    /** The next subtitles in the file, and off after the last. */
    void next() {
        mode = "";
        show(shown + 1 < tracks.size() ? shown + 1 : -1);
        why = shown < 0 ? "turned off" : "chosen";
    }

    void tick() { if (mode.equals("short") && player.getCurrentPosition() >= until) restore(); }

    private void restore() { mode = ""; why = "back as they were"; show(before); }

    String now() { return shown < 0 ? "Subtitles off" : tracks.get(shown).text(); }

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
