package cat.mewrm.safe;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;

/**
 * Colours and shapes for one of the three margy t styles (Material 3, Liquid Glass, Fluent),
 * in light, dark or AMOLED, around one accent colour. A new Look is cheap and is made
 * whenever something is about to be drawn, so a change in the settings shows at once.
 */
final class Look {
    static final int FALLBACK_ACCENT = 0xFFE0806F;

    final float density;
    final int style;
    final boolean dark;
    final int bg, surface, card, chip, text, sub, accent, onAccent, outline;
    final float rSheet, rCard, rChip, rButton;
    final String accentSource;
    final String styleSource;
    private final boolean hasStroke;

    Look(Activity a, Store s) {
        density = a.getResources().getDisplayMetrics().density;
        Margy m = Margy.read(a);

        int night = a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean sysDark = night == Configuration.UI_MODE_NIGHT_YES;
        int theme = s.theme();
        boolean d;
        boolean amoled;
        if (theme == Store.THEME_DARK) {
            d = true;
            amoled = false;
        } else if (theme == Store.THEME_LIGHT) {
            d = false;
            amoled = false;
        } else if (theme == Store.THEME_AMOLED) {
            d = true;
            amoled = true;
        } else {
            d = sysDark;
            amoled = d && m.amoled == 1;
        }
        dark = d;

        int acc = s.accent();
        String src = "выбран тобой";
        if (acc == 0) {
            acc = m.accent;
            src = "margy t";
        }
        if (acc == 0) {
            acc = systemAccent(a, d);
            src = "цвета телефона";
        }
        if (acc == 0) {
            acc = FALLBACK_ACCENT;
            src = "по умолчанию";
        }
        accentSource = src;

        int st = s.style();
        String ssrc = "выбран тобой";
        if (st == Store.STYLE_AUTO) {
            st = m.style;
            ssrc = "margy t";
        }
        if (st == 0) {
            st = Store.STYLE_M3;
            ssrc = "по умолчанию";
        }
        style = st;
        styleSource = ssrc;

        bg = d ? (amoled ? 0xFF000000 : 0xFF171312) : 0xFFFFF8F6;
        text = d ? 0xFFEDE0DC : 0xFF201A19;
        sub = d ? 0xFFB9ACA8 : 0xFF6E605C;
        accent = withContrast(acc, bg, d);
        onAccent = luminance(accent) > 0.45f ? 0xFF1A1110 : 0xFFFFFFFF;

        float dp = density;
        float rf = s.round() == 0 ? 0.72f : (s.round() == 2 ? 1.3f : 1f);
        int gl = s.glass();
        if (st == Store.STYLE_GLASS) {
            int base = mix(bg, accent, d ? 0.10f : 0.06f);
            surface = tune(alpha(base, d ? 0xC8 : 0xD8), gl);
            card = d ? 0x2EFFFFFF : 0x99FFFFFF;
            chip = d ? 0x38FFFFFF : 0xB3FFFFFF;
            outline = d ? 0x50FFFFFF : 0xB0FFFFFF;
            rSheet = 32 * dp * rf;
            rCard = 24 * dp * rf;
            rChip = 18 * dp * rf;
            rButton = 24 * dp * rf;
            hasStroke = true;
        } else if (st == Store.STYLE_FLUENT) {
            int base = mix(bg, d ? 0xFFFFFFFF : 0xFF000000, 0.04f);
            surface = tune(alpha(base, 0xF6), gl);
            card = mix(base, text, 0.07f);
            chip = mix(base, text, 0.11f);
            outline = mix(base, text, 0.20f);
            rSheet = 12 * dp * rf;
            rCard = 8 * dp * rf;
            rChip = 6 * dp * rf;
            rButton = 6 * dp * rf;
            hasStroke = true;
        } else {
            surface = tune(alpha(mix(bg, accent, d ? 0.09f : 0.06f), 0xF8), gl);
            card = mix(bg, accent, d ? 0.15f : 0.11f);
            chip = mix(bg, accent, d ? 0.21f : 0.16f);
            outline = 0;
            rSheet = 28 * dp * rf;
            rCard = 20 * dp * rf;
            rChip = 10 * dp * rf;
            rButton = 22 * dp * rf;
            hasStroke = false;
        }
    }

    /** Window transparency level: 0 = clearer, 1 = as designed, 2 = solid. */
    private static int tune(int c, int level) {
        int a = c >>> 24;
        if (level == 0) a = Math.max(0x99, a * 80 / 100);
        else if (level == 2) a = 0xFF;
        return (c & 0x00FFFFFF) | (a << 24);
    }

    String styleName() {
        if (style == Store.STYLE_GLASS) return "Liquid Glass";
        if (style == Store.STYLE_FLUENT) return "Fluent";
        return "Material 3";
    }

    int dp(float v) {
        return Math.round(v * density);
    }

    /** A rounded rectangle; with an outline for the Glass and Fluent styles. */
    GradientDrawable box(int fill, float radius, boolean outlined) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (outlined && hasStroke) g.setStroke(Math.max(1, Math.round(density)), outline);
        return g;
    }

    /** The background of a sheet: rounded on top; a soft light edge for Glass. */
    GradientDrawable sheetBg() {
        GradientDrawable g;
        if (style == Store.STYLE_GLASS) {
            int top = mix(surface, 0xFFFFFFFF, 0.10f);
            g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, surface});
        } else {
            g = new GradientDrawable();
            g.setColor(surface);
        }
        g.setCornerRadii(new float[]{rSheet, rSheet, rSheet, rSheet, 0, 0, 0, 0});
        if (hasStroke) g.setStroke(Math.max(1, Math.round(density)), outline);
        return g;
    }

    /** The background of a small centred dialog: rounded on all sides. */
    GradientDrawable dialogBg() {
        GradientDrawable g = box(mix(surface, bg, 0.5f) | 0xF0000000, rSheet * 0.8f, true);
        return g;
    }

    GradientDrawable circle(int fill, int ring, int ringWidth) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        if (ringWidth > 0) g.setStroke(ringWidth, ring);
        return g;
    }

    // ---- colour helpers ----------------------------------------------------

    static int alpha(int c, int a) {
        return (c & 0x00FFFFFF) | (a << 24);
    }

    static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bgc = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = Math.round(ar + (br - ar) * t);
        int g = Math.round(ag + (bgc - ag) * t);
        int bl = Math.round(ab + (bb - ab) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static float luminance(int c) {
        double r = lin(((c >> 16) & 0xFF) / 255.0);
        double g = lin(((c >> 8) & 0xFF) / 255.0);
        double b = lin((c & 0xFF) / 255.0);
        return (float) (0.2126 * r + 0.7152 * g + 0.0722 * b);
    }

    private static double lin(double v) {
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Makes the accent readable on the background by nudging it toward white or black. */
    private static int withContrast(int acc, int bg, boolean dark) {
        int c = 0xFF000000 | acc;
        for (int i = 0; i < 8; i++) {
            float l1 = Math.max(luminance(c), luminance(bg)) + 0.05f;
            float l2 = Math.min(luminance(c), luminance(bg)) + 0.05f;
            if (l1 / l2 >= 2.6f) break;
            c = mix(c, dark ? 0xFFFFFFFF : 0xFF000000, 0.15f);
        }
        return c;
    }

    private static int systemAccent(Activity a, boolean dark) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                int id = dark ? android.R.color.system_accent1_300 : android.R.color.system_accent1_600;
                return 0xFF000000 | a.getResources().getColor(id, a.getTheme());
            } catch (Throwable t) {
                return 0;
            }
        }
        return 0;
    }
}
