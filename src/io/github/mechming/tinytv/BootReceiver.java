package io.github.mechming.tinytv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Goes home once after a cold boot, because the firmware starts live TV instead.
 * BOOT_COMPLETED is deliberately not used: it arrives up to a minute later and would pull people out of an app they
 * already opened.
 * Also goes home after an update of this app: meanwhile Android falls back to another home app, and if that one hangs,
 * even the HOME button no longer works.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) Home.open(c);
    }
}
