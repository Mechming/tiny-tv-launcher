package io.github.mechming.tinytv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * Goes home after standby, because the firmware starts live TV on every wake. It does so up to about a second after
 * the screen comes on, so we wait for it, and check once more in case it was slower than usual.
 * Everything here runs on the main thread.
 */
final class ScreenReceiver extends BroadcastReceiver implements Runnable {
    private static final long FIRST_MS = 1200, SECOND_MS = 1500;

    private final Context app;
    private final PowerManager power;
    private long offAt; // elapsedRealtime() when the screen went off, 0 while it is on
    private long offUptime; // the same moment on the clock that stops during deep sleep
    private long onAt;
    private boolean second;

    private ScreenReceiver(Context app) {
        this.app = app;
        power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        // Our process may have been restarted during standby.
        if (!power.isInteractive()) screenOff();
    }

    private void screenOff() {
        offAt = SystemClock.elapsedRealtime();
        offUptime = SystemClock.uptimeMillis();
    }

    static void start(Context app) {
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.setPriority(999); // delivered one receiver at a time, which takes over a second on a slow TV
        app.registerReceiver(new ScreenReceiver(app), f);
    }

    @Override public void onReceive(Context c, Intent i) {
        long now = SystemClock.elapsedRealtime();
        if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
            Home.MAIN.removeCallbacks(this);
            screenOff();
        } else if (offAt != 0) {
            long slept = now - offAt, deep = slept - (SystemClock.uptimeMillis() - offUptime);
            if (deep > 1000) KeepWarm.refresh();
            offAt = 0;
            SharedPreferences s = Home.settings(app);
            if (s != null && !s.getBoolean("home_on_wake", true)) return;
            Log.i(Home.TAG, "screen on after " + slept / 1000 + " s (" + deep / 1000 + " s deep sleep), going home");
            onAt = now;
            second = false;
            Home.MAIN.removeCallbacks(this);
            Home.MAIN.postDelayed(this, FIRST_MS);
        }
    }

    @Override public void run() {
        // The SCREEN_OFF broadcast can lag behind the screen itself, so ask. Never pull people out of an app they just opened.
        if (!power.isInteractive() || Home.launchedAt >= onAt) return;
        if (!second) {
            second = true;
            Home.open(app);
            Home.MAIN.postDelayed(this, SECOND_MS);
        } else if (!Home.resumed) {
            Home.open(app);
        }
    }
}
