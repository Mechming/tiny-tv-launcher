package io.github.mechming.tinytv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** Opens the home screen, and holds the little state the background parts share with the UI. */
final class Home {
    static final String TAG = "TinyTV";
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** True while one of our activities is in the foreground. Set in onResume/onPause. */
    static volatile boolean resumed;
    /** elapsedRealtime() of the last app the user started from the launcher. */
    static volatile long launchedAt;

    private Home() {}

    static void open(Context c) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        try {
            ResolveInfo r = c.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (r != null && c.getPackageName().equals(r.activityInfo.packageName)) i.setClass(c, HomeActivity.class);
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.w(TAG, "could not go home: " + e);
        }
    }

    /** Null while the user is still locked early in boot: Android 8+ throws instead of returning defaults. */
    static SharedPreferences settings(Context c) {
        try {
            return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        } catch (IllegalStateException e) {
            return null;
        }
    }
}
