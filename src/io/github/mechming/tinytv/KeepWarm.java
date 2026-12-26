package io.github.mechming.tinytv;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.PatternMatcher;
import android.util.Log;

/**
 * Keeps Netflix loaded by staying bound to the service it exports: its process then ranks at least as high as the
 * launcher's, and Android restarts it when it dies. Nothing is ever called on the service.
 * Everything here runs on the main thread.
 */
final class KeepWarm extends BroadcastReceiver implements ServiceConnection, Runnable {
    private static final String NETFLIX = "com.netflix.ninja";
    private static final String NETFLIX_ACTION = "com.netflix.ninja.NetflixService";
    private static final long START_MS = 8000, RETRY_MS = 5000;

    private final Context app;
    private boolean pending;   // run() is scheduled
    private boolean bound;     // we hold a binding, whether or not the service is up
    private boolean connected; // the service is up
    private String last;

    private KeepWarm(Context app) {
        this.app = app;
    }

    static void start(Context app) {
        KeepWarm k = new KeepWarm(app);
        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        f.addDataSchemeSpecificPart(NETFLIX, PatternMatcher.PATTERN_LITERAL);
        app.registerReceiver(k, f);
        // Further chances to bind if that failed: Netflix can't be bound while the user is locked early in boot, or
        // for a while after repeated crashes.
        f = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
        f.addAction(Intent.ACTION_SCREEN_ON);
        app.registerReceiver(k, f);
        k.schedule(START_MS); // let the launcher draw first
    }

    private void schedule(long delay) {
        if (pending) return;
        pending = true;
        Home.MAIN.postDelayed(this, delay);
    }

    /** Binds, unless that is switched off or already done. */
    @Override public void run() {
        pending = false;
        if (bound) return;
        SharedPreferences s = Home.settings(app);
        if (s == null) {
            log("keep warm: waiting for unlock");
            return;
        }
        String p = s.getString("keep_warm", NETFLIX);
        if (!NETFLIX.equals(p)) {
            log(p.isEmpty() ? "keep warm: off" : "keep warm: don't know how to bind to " + p);
            return;
        }
        String error = "not available";
        try {
            // NOT_FOREGROUND: same memory priority as us, but it doesn't compete with the launcher for the CPU.
            bound = app.bindService(new Intent(NETFLIX_ACTION).setPackage(NETFLIX), this,
                    Context.BIND_AUTO_CREATE | Context.BIND_NOT_FOREGROUND);
        } catch (SecurityException e) {
            error = e.toString();
        }
        if (bound) {
            log("keep warm: bound");
        } else {
            unbind(); // a failed bind still registers the connection
            log("keep warm: " + error);
        }
    }

    private void unbind() {
        bound = connected = false;
        try {
            app.unbindService(this);
        } catch (IllegalArgumentException e) {
            // was not registered
        }
    }

    @Override public void onReceive(Context c, Intent i) {
        if (pending) return;
        if (bound) {
            // Before Android 8 nothing tells us that an update or uninstall ended the binding for good.
            String a = i.getAction();
            boolean installed = Intent.ACTION_PACKAGE_ADDED.equals(a) || Intent.ACTION_PACKAGE_REPLACED.equals(a);
            if (connected || !installed) return;
            unbind();
        }
        schedule(RETRY_MS);
    }

    @Override public void onServiceConnected(ComponentName n, IBinder b) {
        connected = true;
        log("keep warm: connected");
    }

    /** The process died. The binding stays, and Android restarts the service by itself. */
    @Override public void onServiceDisconnected(ComponentName n) {
        connected = false;
        log("keep warm: disconnected, Android will restart it");
    }

    /** Android 8+: the binding will never come back (update, force stop, too many crashes). */
    @Override public void onBindingDied(ComponentName n) {
        unbind();
        log("keep warm: binding died, retrying");
        schedule(RETRY_MS);
    }

    /** Android 9+, not in the SDK we compile against. The process is kept all the same, so keep the binding. */
    public void onNullBinding(ComponentName n) {
        connected = true;
        log("keep warm: connected without a binder");
    }

    private void log(String s) {
        if (s.equals(last)) return;
        last = s;
        Log.i(Home.TAG, s);
    }
}
