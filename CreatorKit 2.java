package cat.mewrm.creatorkit;

import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import cat.narezany.margyt.plugin.MargyPlugin;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Creator Kit 3 for MargyT: a hashtag cheat sheet.
 *
 * While the description of a video that is being posted is focused, a small "#"
 * button appears next to the field (see Where for how that field is recognised). A tap opens a sheet with hashtag groups, a long press opens settings.
 *
 * Rules the plugin keeps so that it does not get in the way of TikTok or of other plugins:
 *  - every hook and every listener is wrapped in try/catch (an exception would disable the plugin
 *    or, inside a listener, crash TikTok);
 *  - it only ever adds ONE view and ONE focus/layout listener, and removes them on pause and stop;
 *  - it never replaces somebody else's listener, never takes focus, never consumes touches;
 *  - it does not touch TikTok's own classes, uses no network, and stores data only in its own prefs;
 *  - the button is moved with translation (no re-layout of TikTok's views) and steps away
 *    from the focused field so it never covers what you type.
 */
public class CreatorKit extends MargyPlugin {

    static final String VERSION = "3.0.0";
    private static final String TAG = "CreatorKit";
    private static final String CHIP_TAG = "mewrm.creatorkit.chip";

    private Store store;
    private Activity host;
    private ViewGroup content;
    private TextView chip;
    private ViewTreeObserver observed;
    private ViewTreeObserver.OnGlobalFocusChangeListener focusListener;
    private ViewTreeObserver.OnGlobalLayoutListener layoutListener;
    private WeakReference<EditText> field = new WeakReference<EditText>(null);
    private Sheet sheet;
    private final java.util.WeakHashMap<EditText, Where.Verdict> verdicts = new java.util.WeakHashMap<EditText, Where.Verdict>();
    private android.os.Handler main;
    private boolean layoutWatching;
    private boolean trailingPending;
    private long lastLayoutAt;
    private final Runnable trailing = new Runnable() {
        @Override
        public void run() {
            try {
                trailingPending = false;
                lastLayoutAt = android.os.SystemClock.uptimeMillis();
                if (chip != null) reposition();
            } catch (Throwable t) {
                fail("trailing", t);
            }
        }
    };
    static CreatorKit self;
    private int lastX = Integer.MIN_VALUE;
    private int lastY = Integer.MIN_VALUE;

    // ---- static helpers used by the sheet ----------------------------------

    static void fail(String where, Throwable t) {
        Bridge.error(where, t);
        try {
            Log.w(TAG, where + ": " + t);
        } catch (Throwable ignored) {
            // nothing sensible left to do
        }
    }

    static View.OnClickListener click(final Runnable r) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    r.run();
                } catch (Throwable t) {
                    fail("click", t);
                }
            }
        };
    }

    static View.OnLongClickListener longClick(final Runnable r) {
        return new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                try {
                    r.run();
                } catch (Throwable t) {
                    fail("longClick", t);
                }
                return true;
            }
        };
    }

    // ---- hooks -------------------------------------------------------------

    @Override
    public void onStart(Context c) {
        try {
            self = this;
            main = new android.os.Handler(android.os.Looper.getMainLooper());
            if (c != null) {
                Context ac = c.getApplicationContext() != null ? c.getApplicationContext() : c;
                store = new Store(ac);
                Bridge.init(ac);
                Bridge.force(store.forceLite());
            }
        } catch (Throwable t) {
            fail("onStart", t);
        }
    }

    @Override
    public void onActivityResumed(Activity a) {
        try {
            detach();
            if (a == null || a.isFinishing() || Bridge.broken()) return;
            if (store == null) store = new Store(a.getApplicationContext() != null ? a.getApplicationContext() : a);
            attach(a);
        } catch (Throwable t) {
            fail("onActivityResumed", t);
            try {
                detach();
            } catch (Throwable ignored) {
                // give up quietly
            }
        }
    }

    @Override
    public void onActivityPaused(Activity a) {
        try {
            detach();
        } catch (Throwable t) {
            fail("onActivityPaused", t);
        }
    }

    @Override
    public void onStop() {
        try {
            detach();
        } catch (Throwable t) {
            fail("onStop", t);
        }
    }

    // ---- attach / detach ---------------------------------------------------

    private void attach(Activity a) {
        View root = a.findViewById(android.R.id.content);
        if (!(root instanceof FrameLayout)) return; // we only add into a FrameLayout
        host = a;
        content = (ViewGroup) root;
        removeStrayChips(content);

        observed = a.getWindow().getDecorView().getViewTreeObserver();
        focusListener = new ViewTreeObserver.OnGlobalFocusChangeListener() {
            @Override
            public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                try {
                    onFocus(newFocus);
                } catch (Throwable t) {
                    fail("focus", t);
                }
            }
        };
        layoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                try {
                    onLayoutPass();
                } catch (Throwable t) {
                    fail("layout", t);
                }
            }
        };
        // Only the focus listener is on for the whole time the screen is open (it fires when focus moves, which is rare).
        // The layout listener, which fires on every layout pass of the whole window, is on only while the "#" button is shown.
        observed.addOnGlobalFocusChangeListener(focusListener);

        onFocus(a.getCurrentFocus());
    }

    /** Layout passes come often; the button is moved at most every 70 ms (250 ms when the app is struggling), with one last move after the burst. */
    private void onLayoutPass() {
        if (chip == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        long gap = Bridge.lite() ? 250L : 70L;
        if (now - lastLayoutAt >= gap) {
            lastLayoutAt = now;
            reposition();
        } else if (!trailingPending && main != null) {
            trailingPending = true;
            main.postDelayed(trailing, gap);
        }
    }

    private void watchLayout() {
        ViewTreeObserver o = observed;
        if (layoutWatching || o == null || layoutListener == null) return;
        try {
            if (o.isAlive()) {
                o.addOnGlobalLayoutListener(layoutListener);
                layoutWatching = true;
            }
        } catch (Throwable t) {
            fail("watchLayout", t);
        }
    }

    private void unwatchLayout() {
        ViewTreeObserver o = observed;
        if (!layoutWatching) return;
        layoutWatching = false;
        try {
            if (main != null) main.removeCallbacks(trailing);
            trailingPending = false;
            if (o != null && o.isAlive() && layoutListener != null) o.removeOnGlobalLayoutListener(layoutListener);
        } catch (Throwable t) {
            fail("unwatchLayout", t);
        }
    }

    private void detach() {
        hideChip();
        verdicts.clear();
        Sheet s = sheet;
        sheet = null;
        if (s != null) s.dismiss();
        ViewTreeObserver o = observed;
        unwatchLayout();
        observed = null;
        if (o != null) {
            try {
                if (o.isAlive()) {
                    if (focusListener != null) o.removeOnGlobalFocusChangeListener(focusListener);
                    if (layoutListener != null) o.removeOnGlobalLayoutListener(layoutListener);
                }
            } catch (Throwable t) {
                fail("unlisten", t);
            }
        }
        focusListener = null;
        layoutListener = null;
        host = null;
        content = null;
        field = new WeakReference<EditText>(null);
    }

    private static void removeStrayChips(ViewGroup root) {
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View v = root.getChildAt(i);
            if (CHIP_TAG.equals(v.getTag())) root.removeViewAt(i);
        }
    }

    // ---- focus -------------------------------------------------------------

    private void onFocus(View now) {
        if (host == null || Bridge.broken()) return;
        if (now instanceof EditText && eligible((EditText) now)) {
            EditText f = (EditText) now;
            EditText prev = field.get();
            field = new WeakReference<EditText>(f);
            if (chip == null) showChip();
            else if (prev != f) reposition();
        } else {
            hideChip();
        }
    }

    /** True for the description of a video (or, if the person chose so, for more fields). The verdict for a field is kept. */
    private boolean eligible(EditText f) {
        if (!f.isShown() || !f.isEnabled()) return false;
        int mode = store == null ? Store.SCOPE_POST : store.scope();
        Where.Verdict v = verdicts.get(f);
        if (v == null) {
            long t0 = System.nanoTime();
            v = Where.judge(host, f, mode);
            verdicts.put(f, v);
            Bridge.timed(System.nanoTime() - t0);
        }
        return v.ok;
    }

    // ---- the "#" button ----------------------------------------------------

    private int sizeDp() {
        int s = store == null ? 1 : store.size();
        return s == 0 ? 36 : (s == 2 ? 52 : 44);
    }

    private void showChip() {
        Activity a = host;
        ViewGroup root = content;
        if (a == null || root == null || store == null) return;
        hideChip();

        Look look = new Look(a, store);
        int size = look.dp(sizeDp());

        TextView b = new TextView(a);
        b.setText("#");
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeDp() * 0.46f);
        b.setTextColor(look.onAccent);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setTag(CHIP_TAG);
        b.setClickable(true);
        b.setContentDescription("Хештеги");
        int dim = store.dim();
        b.setAlpha(dim == 0 ? 1f : (dim == 1 ? 0.82f : 0.62f));
        b.setBackground(chipBackground(look, size));
        if (look.style == Store.STYLE_FLUENT) b.setElevation(0f);
        else b.setElevation(look.dp(look.style == Store.STYLE_GLASS ? 4 : 6));
        b.setOnClickListener(click(new Runnable() {
            @Override
            public void run() {
                openSheet(false);
            }
        }));
        b.setOnLongClickListener(longClick(new Runnable() {
            @Override
            public void run() {
                openSheet(true);
            }
        }));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.START);
        b.setVisibility(View.INVISIBLE); // shown after the first reposition, so it never flashes in a wrong place
        lastX = Integer.MIN_VALUE;
        lastY = Integer.MIN_VALUE;
        chip = b;
        root.addView(b, lp);
        watchLayout();
        reposition();
    }

    private android.graphics.drawable.GradientDrawable chipBackground(Look look, int size) {
        if (look.style == Store.STYLE_GLASS) {
            return look.box(Look.alpha(look.accent, 0xDD), size / 2f, true);
        }
        if (look.style == Store.STYLE_FLUENT) {
            return look.box(look.accent, look.rChip, true);
        }
        return look.box(look.accent, size * 0.34f, false);
    }

    private void hideChip() {
        View c = chip;
        chip = null;
        unwatchLayout();
        if (c != null) {
            try {
                if (c.getParent() instanceof ViewGroup) ((ViewGroup) c.getParent()).removeView(c);
            } catch (Throwable t) {
                fail("removeChip", t);
            }
        }
    }

    // ---- placement ---------------------------------------------------------

    private void reposition() {
        TextView c = chip;
        ViewGroup root = content;
        Activity a = host;
        EditText f = field.get();
        if (c == null || root == null || a == null || store == null) return;
        if (f == null || !f.isAttachedToWindow() || !f.isShown()) {
            hideChip();
            return;
        }
        int rw = root.getWidth();
        int rh = root.getHeight();
        if (rw <= 0 || rh <= 0) return;

        float density = a.getResources().getDisplayMetrics().density;
        int size = c.getLayoutParams().width;
        int m = Math.round(8 * density);
        int gap = Math.round(6 * density);

        int[] rl = new int[2];
        int[] fl = new int[2];
        root.getLocationInWindow(rl);
        f.getLocationInWindow(fl);
        int fx = fl[0] - rl[0];
        int fy = fl[1] - rl[1];
        int fw = f.getWidth();
        int fh = f.getHeight();

        int topLimit = Math.max(0, systemBar(a, "status_bar_height") - rl[1]) + m;
        int screenH = a.getResources().getDisplayMetrics().heightPixels;
        int bottomLimit = rh - m;
        if (rl[1] + rh >= screenH - 2) bottomLimit -= systemBar(a, "navigation_bar_height");

        int place = store.place();
        int x;
        int y;
        if (place == Store.PLACE_TOP) {
            x = rw - size - m;
            y = topLimit;
        } else if (place == Store.PLACE_BOTTOM) {
            x = rw - size - m;
            y = bottomLimit - size;
        } else {
            x = fx + fw - size - m;
            y = fy - size - gap;
        }

        // step away from the field so the button never covers what is being typed
        boolean overlaps = x < fx + fw && x + size > fx && y < fy + fh && y + size > fy;
        if (overlaps || place == Store.PLACE_FIELD) {
            int above = fy - size - gap;
            int below = fy + fh + gap;
            if (above >= topLimit) y = above;
            else if (below + size <= bottomLimit) y = below;
            else {
                // no room above or below: sit in the field's own corner, inside its padding
                y = Math.max(topLimit, fy + gap);
            }
        }
        x = Math.max(m, Math.min(rw - size - m, x));
        y = Math.max(0, Math.min(rh - size, y));

        if (x != lastX || y != lastY) {
            lastX = x;
            lastY = y;
            c.setTranslationX(x);
            c.setTranslationY(y);
        }
        if (c.getVisibility() != View.VISIBLE) c.setVisibility(View.VISIBLE);
    }

    private static int systemBar(Activity a, String name) {
        try {
            Resources r = a.getResources();
            int id = r.getIdentifier(name, "dimen", "android");
            return id > 0 ? r.getDimensionPixelSize(id) : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ---- sheet -------------------------------------------------------------

    /** SafeNet asked (through the shared board) to open the settings; the "#" button may not be on screen in this field. */
    static void fromBridge() {
        final CreatorKit k = self;
        if (k == null || k.main == null) return;
        k.main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    k.openSettingsNow();
                } catch (Throwable t) {
                    fail("fromBridge", t);
                }
            }
        });
    }

    private void openSettingsNow() {
        Activity a = host;
        if (a == null || a.isFinishing() || store == null) return;
        if (sheet != null && sheet.isShowing()) return;
        Sheet s = new Sheet(a, store, null, true);
        s.onClose(new Runnable() {
            @Override
            public void run() {
                verdicts.clear();
                Bridge.force(store.forceLite());
                if (host != null && chip != null) showChip();
            }
        });
        sheet = s;
        s.show();
    }

    private void openSheet(boolean settings) {
        Activity a = host;
        if (a == null || a.isFinishing() || store == null) return;
        if (sheet != null && sheet.isShowing()) return;
        Sheet s = new Sheet(a, store, field.get(), settings);
        s.onClose(new Runnable() {
            @Override
            public void run() {
                // settings may have changed: judge the fields again and redraw the button in the new look
                verdicts.clear();
                if (store != null) Bridge.force(store.forceLite());
                if (host != null && chip != null) showChip();
            }
        });
        sheet = s;
        s.show();
    }
}
