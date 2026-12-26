package io.github.mechming.tinytv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.text.format.DateFormat;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Set;

/** Draws the whole home screen (clock, tiles, focus outline) and invalidates only the rectangles that change. */
final class TileView extends View {
    private static final int COLS = 6;
    private static final int BACKGROUND = 0xff101820, PLACEHOLDER = 0xff1b2733, TEXT = 0xffe6ebf0;
    private static final int FOCUSED = 0xffffffff, MOVING = 0xffffb300;

    private final HomeActivity home;
    private final Paint fill = new Paint(), line = new Paint(), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect clip = new Rect(), rect = new Rect(), clockRect = new Rect();
    private final ArrayList<Bitmap> banners = new ArrayList<>(); // same indexes as apps, null = not loaded yet
    private ArrayList<AppEntry> apps; // null until the first list arrives
    private GestureDetector gestures;
    private String clock = "";
    private int tileW, tileH, gap, margin, top, edge, rows = 1, topRow;
    int focus;
    boolean moving;

    TileView(HomeActivity home) {
        super(home);
        this.home = home;
        fill.setColor(PLACEHOLDER);
        line.setStyle(Paint.Style.STROKE);
        text.setColor(TEXT);
        setFocusable(true);
        setFocusableInTouchMode(true);
        // Android 8 would otherwise draw its own focus highlight over the whole view.
        if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        setSystemUiVisibility(SYSTEM_UI_FLAG_IMMERSIVE_STICKY | SYSTEM_UI_FLAG_FULLSCREEN | SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | SYSTEM_UI_FLAG_LAYOUT_STABLE | SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        describe();
    }

    static int tileWidth(int screenW) { return screenW * 272 / 1920; }

    static int tileHeight(int screenW) { return screenW * 153 / 1920; }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        tileW = tileWidth(w);
        tileH = tileHeight(w);
        gap = w * 32 / 1920;
        margin = (w - COLS * tileW - (COLS - 1) * gap) / 2;
        top = w * 170 / 1920;
        int stroke = Math.max(2, w * 6 / 1920);
        edge = stroke * 2; // the outline plus a gap of the same width, so that it shows up around white banners
        rows = Math.max(1, (h - top - edge + gap) / (tileH + gap));
        line.setStrokeWidth(stroke);
        int size = w * 48 / 1920;
        text.setTextSize(size);
        int baseline = w * 100 / 1920;
        clockRect.set(w - margin - size * 5, baseline - size, w - margin, baseline + size / 4);
        reveal();
    }

    @Override public boolean isOpaque() { return true; }

    @Override protected void onDraw(Canvas canvas) {
        canvas.getClipBounds(clip);
        canvas.drawColor(BACKGROUND);
        if (Rect.intersects(clip, clockRect)) {
            text.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(clock, clockRect.right, clockRect.top + text.getTextSize(), text);
        }
        for (int i = topRow * COLS, end = end(); i < end; i++) {
            place(i);
            if (!clip.intersects(rect.left - edge, rect.top - edge, rect.right + edge, rect.bottom + edge)) continue;
            Bitmap b = i < banners.size() ? banners.get(i) : null;
            if (b != null) canvas.drawBitmap(b, null, rect, null);
            else canvas.drawRect(rect, fill);
            if (i == focus) {
                float half = edge - line.getStrokeWidth() / 2;
                line.setColor(moving ? MOVING : FOCUSED);
                canvas.drawRect(rect.left - half, rect.top - half, rect.right + half, rect.bottom + half, line);
            }
        }
        if (count() == 0) {
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(getContext().getString(R.string.empty), margin, top + tileH / 2, text);
        }
    }

    /** One row of placeholders stands in until the real list is known. */
    private int count() { return apps == null ? COLS : apps.size(); }

    /** Index after the last tile on screen. */
    private int end() { return Math.min(count(), (topRow + rows) * COLS); }

    /** Puts the bounds of tile i into rect. */
    private void place(int i) {
        int x = margin + i % COLS * (tileW + gap), y = top + (i / COLS - topRow) * (tileH + gap);
        rect.set(x, y, x + tileW, y + tileH);
    }

    private void invalidateTile(int i) {
        place(i);
        invalidate(rect.left - edge, rect.top - edge, rect.right + edge, rect.bottom + edge);
    }

    private void invalidateGrid() { invalidate(0, top - edge, getWidth(), getHeight()); }

