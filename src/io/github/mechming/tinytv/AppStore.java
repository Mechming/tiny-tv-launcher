package io.github.mechming.tinytv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Installed apps, their saved order, and their banners. UI thread only, except banner(). */
final class AppStore {
    private static final int TILE = 0xff26323f;

    private final Context context;
    /** Installed apps by key, sorted by label; null = needs a scan. */
    private Map<String, AppEntry> apps;
    private List<String> order;
    private Set<String> hidden;

    private final Object bannerLock = new Object();
    /** Reused for cache files; released by trim(). */
    private volatile byte[] scratch;
    private volatile boolean missed;

    AppStore(Context c) { context = c.getApplicationContext(); }

    List<AppEntry> visible() {
        load();
        List<AppEntry> out = new ArrayList<AppEntry>();
        for (String k : Order.visible(order, apps.keySet(), hidden)) out.add(apps.get(k));
        return out;
    }

    List<AppEntry> hidden() {
        load();
        List<AppEntry> out = new ArrayList<AppEntry>();
        for (AppEntry e : apps.values()) if (hidden.contains(e.key())) out.add(e);
        return out;
    }

    void move(String key, int newIndex) {
        load();
        order = Order.move(order, Order.visible(order, apps.keySet(), hidden), key, newIndex);
        save();
    }

    void hide(String key) {
        load();
        hidden.add(key);
        save();
    }

    void show(String key) {
        load();
        if (!hidden.remove(key)) return;
        order.remove(key);
        order.add(key);
        save();
    }

    /** Installed packages changed: rescan on the next call. */
    void invalidate() { apps = null; }

    private void load() {
        if (apps != null) return;
        PackageManager pm = context.getPackageManager();
        Set<String> skip = new HashSet<String>();
        skip.add(context.getPackageName());
        // Negative priority = Android's own fallback, which can live in the settings app.
        for (ResolveInfo r : query(pm, Intent.CATEGORY_HOME)) if (r.priority >= 0) skip.add(r.activityInfo.packageName);
        List<AppEntry> found = new ArrayList<AppEntry>();
        for (ResolveInfo r : query(pm, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
            ActivityInfo a = r.activityInfo;
            if (!skip.contains(a.packageName)) found.add(new AppEntry(a.packageName, a.name, r.loadLabel(pm).toString()));
        }
        Collections.sort(found, new ByLabel());
        apps = new LinkedHashMap<String, AppEntry>();
        for (AppEntry e : found) apps.put(e.key(), e);

        List<String> installed = new ArrayList<String>(apps.keySet());
        SharedPreferences p = prefs();
        hidden = new HashSet<String>(p.getStringSet("hidden", Collections.<String>emptySet()));
        String saved = p.getString("order", null);
        if (saved == null) {
            order = Order.firstRun(installed);
            for (String k : installed) if (Order.hiddenByDefault(k)) hidden.add(k);
            if (!installed.isEmpty()) save();
        } else {
            List<String> old = Arrays.asList(saved.split("\n"));
            order = Order.merge(old, installed);
            if (!order.equals(old)) save();
        }
    }

    private static List<ResolveInfo> query(PackageManager pm, String category) {
        return pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0);
    }

    private SharedPreferences prefs() { return context.getSharedPreferences("apps", Context.MODE_PRIVATE); }

    private void save() {
        prefs().edit().putString("order", TextUtils.join("\n", order)).putStringSet("hidden", hidden).apply();
    }

    /** Comparator of Object, because D8 crashes on the bridge method a Comparator of AppEntry would need. */
    static final class ByLabel implements Comparator<Object> {
        @Override public int compare(Object x, Object y) {
            AppEntry a = (AppEntry) x, b = (AppEntry) y;
            int c = a.label.compareToIgnoreCase(b.label);
            return c != 0 ? c : a.key().compareTo(b.key());
        }
    }

    // ---- banners ----

    /** The app's banner as an RGB_565 bitmap of exactly w x h. Slow on a cache miss; safe on a background thread. */
    Bitmap banner(AppEntry e, int w, int h) {
        synchronized (bannerLock) {
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            long updated;
            try {
                updated = context.getPackageManager().getPackageInfo(e.pkg, 0).lastUpdateTime;
            } catch (PackageManager.NameNotFoundException gone) {
                out.eraseColor(TILE);
                return out;
            }
            String id = hash(e.key()) + "-", version = id + updated + "-";
            File dir = context.getCacheDir(), file = new File(dir, version + w + "x" + h);
            if (read(file, out)) return out;
            boolean drawn = render(e, out);
            missed = true;
            if (drawn) {
                String[] names = dir.list();
                if (names != null) for (String n : names) {
                    if (n.startsWith(id) && !n.startsWith(version)) new File(dir, n).delete();
                }
                write(new File(dir, id + "tmp"), file, out);
            }
            return out;
        }
    }

