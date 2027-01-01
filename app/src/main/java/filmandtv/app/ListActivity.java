package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Every show or film in order, or what a search found. Left and Right jump to another letter. */
public class ListActivity extends Activity {
    private Look look;
    private ListView list;
    private TextView heading, letter;
    private ArrayAdapter<Item> adapter;
    private String page;  // one of Tube's, or null
    private org.json.JSONObject theirs;  // what an actor has been in

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Library.get() == null) { finish(); return; }
        page = getIntent().getStringExtra("page");
        look = new Look(this);
        View dark = new View(this);
        dark.setBackground(new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, new int[] {0xE6000000, 0xD0000000, 0x00000000}));
        look.place(dark, 820, 0, 1100, 1080);
        heading = look.text(30, Look.WHITE, R.font.inter_bold);
        look.place(heading, 1130, 120, 600, 44);
        letter = look.text(30, Look.RED, R.font.inter_bold);
        letter.setGravity(android.view.Gravity.END);
        look.place(letter, 1740, 120, 110, 44);
        adapter = new ArrayAdapter<Item>(this, 0) {
            @Override public View getView(int n, View old, ViewGroup parent) {
                TextView view = old != null ? (TextView) old : look.text(26, Look.WHITE, R.font.inter);
                Item item = getItem(n);
                view.setText((item.caption.isEmpty() ? item.title : item.caption.replace("\n", ",  ")) + (item.watched && !item.action.startsWith(Tube.PAGE) ? "   \u2713" : item.percent > 0 ? "   " + item.percent + "%" : ""));
                view.setTextColor(item.watched ? 0xFF85858F : Look.WHITE);
                view.setSingleLine();
                view.setEllipsize(android.text.TextUtils.TruncateAt.END);
                view.setPadding(look.px(24), look.px(19), look.px(24), look.px(19));
                return view;
            }
        };
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        GradientDrawable focus = new GradientDrawable();
        focus.setColor(0x38FFFFFF);
        focus.setCornerRadius(look.px(12));
        list.setSelector(focus);
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View view, int n, long id) { look.show(adapter.getItem(n)); if (page == null) letter.setText(initial(adapter.getItem(n))); }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        list.setOnItemClickListener((a, view, n, id) -> {
            Item item = adapter.getItem(n);
            if (Tube.owns(item)) { Tube.get(this).open(this, item, this::load); return; }
            if (item.isShow()) startActivity(new Intent(this, ShowActivity.class).putExtra("id", item.id));
            else PlayActivity.open(this, item);
        });
        list.setOnItemLongClickListener((a, view, n, id) -> { menu(adapter.getItem(n)); return true; });
        look.place(list, 1106, 190, 770, 850);
        setContentView(look.page);
        list.requestFocus();
    }

    @Override protected void onResume() { super.onResume(); if (Library.get() != null) { load(); Removal.afterWatching(this, this::load); } }

    /** One of the pages of channels, videos or concerts. */
    private void page(String page) {
        if (adapter.isEmpty()) heading.setText(Tube.heading(this, page) + "...");
        new Thread(() -> {
            List<Item> found = new ArrayList<>();
            String problem = "Nothing here";
            try { found = Tube.get(this).page(page); }
            catch (YouTube.Problem e) { problem = e.getMessage(); }
            catch (Exception e) { android.util.Log.i("FilmTV", "page: " + e); problem = "YouTube could not be reached"; }
            List<Item> ready = found;
            String say = problem;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                int at = Math.min(Math.max(0, list.getSelectedItemPosition()), ready.size() - 1);
                adapter.clear();
                adapter.addAll(ready);
                heading.setText(ready.isEmpty() ? say : Tube.heading(this, page));
                if (ready.isEmpty()) return;
                list.setSelection(at);
                look.show(ready.get(at));
            });
        }).start();
    }

    private void load() {
        if (page != null) { page(page); return; }
        String kind = getIntent().getStringExtra("kind"), query = getIntent().getStringExtra("query");
        String person = getIntent().getStringExtra("person");
        if (person != null && theirs == null) {
            heading.setText(getIntent().getStringExtra("name"));
            new Thread(() -> {
                try { org.json.JSONObject who = new Web(this).person(person); runOnUiThread(() -> { theirs = who; if (!isDestroyed()) load(); }); }
                catch (Exception e) { runOnUiThread(() -> heading.setText("TMDB could not be reached")); }
            }).start();
            return;
        }
        List<Item> found = person != null ? Library.get().among(theirs.optJSONArray("films"), theirs.optJSONArray("shows")) : query == null ? Library.get().all(kind) : Library.get().search(query);
        heading.setText(person != null ? getIntent().getStringExtra("name") + ", in your library" : query != null ? "\u201C" + query + "\u201D" : kind.equals("tv") ? "All TV Shows" : "All Movies");
        int at = Math.max(0, list.getSelectedItemPosition());
        adapter.clear();
        adapter.addAll(found);
        if (found.isEmpty() && person != null) { heading.setText("Nothing else with " + getIntent().getStringExtra("name")); return; }
        if (found.isEmpty()) { heading.setText("Nothing found for \u201C" + query + "\u201D"); return; }
        at = Math.min(at, found.size() - 1);
        list.setSelection(at);
        look.show(found.get(at));
        letter.setText(initial(found.get(at)));
    }

    private static String initial(Item item) {
        String order = Library.order(item.title).trim();
        return order.isEmpty() || !Character.isLetter(order.charAt(0)) ? "#" : order.substring(0, 1).toUpperCase(java.util.Locale.UK);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int by = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        if (by == 0 || page != null || adapter == null || adapter.isEmpty()) return super.dispatchKeyEvent(event);
        if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
        int at = Math.max(0, list.getSelectedItemPosition()), size = adapter.getCount();
        String now = initial(adapter.getItem(at));
        if (by > 0) { while (at < size - 1 && initial(adapter.getItem(at)).equals(now)) at++; }
        else {
            if (at > 0) at--;
            String before = initial(adapter.getItem(at));
            while (at > 0 && initial(adapter.getItem(at - 1)).equals(before)) at--;
        }
        list.setSelection(at);
        return true;
    }

    private void menu(Item item) {
        if (Tube.owns(item)) { Tube.get(this).menu(this, item, page == null ? "" : page, this::load); return; }
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        History history = Library.get().history;
        names.add(item.watched ? "Mark as unwatched" : "Mark as watched");
        actions.add(() -> { if (item.isShow()) history.markAll(Library.get().episodes(item.id, null), !item.watched); else history.mark(item, !item.watched); });
        if (item.percent > 0) { names.add("Clear progress"); actions.add(() -> history.clear(item)); }
        if (ExtrasActivity.has(item)) { names.add("Extras"); actions.add(() -> ExtrasActivity.open(this, item)); }
        if (ExtrasActivity.has(item)) { names.add("Change artwork..."); actions.add(() -> Edits.artwork(this, item, this::load)); }
        if (!item.isShow()) { names.add("Delete..."); actions.add(() -> Removal.ask(this, item, "Delete this?", this::load)); }
        new AlertDialog.Builder(this).setTitle(item.title).setItems(names.toArray(new String[0]), (d, n) -> { actions.get(n).run(); load(); }).show();
    }
}
