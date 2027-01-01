package filmandtv.live;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.io.StringReader;
import java.util.List;
import org.junit.Test;

public class WordsTest {
    @Test public void titles() {
        assertTrue(Words.live("\uD83D\uDD34 LIVE: Football League: Burnley v Sheff Utd"));
        assertTrue(Words.live("LIVE: Stateside: Tampa"));
        assertFalse(Words.live("Liverpool v Leeds"));
        assertFalse(Words.live("Live and Let Die"));
        assertEquals("Setanta: Premier League", Words.title("\uD83D\uDD34 LIVE - Setanta: Premier League"));
        assertArrayEquals(new String[] {"Burnley v Sheff Utd", "Football League"}, Words.split("Football League: Burnley v Sheff Utd"));
        assertArrayEquals(new String[] {"Gloucester v Bristol", "Rugby Union"}, Words.split("Rugby Union. Gloucester v Bristol"));
        assertArrayEquals(new String[] {"Next Match: Arsenal v Leeds", ""}, Words.split("Next Match: Arsenal v Leeds"));
        assertArrayEquals(new String[] {"The Traitors: Uncloaked", ""}, Words.split("The Traitors: Uncloaked"));
        assertEquals("On TNT Sports 1.\nAnfield. Kick-off: 8pm.", Words.text("On TNT Sports 1. | Anfield. Kick-off: 8pm."));
    }

    @Test public void times() {
        assertEquals(1798815000000L, Words.stamp("20270101145000 +0000"));
        assertEquals(1798815000000L, Words.stamp("20270101155000 +0100"));
        assertEquals(1798815000000L, Words.stamp("20270101095000 -0500"));
        assertEquals(1709164800000L, Words.stamp("20240229000000 +0000"));
        assertEquals(0, Words.stamp("soon"));
    }

    @Test public void playlist() throws Exception {
        List<Channel> all = Playlist.read(new StringReader("#EXTM3U\n#EXTINF:-1 tvg-id=\"UK.One\" tvg-logo=\"http://x/a,b.png\" group-title=\"Sky, Sports\",Sky, One\nhttp://x/1\n\n#EXTINF:-1,Plain\n#EXTGRP:News\n#EXTVLCOPT:x=y\nhttp://x/2\n#EXTINF:-1 tvg-id=\"\",No group\r\nhttp://x/3"));
        assertEquals(3, all.size());
        assertEquals("Sky, One", all.get(0).name);
        assertEquals("Sky, Sports", all.get(0).group);
        assertEquals("UK.One", all.get(0).id);
        assertEquals("News", all.get(1).group);
        assertEquals("http://x/2", all.get(1).url);
        assertEquals("Other", all.get(2).group);
        assertEquals("http://x/3", all.get(2).url);
    }

    @Test public void login() throws Exception {
        String made = Xtream.playlist("http://x:80", "me", "p%20w", "[{\"category_id\":\"7\",\"category_name\":\"Sky\"},{\"category_id\":\"3\",\"category_name\":\"TNT\"}]",
                "[{\"name\":\"TNT 1\",\"stream_id\":11,\"stream_icon\":null,\"epg_channel_id\":null,\"category_id\":\"3\"},{\"name\":\"Sky, \\\"One\\\"\",\"stream_id\":12,\"stream_icon\":\"http://x/a.png\",\"epg_channel_id\":\"UK.One\",\"category_id\":\"7\"}]");
        List<Channel> all = Playlist.read(new StringReader(made));
        assertEquals(2, all.size());
        assertEquals("Sky, 'One'", all.get(0).name);
        assertEquals("Sky", all.get(0).group);
        assertEquals("UK.One", all.get(0).id);
        assertEquals("http://x:80/live/me/p%20w/12.ts", all.get(0).url);
        assertEquals("", all.get(1).logo);
        assertEquals("", all.get(1).id);
    }
}
