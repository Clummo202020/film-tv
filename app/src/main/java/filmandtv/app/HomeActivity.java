package filmandtv.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Outline;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The home screen: rows of films and shows, one full screen picture at a time. */
public class HomeActivity extends Activity {
    private static final int PEEK = 8;
    private Look look;
    private List<Library.Row> rows = new ArrayList<>();
    private final Map<String, Integer> places = new HashMap<>();
    private int row;
    private TextView name, place, below, message;
    private final ImageView[] posters = new ImageView[PEEK];
    private boolean opening;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Look(this);
        name = look.text(24, Look.WHITE, R.font.inter_bold);
        look.place(name, 50, 868, 700, 40);
        place = look.text(22, Look.GREY, R.font.inter);
        look.place(place, 50, 904, 700, 36);
        below = look.text(24, Look.GREY, R.font.inter);
        look.place(below, 50, 982, 900, 36);
        for (int n = 0; n < PEEK; n++) {
            posters[n] = new ImageView(this);
            posters[n].setScaleType(ImageView.ScaleType.CENTER_CROP);
            posters[n].setClipToOutline(true);
            int curve = look.px(12);
            posters[n].setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), curve); }
            });
            look.place(posters[n], 53 + n * 230, 1024, 202, 303);
        }
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("EEE d MMM  \u2022  h:mm a");
        clock.setFormat24Hour("EEE d MMM  \u2022  HH:mm");
        clock.setTextColor(Look.WHITE);
        clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, look.px(26));
        clock.setTypeface(getResources().getFont(R.font.inter));
        clock.setGravity(Gravity.END);
        look.place(clock, 1270, 30, 600, 44);
        message = look.text(32, Look.WHITE, R.font.inter);
        message.setLineSpacing(0, 1.3f);
        look.place(message, 50, 360, 1200, -2);
        look.page.setClipChildren(true);
        setContentView(look.page);
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { load(); }
    @Override protected void onResume() { super.onResume(); load(); }

    private void load() {
        if (opening) return;
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            message.setText("Film & TV needs permission to read your files.\nOpen it again and choose Allow.");
            return;
        }
        opening = true;
        if (rows.isEmpty()) message.setText("Opening your library...");
        new Thread(() -> {
            String problem = "";
            List<Library.Row> found = new ArrayList<>();
            try {
                Library library = Library.open(this);
                if (library != null) found = library.rows();
                else problem = "Welcome to Film & TV.\n\nTo bring your library over, open Film & TV in Kodi and choose\nCopy to the new app. Then come back here.";
                if (library != null && found.isEmpty()) problem = "Your library is empty.";
            } catch (Exception e) {
                Log.e("FilmTV", "library", e);
                problem = "The library could not be opened.\n\n" + e.getMessage();
            }
            List<Library.Row> ready = found;
            String say = problem;
            runOnUiThread(() -> { opening = false; if (!isDestroyed()) use(ready, say); });
        }).start();
    }

    private void use(List<Library.Row> found, String problem) {
        String was = rows.isEmpty() ? "" : rows.get(row).name;
        rows = found;
        message.setText(problem);
        row = 0;
        for (int n = 0; n < rows.size(); n++) if (rows.get(n).name.equals(was)) row = n;
        if (!rows.isEmpty()) show();
    }

    private int at() { return Math.min(places.getOrDefault(rows.get(row).name, 0), rows.get(row).items.size() - 1); }
    private Item item() { return rows.get(row).items.get(at()); }

    private void show() {
        Library.Row now = rows.get(row), next = rows.get((row + 1) % rows.size());
        look.show(item());
        name.setText(now.name);
        place.setText((at() + 1) + " of " + now.items.size());
        boolean more = rows.size() > 1;
        below.setText(more ? next.name : "");
        for (int n = 0; n < PEEK; n++) {
            posters[n].setImageDrawable(null);
            if (more && n < next.items.size()) Look.ask(this, next.items.get(n).poster).into(posters[n]);
            else Glide.with(this).clear(posters[n]);
        }
    }

    private void move(int by) {
        int size = rows.get(row).items.size();
        places.put(rows.get(row).name, ((at() + by) % size + size) % size);
        show();
    }

    private void change(int by) { row = ((row + by) % rows.size() + rows.size()) % rows.size(); show(); }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (rows.isEmpty()) return super.onKeyDown(code, event);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: move(1); return true;
            case KeyEvent.KEYCODE_DPAD_UP: if (event.getRepeatCount() == 0) change(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: if (event.getRepeatCount() == 0) change(1); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: event.startTracking(); return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: if (event.getRepeatCount() == 0) open(item()); return true;
            case KeyEvent.KEYCODE_BACK:
                if (at() > 0) { places.put(rows.get(row).name, 0); show(); return true; }
                if (row > 0) { row = 0; show(); return true; }
                return super.onKeyDown(code, event);
            default: return super.onKeyDown(code, event);
        }
    }

    @Override public boolean onKeyLongPress(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) { menu(item()); return true; }
        return super.onKeyLongPress(code, event);
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) {
        if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && event.isTracking() && !event.isCanceled() && !rows.isEmpty()) { open(item()); return true; }
        return super.onKeyUp(code, event);
    }

    private void open(Item item) {
        if (item.isShow()) startActivity(new Intent(this, ShowActivity.class).putExtra("id", item.id).putExtra("root", item.root));
        else PlayActivity.open(this, item);
    }

    private void menu(Item item) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        History history = Library.get().history;
        if (!item.show.isEmpty()) { names.add("All episodes"); actions.add(() -> startActivity(new Intent(this, ShowActivity.class).putExtra("id", item.show))); }
        names.add(item.watched ? "Mark as unwatched" : "Mark as watched");
        actions.add(() -> {
            if (item.isShow()) history.markAll(Library.get().episodes(item.id, item.root), !item.watched);
            else history.mark(item, !item.watched);
            load();
        });
        if (item.percent > 0) { names.add("Clear progress"); actions.add(() -> { history.clear(item); load(); }); }
        new AlertDialog.Builder(this).setTitle(item.title).setItems(names.toArray(new String[0]), (d, n) -> actions.get(n).run()).show();
    }
}
