package filmandtv.soundtest;

import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.DataSpec;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads a file a megabyte at a time, and keeps a record of how long each visit to the drive took. */
@OptIn(markerClass = UnstableApi.class)
final class DiskSource extends BaseDataSource {
    private static final int CHUNK = 1 << 20;
    private static final List<Visit> visits = new ArrayList<>();
    static volatile long began;

    private static final class Visit {
        long at, size, opened, first = -1, slowest, bytes, reading, closed = -1;
        @Override public String toString() {
            return String.format(Locale.UK, "from %.1f%%:  open %.1fs, first read %.1fs, slowest %.1fs, %.0f MB in %.1fs%s",
                    size == 0 ? 0 : 100.0 * at / size, opened / 1000f, Math.max(0, first) / 1000f, slowest / 1000f, bytes / 1e6, reading / 1000f, closed < 0 ? "  (going on)" : "");
        }
    }

    private final byte[] buffer = new byte[CHUNK];
    private int from, held;
    private long left;
    private RandomAccessFile file;
    private Uri uri;
    private boolean started;
    private Visit visit;

    DiskSource() { super(false); }

    static void forget() { synchronized (visits) { visits.clear(); } began = SystemClock.elapsedRealtime(); }

    static String report() {
        synchronized (visits) {
            StringBuilder text = new StringBuilder();
            for (int n = 0; n < Math.min(6, visits.size()); n++) text.append("\n").append(n + 1).append(".  ").append(visits.get(n));
            if (visits.size() > 6) text.append("\n...and ").append(visits.size() - 6).append(" more");
            return text.toString();
        }
    }

    @Override public long open(DataSpec spec) throws DataSourceException {
        long t = SystemClock.elapsedRealtime();
        uri = spec.uri;
        transferInitializing(spec);
        try {
            file = new RandomAccessFile(new File(uri.getPath()), "r");
            long size = file.length();
            file.seek(spec.position);
            left = spec.length == C.LENGTH_UNSET ? size - spec.position : spec.length;
            if (left < 0) throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
            from = held = 0;
            visit = new Visit();
            visit.at = spec.position;
            visit.size = size;
            visit.opened = SystemClock.elapsedRealtime() - t;
            synchronized (visits) { visits.add(visit); }
        } catch (DataSourceException e) {
            throw e;
        } catch (IOException e) {
            throw new DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED);
        }
        started = true;
        transferStarted(spec);
        return left;
    }

    @Override public int read(byte[] into, int offset, int length) throws DataSourceException {
        if (length == 0) return 0;
        if (left == 0) return C.RESULT_END_OF_INPUT;
        if (from == held) {
            long t = SystemClock.elapsedRealtime();
            // starts small, so that a short look somewhere does not cost a whole megabyte
            int want = (int) Math.min(left, visit.bytes < CHUNK ? CHUNK / 8 : CHUNK);
            try { held = file.read(buffer, 0, want); }
            catch (IOException e) { throw new DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED); }
            from = 0;
            if (held <= 0) { held = 0; return C.RESULT_END_OF_INPUT; }
            long took = SystemClock.elapsedRealtime() - t;
            if (visit.first < 0) visit.first = took;
            visit.slowest = Math.max(visit.slowest, took);
            visit.reading += took;
            visit.bytes += held;
        }
        int give = Math.min(length, held - from);
        System.arraycopy(buffer, from, into, offset, give);
        from += give;
        left -= give;
        bytesTransferred(give);
        return give;
    }

    @Override public Uri getUri() { return uri; }

    @Override public void close() throws DataSourceException {
        uri = null;
        try { if (file != null) file.close(); }
        catch (IOException e) { throw new DataSourceException(e, PlaybackException.ERROR_CODE_IO_UNSPECIFIED); }
        finally {
            file = null;
            if (visit != null) { visit.closed = SystemClock.elapsedRealtime(); Log.i("SoundTest", "drive " + visit); visit = null; }
            if (started) { started = false; transferEnded(); }
        }
    }
}
