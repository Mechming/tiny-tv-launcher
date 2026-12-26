package io.github.mechming.tinytv;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/** Ordering rules for app keys ("package/class"). Pure Java, so it runs in a plain JVM test. */
final class Order {
    private Order() {}

    private static final int LAST = 9;

    /** The saved order, followed by the installed keys it doesn't know yet. Missing apps keep their slot. */
    static List<String> merge(List<String> saved, List<String> installed) {
        LinkedHashSet<String> all = new LinkedHashSet<String>(saved);
        all.addAll(installed);
        return new ArrayList<String>(all);
    }

    /** The keys of order that are installed and not hidden. */
    static List<String> visible(List<String> order, Collection<String> installed, Collection<String> hidden) {
        List<String> out = new ArrayList<String>();
        for (String k : order) if (installed.contains(k) && !hidden.contains(k)) out.add(k);
        return out;
    }

    /** Moves key to newIndex (clamped) within visible; hidden and missing apps keep their slot in order. */
    static List<String> move(List<String> order, List<String> visible, String key, int newIndex) {
        List<String> moved = new ArrayList<String>(visible);
        if (!moved.remove(key)) return order;
        moved.add(Math.max(0, Math.min(newIndex, moved.size())), key);
        List<String> out = new ArrayList<String>(order);
        int next = 0;
        for (int i = 0; i < out.size(); i++) if (visible.contains(out.get(i))) out.set(i, moved.get(next++));
        return out;
    }

    /** Default order for the first run; the input order (by label) is kept within a rank. */
    static List<String> firstRun(List<String> installed) {
        List<String> out = new ArrayList<String>();
        for (int r = 0; r <= LAST; r++) for (String k : installed) if (rank(pkg(k)) == r) out.add(k);
        return out;
    }

    static boolean hiddenByDefault(String key) {
        String p = pkg(key);
        return p.equals("com.android.vending") || p.startsWith("org.droidtv.")
                && !p.equals("org.droidtv.zapster") && !p.equals("org.droidtv.contentexplorer");
    }

    private static String pkg(String key) { return key.substring(0, key.indexOf('/')); }

    private static int rank(String p) {
        if (p.equals("com.netflix.ninja")) return 0;
        if (p.contains(".zapster") || p.contains("livechannels") || p.contains("tv.live")) return 1;
        if (p.equals("com.amazon.amazonvideo.livingroom")) return 2;
        if (p.equals("de.swr.avp.ard.tv")) return 3;
        if (p.equals("com.zdf.android.mediathek")) return 4;
        if (p.equals("de.rtli.tvnow")) return 5;
        if (p.equals("com.google.android.youtube.tv")) return 6;
        if (p.equals("tv.arte.plus7")) return 7;
        if (p.equals("org.droidtv.contentexplorer")) return 8; // "Medien", Philips' media player
        return LAST;
    }
}