    /** Scrolls by whole rows until the focused tile is on screen; true if that changed anything. */
    private boolean reveal() {
        int row = focus / COLS, max = Math.max(0, (count() - 1) / COLS - rows + 1), old = topRow;
        topRow = Math.min(max, Math.max(row - rows + 1, Math.min(topRow, row)));
        return topRow != old;
    }

    private void describe() {
        AppEntry e = focused();
        setContentDescription(e == null ? getContext().getString(R.string.app_name) : e.label);
    }

    /** The focused app, or null while loading or when there are no visible apps. */
    AppEntry focused() { return apps == null || apps.isEmpty() ? null : apps.get(focus); }

    /**
     * Shows a new list, keeping the focus and the finished banners by app key.
     * Returns the apps that still need a banner: new ones and those of the given (updated) packages.
     */
    ArrayDeque<AppEntry> setApps(ArrayList<AppEntry> list, Set<String> updated) {
        AppEntry was = focused();
        String focusKey = was == null ? null : was.key();
        boolean same = apps != null && apps.size() == list.size();
        HashMap<String, Bitmap> old = new HashMap<>();
        for (int i = 0; i < banners.size(); i++) {
            String key = apps.get(i).key();
            old.put(key, banners.get(i));
            same = same && key.equals(list.get(i).key());
        }
        ArrayDeque<AppEntry> todo = new ArrayDeque<>();
        int to = Math.max(0, Math.min(focus, list.size() - 1));
        banners.clear();
        for (int i = 0; i < list.size(); i++) {
            AppEntry e = list.get(i);
            Bitmap b = old.get(e.key());
            banners.add(b);
            if (b == null || updated.contains(e.pkg)) todo.add(e);
            if (e.key().equals(focusKey)) to = i;
        }
        apps = list;
        focus = to;
        reveal();
        if (!same) invalidateGrid();
        describe();
        return todo;
    }

    void setBanner(AppEntry e, Bitmap b) {
        int i = apps.indexOf(e);
        if (i < 0) return;
        banners.set(i, b);
        if (i >= topRow * COLS && i < end()) invalidateTile(i);
    }

    void setMoving(boolean on) {
        moving = on;
        invalidateTile(focus);
    }

    /** Handles an arrow key: moves the focus, or in move mode the focused tile. */
    void step(int key) {
        int from = focus, to = target(key);
        if (moving && to != from) {
            apps.add(to, apps.remove(from));
            banners.add(to, banners.remove(from));
            if (from / COLS != to / COLS) { // everything in between shifts by one
                place(Math.min(from, to));
                int y = rect.top - edge;
                place(Math.max(from, to));
                invalidate(0, y, getWidth(), rect.bottom + edge);
            }
        }
        focusOn(to);
    }

    private int target(int key) {
        int n = count(), col = focus % COLS;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return col > 0 ? focus - 1 : focus;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return col < COLS - 1 && focus + 1 < n ? focus + 1 : focus;
            case KeyEvent.KEYCODE_DPAD_UP: return focus >= COLS ? focus - COLS : focus;
            default: return focus / COLS < (n - 1) / COLS ? Math.min(focus + COLS, n - 1) : focus;
        }
    }

    void focusOn(int i) {
        if (i == focus) return;
        invalidateTile(focus);
        focus = i;
        if (reveal()) invalidateGrid();
        else invalidateTile(i);
        describe();
    }

    /** Refreshes the clock if its text changed. */
    void tick() {
        String format = DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm a";
        String now = DateFormat.format(format, System.currentTimeMillis()).toString();
        if (now.equals(clock)) return;
        clock = now;
        invalidate(clockRect);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (gestures == null) gestures = new GestureDetector(getContext(), new Touch(this));
        return gestures.onTouchEvent(e);
    }

    static final class Touch extends GestureDetector.SimpleOnGestureListener {
        private final TileView view;

        Touch(TileView view) { this.view = view; }

        /** Focuses the touched tile and returns its app, or null if there is none. */
        private AppEntry hit(MotionEvent e) {
            for (int i = view.topRow * COLS, end = view.end(); i < end; i++) {
                view.place(i);
                if (!view.rect.contains((int) e.getX(), (int) e.getY())) continue;
                view.focusOn(i);
                return view.focused();
            }
            return null;
        }

        @Override public boolean onDown(MotionEvent e) { return true; }

        @Override public boolean onSingleTapUp(MotionEvent e) {
            if (view.moving) view.home.endMove();
            else view.home.launch(hit(e));
            return true;
        }

        @Override public void onLongPress(MotionEvent e) {
            if (!view.moving) view.home.openMenu(hit(e));
        }
    }
}
