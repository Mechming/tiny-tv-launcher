package io.github.mechming.tinytv;

import android.content.ComponentName;

/** One launchable app. */
final class AppEntry {
    final String pkg, cls, label;

    AppEntry(String pkg, String cls, String label) { this.pkg = pkg; this.cls = cls; this.label = label; }

    /** Stable id used for ordering, hiding and the banner cache. */
    String key() { return pkg + "/" + cls; }

    ComponentName component() { return new ComponentName(pkg, cls); }
}