    /** Frees what cache misses left behind (source drawables, other apps' resources). Call after the first frame. */
    void trim() {
        scratch = null;
        if (!missed) return;
        missed = false;
        System.gc();
        System.runFinalization();
        System.gc();
    }

    private boolean render(AppEntry e, Bitmap out) {
        int w = out.getWidth(), h = out.getHeight(), icon = Math.round(h * 0.6f);
        Canvas c = new Canvas(out);
        c.drawColor(TILE);
        try {
            ActivityInfo a = context.getPackageManager().getActivityInfo(e.component(), 0);
            Resources r = context.createPackageContext(e.pkg, 0).getResources();
            return draw(c, r, a.banner, w, h, true)
                    || draw(c, r, a.applicationInfo.banner, w, h, true)
                    || draw(c, r, a.getIconResource(), icon, icon, false);
        } catch (PackageManager.NameNotFoundException gone) {
            return false;
        }
    }

    /** Draws resource id in the middle of c, scaled to cover or to fit tw x th. */
    private static boolean draw(Canvas c, Resources r, int id, int tw, int th, boolean cover) {
        if (id == 0) return false;
        try {
            // Decode plain images ourselves: subsampled, and ours alone, so recycle() frees them right away.
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(r, id, o);
            if (o.outWidth > 0 && o.outHeight > 0) {
                float s = scale(o.outWidth, o.outHeight, tw, th, cover);
                RectF to = centred(c, o.outWidth * s, o.outHeight * s);
                o.inJustDecodeBounds = false;
                o.inSampleSize = 1;
                while (s * o.inSampleSize * 2 <= 1) o.inSampleSize *= 2;
                Bitmap b = BitmapFactory.decodeResource(r, id, o);
                if (b != null) {
                    c.drawBitmap(b, null, to, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG));
                    b.recycle();
                    return true;
                }
            }
            // XML drawables (vector, adaptive, layers). Not recycled: their bitmaps may be shared.
            Drawable d = r.getDrawable(id, null);
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) { iw = tw; ih = th; }
            float s = scale(iw, ih, tw, th, cover);
            RectF to = centred(c, iw * s, ih * s);
            d.setBounds(Math.round(to.left), Math.round(to.top), Math.round(to.right), Math.round(to.bottom));
            d.draw(c);
            return true;
        } catch (RuntimeException broken) {
            return false;
        } catch (OutOfMemoryError tooBig) {
            return false;
        }
    }

    private static float scale(int iw, int ih, int tw, int th, boolean cover) {
        float x = (float) tw / iw, y = (float) th / ih;
        return cover ? Math.max(x, y) : Math.min(x, y);
    }

    private static RectF centred(Canvas c, float w, float h) {
        float x = (c.getWidth() - w) / 2, y = (c.getHeight() - h) / 2;
        return new RectF(x, y, x + w, y + h);
    }

    /** 64-bit FNV-1a: a file name that is safe and unique enough for a few dozen apps. */
    private static String hash(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) h = (h ^ s.charAt(i)) * 0x100000001b3L;
        return Long.toHexString(h);
    }

    private byte[] buffer(int n) {
        byte[] b = scratch;
        if (b == null || b.length < n) scratch = b = new byte[n];
        return b;
    }

    private boolean read(File f, Bitmap b) {
        int n = b.getByteCount();
        if (f.length() != n) return false;
        byte[] a = buffer(n);
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            in.readFully(a, 0, n);
        } catch (IOException e) {
            return false;
        }
        b.copyPixelsFromBuffer(ByteBuffer.wrap(a, 0, n));
        return true;
    }

    /** Writes through a temporary file, so a half-written cache file is never used. */
    private void write(File tmp, File f, Bitmap b) {
        int n = b.getByteCount();
        byte[] a = buffer(n);
        b.copyPixelsToBuffer(ByteBuffer.wrap(a, 0, n));
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(a, 0, n);
        } catch (IOException e) {
            tmp.delete();
            return;
        }
        tmp.renameTo(f);
    }
}
