package filmandtv.soundtest;

import android.content.Context;
import android.media.AudioFormat;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.audio.AudioCapabilities;
import java.util.ArrayList;
import java.util.List;

/** Plain names for sound formats. */
@OptIn(markerClass = UnstableApi.class)
final class Sound {
    static final AudioAttributes FILM = new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build();

    static String accepted(Context context) {
        AudioCapabilities can = AudioCapabilities.getCapabilities(context, FILM, null);
        int[] kinds = {C.ENCODING_AC3, C.ENCODING_E_AC3, C.ENCODING_E_AC3_JOC, C.ENCODING_DOLBY_TRUEHD, C.ENCODING_DTS, C.ENCODING_DTS_HD};
        List<String> names = new ArrayList<>();
        for (int kind : kinds) if (can.supportsEncoding(kind)) names.add(sent(kind));
        names.add("PCM, " + can.getMaxChannelCount() + " channels");
        return String.join(",  ", names);
    }

    static String sent(int encoding) {
        switch (encoding) {
            case C.ENCODING_AC3: return "Dolby Digital";
            case C.ENCODING_E_AC3: return "Dolby Digital Plus";
            case C.ENCODING_E_AC3_JOC: return "Dolby Digital Plus Atmos";
            case C.ENCODING_AC4: return "Dolby AC-4";
            case C.ENCODING_DOLBY_TRUEHD: return "Dolby TrueHD";
            case C.ENCODING_DTS: return "DTS";
            case C.ENCODING_DTS_HD: return "DTS-HD";
            case C.ENCODING_DTS_UHD_P2: return "DTS:X";
            case C.ENCODING_PCM_16BIT: return "PCM 16-bit";
            case C.ENCODING_PCM_24BIT: return "PCM 24-bit";
            case C.ENCODING_PCM_32BIT: return "PCM 32-bit";
            case C.ENCODING_PCM_FLOAT: return "PCM (float)";
            default: return "format " + encoding;
        }
    }

    static boolean decoded(int encoding) {
        return encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_24BIT || encoding == C.ENCODING_PCM_32BIT || encoding == C.ENCODING_PCM_FLOAT;
    }

    static String inFile(Format format) {
        String kind = format.sampleMimeType == null ? "unknown" : format.sampleMimeType;
        switch (kind) {
            case MimeTypes.AUDIO_AC3: kind = "Dolby Digital"; break;
            case MimeTypes.AUDIO_E_AC3: kind = "Dolby Digital Plus"; break;
            case MimeTypes.AUDIO_E_AC3_JOC: kind = "Dolby Digital Plus Atmos"; break;
            case MimeTypes.AUDIO_TRUEHD: kind = "Dolby TrueHD (Atmos, if the film has it)"; break;
            case MimeTypes.AUDIO_DTS: kind = "DTS"; break;
            case MimeTypes.AUDIO_DTS_HD: kind = "DTS-HD"; break;
            case MimeTypes.AUDIO_DTS_X: kind = "DTS:X"; break;
            case MimeTypes.AUDIO_AAC: kind = "AAC"; break;
            case MimeTypes.AUDIO_FLAC: kind = "FLAC"; break;
            case MimeTypes.AUDIO_RAW: kind = "PCM"; break;
            default:
        }
        return kind + (format.channelCount > 0 ? ", " + layout(format.channelCount) : "") + (format.language != null ? ", " + format.language : "");
    }

    static String layout(int channels) {
        return channels == 1 ? "mono" : channels == 2 ? "stereo" : channels == 6 ? "5.1" : channels == 8 ? "7.1" : channels + " channels";
    }

    static int channels(int config) { return AudioFormat.CHANNEL_INVALID == config ? 0 : Integer.bitCount(config); }

    private Sound() {}
}
