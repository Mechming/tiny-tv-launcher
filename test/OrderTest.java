package io.github.mechming.tinytv;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Run: javac -d out src/.../Order.java test/OrderTest.java && java -cp out io.github.mechming.tinytv.OrderTest */
public final class OrderTest {
    private static final List<String> NONE = Collections.emptyList();
    private static int checks;

    private static List<String> l(String s) { return Arrays.asList(s.split(" ")); }

    private static void eq(String what, Object want, Object got) {
        if (!want.equals(got)) throw new AssertionError(what + ": want " + want + ", got " + got);
        checks++;
    }

    public static void main(String[] args) {
        eq("new app goes to the end", l("c a b"), Order.merge(l("c a"), l("a b c")));
        eq("several new apps keep label order", l("z a b"), Order.merge(l("z"), l("a b z")));

        List<String> saved = l("a gone b c");
        eq("missing app stays saved", saved, Order.merge(saved, l("a b c")));
        eq("missing app is not visible", l("a b c"), Order.visible(saved, l("a b c"), NONE));
        List<String> moved = Order.move(saved, l("a b c"), "a", 2);
        eq("missing app keeps its slot", l("b gone c a"), moved);
        eq("missing app returns to its slot", l("b gone c a"), Order.visible(moved, l("a b c gone"), NONE));

        eq("hidden app is not visible", l("a c"), Order.visible(l("a b c"), l("a b c"), l("b")));
        eq("hidden app keeps its slot", l("c b a"), Order.move(l("a b c"), l("a c"), "c", 0));

        List<String> abcd = l("a b c d");
        eq("move forwards", l("b c a d"), Order.move(abcd, abcd, "a", 2));
        eq("move backwards", l("a d b c"), Order.move(abcd, abcd, "d", 1));
        eq("move to the same place", abcd, Order.move(abcd, abcd, "b", 1));
        eq("move clamped high", l("a c d b"), Order.move(abcd, abcd, "b", 99));
        eq("move clamped low", l("c a b d"), Order.move(abcd, abcd, "c", -5));
        eq("move unknown key", abcd, Order.move(abcd, abcd, "x", 0));

        eq("first-run ranking",
                l("com.netflix.ninja/M org.droidtv.zapster/M com.amazon.amazonvideo.livingroom/M de.swr.avp.ard.tv/M"
                        + " com.zdf.android.mediathek/M de.rtli.tvnow/M com.google.android.youtube.tv/M tv.arte.plus7/M"
                        + " org.droidtv.contentexplorer/M aa.first/M zz.second/M"),
                Order.firstRun(l("aa.first/M org.droidtv.contentexplorer/M tv.arte.plus7/M com.google.android.youtube.tv/M de.rtli.tvnow/M"
                        + " com.zdf.android.mediathek/M de.swr.avp.ard.tv/M com.amazon.amazonvideo.livingroom/M"
                        + " org.droidtv.zapster/M com.netflix.ninja/M zz.second/M")));

        eq("Play Store hidden", true, Order.hiddenByDefault("com.android.vending/M"));
        eq("Philips extras hidden", true, Order.hiddenByDefault("org.droidtv.eum/M"));
        eq("live TV shown", false, Order.hiddenByDefault("org.droidtv.zapster/M"));
        eq("content explorer shown", false, Order.hiddenByDefault("org.droidtv.contentexplorer/M"));
        eq("other apps shown", false, Order.hiddenByDefault("com.netflix.ninja/M"));
        System.out.println("OrderTest: " + checks + " checks passed");
    }
}
