package filmandtv.app;

import java.util.ArrayList;
import java.util.List;

/** One thing in a list: a film, an episode, or a show that opens to its episodes. */
final class Item {
    String title = "", heading = "", details = "", plot = "", logo = "", fanart = "", poster = "";
    String spare = "";  // a background to use if that one will not load
    String path;  // null for a show
    String imdb = "";
    String id = "", root;  // the show, or the film
    String action = "";  // for the last row: what it opens
    String card = "";  // its landscape picture in a row, if that is not the background
    String tile = "", caption = "";  // its small picture and the words on that, if they are not the background and the title
    org.json.JSONObject video;  // on YouTube
    String show = "";  // empty for a film
    int season;
    final List<Long> episodes = new ArrayList<>();
    final List<String> keys = new ArrayList<>();  // in the history
    int percent;
    double rating;  // of ten
    double position;  // seconds
    boolean watched, recorded;

    boolean isShow() { return path == null; }
    String name() { return heading.isEmpty() || show.isEmpty() ? title : title + "   " + heading; }
}
