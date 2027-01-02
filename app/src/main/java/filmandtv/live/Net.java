package filmandtv.live;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

/** Opens a link, following it wherever it leads. */
final class Net {
    static HttpURLConnection open(String link, int connect, int read) throws IOException {
        HttpURLConnection ask = null;
        String next = link;
        for (int hop = 0; hop < 6; hop++) {  // also from http to https, which Android doesn't follow by itself
            ask = (HttpURLConnection) new URL(next).openConnection();
            ask.setConnectTimeout(connect);
            ask.setReadTimeout(read);
            ask.setInstanceFollowRedirects(false);
            int code = ask.getResponseCode();
            if (code < 300 || code > 399 || ask.getHeaderField("Location") == null) break;
            next = new URL(new URL(next), ask.getHeaderField("Location")).toString();
            ask.disconnect();
        }
        if (ask.getResponseCode() != 200) { int code = ask.getResponseCode(); ask.disconnect(); throw new IOException("answer " + code); }
        return ask;
    }

    private Net() {}
}
