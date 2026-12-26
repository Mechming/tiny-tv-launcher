package io.github.mechming.tinytv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.widget.Toast;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;

/**
 * The home screen: input, dialogs, receivers and the loader thread. TileView does the drawing.
 * Nested classes must be static: javac 21 writes nameless parameters for inner ones, which crashes d8 8.2.
 */
public class HomeActivity extends Activity implements DialogInterface.OnDismissListener {
    // Messages to the worker; it answers with APPS, BANNER and HIDDEN.
    static final int LOAD = 1, BANNER = 2, TRIM = 3, HIDE = 4, SHOW = 5, MOVE = 6, HIDDEN = 7, APPS = 8;

    final HashSet<String> updated = new HashSet<>(); // packages whose banner must be loaded again
    final Events timeEvents = new Events(this), packageEvents = new Events(this);
    TileView view;
    Ui ui;
    Worker worker;
    AlertDialog dialog;
    int tileW, tileH;
    boolean stopped, outdated;
    volatile Object queue; // the banner queue in use; the worker drops any other

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFormat(PixelFormat.RGB_565); // half the window buffer memory, and banners are 565 anyway
        Point size = new Point();
        getWindowManager().getDefaultDisplay().getRealSize(size);
        int width = Math.max(size.x, size.y);
        tileW = TileView.tileWidth(width);
        tileH = TileView.tileHeight(width);
        view = new TileView(this);
        setContentView(view);
        view.requestFocus();

        ui = new Ui(this);
        HandlerThread thread = new HandlerThread("loader");
        thread.start();
        worker = new Worker(this, thread.getLooper());
        worker.sendEmptyMessage(LOAD);

        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packageEvents, f);
    }

    @Override protected void onResume() {
        super.onResume();
        Home.resumed = true;
        stopped = false;
        if (outdated) reload(0);
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeEvents, f);
        view.tick();
    }

    @Override protected void onPause() {
        Home.resumed = false;
        unregisterReceiver(timeEvents);
        super.onPause();
    }

    @Override protected void onStop() {
        stopped = true;
        endMove();
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(packageEvents);
        closeDialog();
        queue = null;
        ui.removeCallbacksAndMessages(null);
        worker.getLooper().quitSafely(); // a pending hide or move is still saved
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        endMove();
        closeDialog();
        // Coming back from another app keeps the focus; HOME on the home screen goes to the first tile.
        if (!stopped) view.focusOn(0);
    }

    // ---- input ----

    private static boolean isOk(int key) {
        return key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    @Override public boolean onKeyDown(int key, KeyEvent e) {
        boolean first = e.getRepeatCount() == 0;
        if (key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            // Repeats that had to wait are dropped, so a held key never runs on after its release.
            if (first || SystemClock.uptimeMillis() - e.getEventTime() < 100) view.step(key);
            return true;
        }
        if (isOk(key)) {
            if (first) e.startTracking();
            return true;
        }
        if (key == KeyEvent.KEYCODE_MENU) {
            if (first && !view.moving) openMenu(view.focused());
            return true;
        }
        return super.onKeyDown(key, e);
    }

    @Override public boolean onKeyLongPress(int key, KeyEvent e) {
        if (!isOk(key) || view.moving) return super.onKeyLongPress(key, e);
        openMenu(view.focused());
        return true;
    }

    @Override public boolean onKeyUp(int key, KeyEvent e) {
        if (!isOk(key)) return super.onKeyUp(key, e);
        if (e.isTracking() && !e.isCanceled()) {
            if (view.moving) endMove();
            else if (view.cog) openSettings();
            else launch(view.focused());
        }
        return true;
    }

    @Override public void onBackPressed() { endMove(); }

    /** Leaves move mode, if active, and saves the new position. */
    void endMove() {
        if (!view.moving) return;
        view.setMoving(false);
        worker.obtainMessage(MOVE, view.focus, 0, view.focused().key()).sendToTarget();
    }

    void launch(AppEntry e) {
        if (e == null) return;
        start(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setComponent(e.component())
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }

    void openSettings() { start(new Intent(Settings.ACTION_SETTINGS)); }

    void start(Intent i) {
        Home.launchedAt = SystemClock.elapsedRealtime();
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- dialogs ----

    /** Opens the tile menu; without an app it only has the entries that need none. */
    void openMenu(AppEntry app) {
        CharSequence[] items = getResources().getTextArray(R.array.menu);
        if (app == null) items = Arrays.copyOfRange(items, Menu.HIDDEN_APPS, items.length);
        show(app == null ? getString(R.string.app_name) : app.label, items, new Menu(this, app));
    }

    void showHidden(ArrayList<AppEntry> hidden) {
        if (stopped) return;
        if (hidden.isEmpty()) {
            Toast.makeText(this, R.string.no_hidden, Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence[] labels = new CharSequence[hidden.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = hidden.get(i).label;
        show(getString(R.string.hidden_apps), labels, new Hidden(this, hidden));
    }

    private void show(String title, CharSequence[] items, DialogInterface.OnClickListener listener) {
        closeDialog();
        dialog = new AlertDialog.Builder(this).setTitle(title).setItems(items, listener).setOnDismissListener(this).show();
    }

    void showAbout() {
        closeDialog();
        dialog = new AlertDialog.Builder(this).setTitle(R.string.app_name)
                .setMessage(getString(R.string.about, Home.version(this), getString(R.string.source)))
                .setPositiveButton(android.R.string.ok, null).setOnDismissListener(this).show();
    }

    /** For: adb shell dumpsys activity io.github.mechming.tinytv */
    @Override public void dump(String prefix, FileDescriptor fd, PrintWriter out, String[] args) {
        out.println(prefix + Home.about(this));
        out.println(prefix + KeepWarm.state());
        super.dump(prefix, fd, out, args);
    }

    private void closeDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    @Override public void onDismiss(DialogInterface d) {
        if (d == dialog) dialog = null;
    }

    static final class Menu implements DialogInterface.OnClickListener {
        static final int HIDDEN_APPS = 3; // index of the first entry that needs no app
        static final int SETTINGS = 4, ABOUT = 5;
        private final HomeActivity home;
        private final AppEntry app;

        Menu(HomeActivity home, AppEntry app) { this.home = home; this.app = app; }

        @Override public void onClick(DialogInterface d, int which) {
            switch (app == null ? which + HIDDEN_APPS : which) {
                case 0:
                    AppEntry now = home.view.focused(); // the app may be gone since the menu was opened
                    if (now != null && now.key().equals(app.key())) home.view.setMoving(true);
                    break;
                case 1:
                    home.worker.obtainMessage(HIDE, app.key()).sendToTarget();
                    break;
                case 2:
                    home.start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.pkg, null)));
                    break;
                case HIDDEN_APPS:
                    home.worker.sendEmptyMessage(HIDDEN);
                    break;
                case SETTINGS:
                    home.openSettings();
                    break;
                default:
                    home.showAbout();
            }
        }
    }

    static final class Hidden implements DialogInterface.OnClickListener {
        private final HomeActivity home;
        private final ArrayList<AppEntry> list;

        Hidden(HomeActivity home, ArrayList<AppEntry> list) { this.home = home; this.list = list; }

        @Override public void onClick(DialogInterface d, int which) {
            home.worker.obtainMessage(SHOW, list.get(which).key()).sendToTarget();
        }
    }

    // ---- loading ----

    /** Reads the app list again; calls that come in while one is waiting are covered by that one. */
    void reload(long delay) {
        outdated = false;
        if (!worker.hasMessages(LOAD)) worker.sendMessageDelayed(worker.obtainMessage(LOAD, 1, 0), delay);
    }

    /** Clock ticks and package changes. */
    static final class Events extends BroadcastReceiver {
        private final HomeActivity home;

        Events(HomeActivity home) { this.home = home; }

        @Override public void onReceive(Context c, Intent i) {
            Uri data = i.getData();
            if (data == null) {
                home.view.tick();
                return;
            }
            boolean removed = Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction());
            if (removed && i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return; // an update; ADDED follows
            if (Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())) home.updated.add(data.getSchemeSpecificPart());
            home.outdated = true;
            if (!home.stopped) home.reload(1000); // otherwise onResume does it, not while something else is playing
        }
    }

    /** Receives the results of the worker on the UI thread. */
    static final class Ui extends Handler {
        private final HomeActivity home;

        Ui(HomeActivity home) { super(Looper.getMainLooper()); this.home = home; }

        @SuppressWarnings("unchecked")
        @Override public void handleMessage(Message m) {
            if (home.isDestroyed()) return;
            if (m.what == BANNER) {
                Object[] result = (Object[]) m.obj;
                home.view.setBanner((AppEntry) result[0], (Bitmap) result[1]);
            } else if (m.what == HIDDEN) {
                home.showHidden((ArrayList<AppEntry>) m.obj);
            } else if (!home.view.moving) { // in move mode the list is fixed; saving the move sends a fresh one
                ArrayDeque<AppEntry> todo = home.view.setApps((ArrayList<AppEntry>) m.obj, home.updated);
                if (m.arg1 == 1) home.updated.clear();
                home.queue = todo;
                home.worker.obtainMessage(BANNER, todo).sendToTarget();
            }
        }
    }

    /** Does everything that touches the store, on its own thread and one banner at a time so that nothing waits long. */
    static final class Worker extends Handler {
        private final HomeActivity home;
        private AppStore store;

        Worker(HomeActivity home, Looper looper) { super(looper); this.home = home; }

        @SuppressWarnings("unchecked")
        @Override public void handleMessage(Message m) {
            if (store == null) store = new AppStore(home.getApplicationContext());
            switch (m.what) {
                case BANNER:
                    if (m.obj == home.queue) nextBanner((ArrayDeque<AppEntry>) m.obj);
                    return;
                case TRIM:
                    store.trim();
                    return;
                case HIDDEN:
                    home.ui.obtainMessage(HIDDEN, new ArrayList<>(store.hidden())).sendToTarget();
                    return;
                case HIDE:
                    store.hide((String) m.obj);
                    break;
                case SHOW:
                    store.show((String) m.obj);
                    break;
                case MOVE:
                    store.move((String) m.obj, m.arg1);
                    break;
                default:
                    if (m.arg1 == 1) store.invalidate();
            }
            home.ui.obtainMessage(APPS, m.what == LOAD ? m.arg1 : 0, 0, new ArrayList<>(store.visible())).sendToTarget();
        }

        private void nextBanner(ArrayDeque<AppEntry> todo) {
            removeMessages(TRIM);
            AppEntry e = todo.poll();
            if (e == null) {
                sendEmptyMessageDelayed(TRIM, 1500);
                return;
            }
            Bitmap b = store.banner(e, home.tileW, home.tileH);
            if (b != null) home.ui.obtainMessage(BANNER, new Object[] {e, b}).sendToTarget();
            sendMessage(obtainMessage(BANNER, todo));
        }
    }
}
