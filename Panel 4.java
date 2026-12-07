package cat.mewrm.safe;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/** The bottom sheet of the plugin. Pages: main, restore list, file and exchange, which files to protect, options, "settings lost". */
final class Panel {
    static final int MAIN = 0, RESTORE = 1, FILES = 2, OPTIONS = 3, LOST = 4, SHARE = 5, PLUGINS = 6;

    private interface Pick {
        void on(int index);
    }

    private interface Ok {
        boolean run();
    }

    private interface Flag {
        void set(boolean on);
    }

    private static final int[] SWATCHES = {
        0xFFE0806F, 0xFFFF9A3C, 0xFFF2C14E, 0xFF8FD1B1, 0xFF4DB6AC,
        0xFF5AA9FF, 0xFFB79CFF, 0xFFFF7EB6, 0xFFFF5A5F,
    };

    private final Activity a;
    private final SafeNet owner;
    private final Store store;
    private final Backup backup;
    private Look look;
    private Dialog dialog;
    private FrameLayout holder;
    private int page;
    private ScrollView scroll;
    private int scrollY;
    private String fileQuery = "";
    private long cacheBytes = -1;
    private String pendingText = "";
    private TextView cacheLine;
    private LinearLayout fileList;

    private Backup.Info lostInfo;
    private int lostMissing;
    private int lostTotal;

    Panel(Activity a, SafeNet owner, int page) {
        this.a = a;
        this.owner = owner;
        this.store = owner.store();
        this.backup = owner.backup();
        this.page = page;
    }

    void setLost(Backup.Info in, int missing, int total) {
        lostInfo = in;
        lostMissing = missing;
        lostTotal = total;
    }

    boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    void show() {
        if (a.isFinishing()) return;
        dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        holder = new FrameLayout(a);
        dialog.setContentView(holder);
        dialog.setCanceledOnTouchOutside(true);
        render();
        dialog.show();
    }

    void dismiss() {
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (Throwable t) {
            SafeNet.fail("panel.dismiss", t);
        }
        dialog = null;
    }

    // ---- rendering ---------------------------------------------------------

    private void go(int p) {
        page = p;
        scrollY = 0;
        render();
    }

    private void render() {
        look = new Look(a, store);
        holder.removeAllViews();
        View v;
        if (page == RESTORE) v = buildRestore();
        else if (page == FILES) v = buildFiles();
        else if (page == OPTIONS) v = buildOptions();
        else if (page == LOST) v = buildLost();
        else if (page == SHARE) v = buildShare();
        else if (page == PLUGINS) v = buildPlugins();
        else v = buildMain();
        holder.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        styleWindow();
    }

    private void rerender() {
        scrollY = scroll == null ? 0 : scroll.getScrollY();
        render();
    }

    private void styleWindow() {
        Window w = dialog.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(look.sheetBg());
        int screenH = a.getResources().getDisplayMetrics().heightPixels;
        int screenW = a.getResources().getDisplayMetrics().widthPixels;
        int h = page == LOST ? ViewGroup.LayoutParams.WRAP_CONTENT : Math.min(look.dp(680), Math.round(screenH * 0.86f));
        w.setLayout(Math.min(screenW, look.dp(640)), h);
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(0.45f);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (look.style == Store.STYLE_GLASS && Build.VERSION.SDK_INT >= 31) {
            try {
                w.setBackgroundBlurRadius(look.dp(28));
            } catch (Throwable t) {
                // blur is a nicety
            }
        }
    }

    // ---- view helpers ------------------------------------------------------

    private TextView label(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private TextView button(String s, boolean filled) {
        TextView t = label(s, 14, filled ? look.onAccent : look.text, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(look.dp(16), look.dp(10), look.dp(16), look.dp(10));
        t.setBackground(filled ? look.box(look.accent, look.rButton, false) : look.box(look.chip, look.rButton, true));
        t.setClickable(true);
        t.setContentDescription(s);
        return t;
    }

    private TextView button(String s, boolean filled, final Runnable r) {
        TextView t = button(s, filled);
        t.setOnClickListener(SafeNet.click(r));
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(look.dp(14), look.dp(12), look.dp(14), look.dp(12));
        c.setBackground(look.box(look.card, look.rCard, true));
        return c;
    }

    private void gap(LinearLayout col, int dp) {
        col.addView(new View(a), new LinearLayout.LayoutParams(1, look.dp(dp)));
    }

    private LinearLayout page(String title, String back) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(look.dp(20), look.dp(18), look.dp(20), look.dp(14));
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label(title, 22, look.text, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (back != null) {
            head.addView(button(back, false, new Runnable() {
                @Override
                public void run() {
                    go(MAIN);
                }
            }));
        }
        col.addView(head, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        return col;
    }

    /** A scrolling column below the header; returns the column to fill. */
    private LinearLayout body(LinearLayout col) {
        scroll = new ScrollView(a);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (scrollY > 0) {
            final int y = scrollY;
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        scroll.scrollTo(0, y);
                    } catch (Throwable t) {
                        SafeNet.fail("scroll", t);
                    }
                }
            });
        }
        return list;
    }

    private static String stamp(long t) {
        return new SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(new Date(t));
    }

    private static String plural(int n, String one, String few, String many) {
        int m = n % 100;
        if (m >= 11 && m <= 14) return n + " " + many;
        int d = n % 10;
        if (d == 1) return n + " " + one;
        if (d >= 2 && d <= 4) return n + " " + few;
        return n + " " + many;
    }

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
    }

    // ---- rows and switches -------------------------------------------------

    private TextView glyph(String g, int size) {
        TextView t = label(g, 18, look.accent, true);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setBackground(look.circle(Look.alpha(look.accent, 0x30), 0, 0));
        t.setLayoutParams(new LinearLayout.LayoutParams(look.dp(size), look.dp(size)));
        return t;
    }

    /** A row like in margy t: a round icon on the left, a title with a line below it, something on the right. */
    private LinearLayout iconRow(String g, String title, String sub, View trailing, final Runnable click) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(look.dp(12), look.dp(10), look.dp(14), look.dp(10));
        row.setBackground(look.box(look.card, look.rCard, true));
        row.addView(glyph(g, 40));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(label(title, 15, look.text, true));
        if (sub != null && sub.length() > 0) mid.addView(label(sub, 12, look.sub, false));
        row.addView(mid, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(12), 0, look.dp(8), 0));
        ((LinearLayout.LayoutParams) mid.getLayoutParams()).weight = 1f;
        if (trailing != null) row.addView(trailing);
        if (click != null) {
            row.setClickable(true);
            row.setContentDescription(title);
            row.setOnClickListener(SafeNet.click(click));
        }
        return row;
    }

    private View switchView(boolean on) {
        FrameLayout track = new FrameLayout(a);
        track.setBackground(look.box(on ? look.accent : look.chip, look.dp(13), !on));
        View thumb = new View(a);
        thumb.setBackground(look.circle(on ? look.onAccent : look.sub, 0, 0));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(look.dp(20), look.dp(20),
                (on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        tp.setMargins(look.dp(3), 0, look.dp(3), 0);
        track.addView(thumb, tp);
        track.setLayoutParams(new LinearLayout.LayoutParams(look.dp(46), look.dp(26)));
        return track;
    }

    private void toggle(LinearLayout list, String g, String title, String sub, final boolean on, final Flag f) {
        list.addView(iconRow(g, title, sub, switchView(on), new Runnable() {
            @Override
            public void run() {
                f.set(!on);
                rerender();
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
    }

    private void row(LinearLayout list, String g, String title, String sub, Runnable click) {
        list.addView(iconRow(g, title, sub, label("›", 20, look.sub, false), click),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
    }

    private TextView chip(String s) {
        TextView t = label(s, 12, look.text, false);
        t.setPadding(look.dp(10), look.dp(5), look.dp(10), look.dp(5));
        t.setBackground(look.box(look.chip, look.rChip, true));
        return t;
    }

    // ---- main page ---------------------------------------------------------

    private View buildMain() {
        LinearLayout col = page("SafeNet", null);
        ((LinearLayout) col.getChildAt(0)).addView(button("⚙", false, new Runnable() {
            @Override
            public void run() {
                go(OPTIONS);
            }
        }));
        LinearLayout list = body(col);

        List<Backup.Info> all = backup.list();
        List<String> targets = backup.targets();

        // hero
        LinearLayout hero = new LinearLayout(a);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(look.dp(16), look.dp(16), look.dp(16), look.dp(16));
        hero.setBackground(look.box(Look.alpha(look.accent, 0x26), look.rCard, true));
        boolean bad = owner.isDamaged();
        String g = bad ? "!" : (all.isEmpty() ? "…" : "✓");
        TextView icon = glyph(g, 52);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        icon.setBackground(look.circle(look.accent, 0, 0));
        icon.setTextColor(look.onAccent);
        hero.addView(icon);
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        String head;
        String sub;
        if (bad) {
            head = "Настройки сбросились";
            sub = "Нажми «Восстановить», копия есть.";
        } else if (all.isEmpty()) {
            head = "Копий пока нет";
            sub = targets.isEmpty() ? "Файлы margy t не найдены, открой «Что сохранять»." : "Первая появится сама через несколько секунд.";
        } else {
            Backup.Info last = all.get(0);
            head = "Всё под защитой";
            sub = "Копия " + Health.when(last.time) + " · " + plural(last.keys, "значение", "значения", "значений");
        }
        txt.addView(label(head, 18, look.text, true));
        txt.addView(label(sub, 13, look.sub, false));
        hero.addView(txt, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(14), 0, 0, 0));
        ((LinearLayout.LayoutParams) txt.getLayoutParams()).weight = 1f;
        list.addView(hero);

        Flow chips = new Flow(a, look.dp(6), look.dp(6));
        chips.addView(chip("копий: " + all.size()));
        chips.addView(chip("файлов настроек: " + targets.size()));
        if (store.fileTime() > 0) chips.addView(chip("файл в «Загрузках»: " + Health.when(store.fileTime())));
        list.addView(chips, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(10), 0, look.dp(10)));

        Map<String, Integer> groups = backup.liveGroups();
        Flow gchips = new Flow(a, look.dp(6), look.dp(6));
        for (Map.Entry<String, Integer> ge : groups.entrySet()) {
            if (ge.getValue() > 0 && !ge.getKey().equals(Backup.GROUPS[6])) gchips.addView(chip(ge.getKey() + ": " + ge.getValue()));
        }
        if (gchips.getChildCount() > 0) {
            list.addView(label("Что под защитой", 13, look.sub, true), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(6)));
            list.addView(gchips, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(10)));
        }

        Flow f = new Flow(a, look.dp(8), look.dp(8));
        f.addView(button("Сохранить сейчас", !bad, new Runnable() {
            @Override
            public void run() {
                saveNow();
            }
        }));
        f.addView(button("Восстановить", bad, new Runnable() {
            @Override
            public void run() {
                go(RESTORE);
            }
        }));
        list.addView(f);
        gap(list, 12);

        // nlane: protection level, smoothness
        LinearLayout c1 = card();
        c1.addView(label("nlane · защита: " + (store.shield() == Store.SHIELD_MAX ? "максимум" : (store.shield() == Store.SHIELD_BALANCED ? "сбалансированная" : "лёгкая")),
                15, look.text, true));
        String smooth = store.jank()
                ? "Плавность: " + Pulse.word() + (Pulse.score() >= 0 ? " (" + Pulse.score() + "% кадров, средний " + Pulse.avgFrameMs() + " мс)" : "")
                : "Монитор плавности выключен";
        c1.addView(label(smooth, 13, Pulse.laggy() ? look.accent : look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(4), 0, 0));
        if (Pulse.hangCount() > 0) {
            c1.addView(label("Зависаний главного потока: " + Pulse.hangCount() + ". Место зависания записано в отчёт для форума.", 13, look.accent, false),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(4), 0, 0));
        }
        c1.addView(pills(new String[]{"Лёгкая", "Сбалансированная", "Максимум"}, store.shield(), new Pick() {
            @Override
            public void on(int i) {
                store.setShield(i);
                rerender();
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(10), 0, 0));
        list.addView(c1);
        gap(list, 12);

        // memory and cache
        LinearLayout c2 = card();
        int p = Health.percent();
        c2.addView(label("Память: " + Health.mb(Health.usedBytes()) + " из " + Health.mb(Health.maxBytes()) + " МБ (" + p + "%)", 15, look.text, true));
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(look.box(look.chip, look.dp(4), false));
        int fill = Math.max(0, Math.min(100, p));
        View on = new View(a);
        on.setBackground(look.box(p >= 85 ? 0xFFE0523F : look.accent, look.dp(4), false));
        bar.addView(on, new LinearLayout.LayoutParams(0, look.dp(8), Math.max(1, fill)));
        bar.addView(new View(a), new LinearLayout.LayoutParams(0, look.dp(8), Math.max(1, 100 - fill)));
        c2.addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, look.dp(8), 0, look.dp(8), 0, look.dp(8)));
        cacheLine = label(cacheBytes >= 0 ? cacheText() : "Кэш: считаю…", 13, look.sub, false);
        c2.addView(cacheLine);
        int crashes = owner.health().crashesSince(24);
        if (crashes >= 2) {
            c2.addView(label("За сутки приложение закрылось аварийно " + crashes + " р. Что помогает чаще всего: очистить кэш, оставить только нужные плагины, "
                    + "перезапустить телефон. Отчёт для форума поможет автору найти причину.", 13, look.accent, false),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, 0));
        } else if (p >= 80) {
            c2.addView(label("Память почти заполнена: из-за этого бывают лаги и вылеты. Копия настроек сохранится заранее.", 13, look.accent, false),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, 0));
        }
        Flow mf = new Flow(a, look.dp(8), look.dp(8));
        mf.addView(button("Освободить память", false, new Runnable() {
            @Override
            public void run() {
                owner.job("освободить память", new SafeNet.Job() {
                    @Override
                    public String run() throws Exception {
                        return owner.reliefNow();
                    }
                }, refreshMain());
            }
        }));
        mf.addView(button("Очистить кэш", false, new Runnable() {
            @Override
            public void run() {
                cacheBytes = -1;
                owner.job("очистить кэш", new SafeNet.Job() {
                    @Override
                    public String run() throws Exception {
                        return owner.cleanNow();
                    }
                }, refreshMain());
            }
        }));
        c2.addView(mf, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(10), 0, 0));
        list.addView(c2);
        gap(list, 12);
        if (cacheBytes < 0) measureCache();

        row(list, "⇄", "Файл и обмен", "Файл в «Загрузках», текст, перенос на другой телефон", new Runnable() {
            @Override
            public void run() {
                go(SHARE);
            }
        });
        row(list, "▤", "Что сохранять", "Файлы настроек и оформления margy t", new Runnable() {
            @Override
            public void run() {
                go(FILES);
            }
        });
        row(list, "◈", "Другие плагины mewrm", "Creator Kit и дружба с ним", new Runnable() {
            @Override
            public void run() {
                go(PLUGINS);
            }
        });
        row(list, "✎", "Отчёт для форума", "Скопировать данные о памяти и закрытиях", new Runnable() {
            @Override
            public void run() {
                copy("safenet-report", owner.health().report(backup, store));
                owner.toast("Отчёт скопирован. Вставь его в ветку «Обсуждение плагинов».");
            }
        });
        gap(list, 4);
        list.addView(label("Логины, пароли и токены никуда не копируются. SafeNet не чинит ошибки внутри margy t или TikTok: он бережёт твои настройки "
                + "и снимает нагрузку с памяти.", 12, look.sub, false));
        return col;
    }

    private String cacheText() {
        String s = "Кэш: " + (cacheBytes / (1024L * 1024L)) + " МБ";
        long free = Cleaner.freeSpace(a);
        if (free >= 0) s += " · свободно на телефоне: " + (free / (1024L * 1024L * 1024L)) + " ГБ";
        return s;
    }

    private void measureCache() {
        owner.job("кэш", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                cacheBytes = Cleaner.size(a);
                return null;
            }
        }, new Runnable() {
            @Override
            public void run() {
                TextView t = cacheLine;
                if (t != null && isShowing() && page == MAIN && cacheBytes >= 0) t.setText(cacheText());
            }
        });
    }

    private void saveNow() {
        owner.job("копия", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                if (backup.targets().isEmpty()) return "Нечего сохранять: файлы margy t не найдены";
                Backup.Info in = backup.save(false);
                if (in == null) return "Без изменений: свежая копия уже есть";
                return "Копия сохранена: " + plural(in.keys, "значение", "значения", "значений");
            }
        }, refreshMain());
    }

    private void pinLatest() {
        owner.job("закрепить", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                List<Backup.Info> all = backup.list();
                if (all.isEmpty()) return "Копий пока нет";
                Backup.Info in = all.get(0);
                if (in.pinned) return "Эта копия уже закреплена";
                backup.pin(in);
                return "Закреплена копия от " + stamp(in.time) + ". Она не удалится сама.";
            }
        }, null);
    }

    private void exportFile() {
        owner.job("файл", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                if (!backup.exportSupported()) return "Для файла в «Загрузках» нужен Android 10 или новее";
                if (backup.targets().isEmpty()) return "Нечего сохранять: файлы margy t не найдены";
                backup.exportNow();
                return "Файл сохранён: Загрузки / MargyT-Safe / margyt-safe-latest.json";
            }
        }, refreshAny());
    }

    private void askImport() {
        TextView msg = label("Значения из файла заменят такие же значения в margy t. После этого перезапусти TikTok.", 14, look.text, false);
        modal("Восстановить из файла?", msg, "Восстановить", new Ok() {
            @Override
            public boolean run() {
                owner.job("из файла", new SafeNet.Job() {
                    @Override
                    public String run() throws Exception {
                        JSONObject snap = backup.importLatest();
                        if (snap == null) {
                            return "В «Загрузках» нет файла margyt-safe-latest.json. Файлы от прошлой установки приложение не видит: тогда используй текст.";
                        }
                        int n = backup.restore(snap);
                        if (n == 0) return "Из файла ничего не подошло";
                        owner.clearDamage();
                        return "Восстановлено: " + plural(n, "значение", "значения", "значений") + skippedNote() + ". Перезапусти TikTok.";
                    }
                }, refreshAny());
                return true;
            }
        });
    }

    private Runnable refreshMain() {
        return new Runnable() {
            @Override
            public void run() {
                if (isShowing() && page == MAIN) rerender();
            }
        };
    }

    private Runnable refreshAny() {
        return new Runnable() {
            @Override
            public void run() {
                if (isShowing()) rerender();
            }
        };
    }

    // ---- file and exchange -------------------------------------------------

    private View buildShare() {
        LinearLayout col = page("Файл и обмен", "Назад");
        LinearLayout list = body(col);
        String when = store.fileTime() > 0 ? "Обновлён " + Health.when(store.fileTime()) : "Загрузки / MargyT-Safe / margyt-safe-latest.json";
        row(list, "⬇", "Сохранить файл в «Загрузки»", when, new Runnable() {
            @Override
            public void run() {
                exportFile();
            }
        });
        row(list, "⬆", "Восстановить из файла", "Берёт файл из «Загрузок»", new Runnable() {
            @Override
            public void run() {
                askImport();
            }
        });
        row(list, "⧉", "Скопировать как текст", "Настройки одним куском текста, без картинок", new Runnable() {
            @Override
            public void run() {
                textJob(false);
            }
        });
        row(list, "➚", "Поделиться текстом", "Отправить себе в Telegram или заметки", new Runnable() {
            @Override
            public void run() {
                textJob(true);
            }
        });
        row(list, "⎘", "Вставить из буфера", "Восстановить из скопированного текста", new Runnable() {
            @Override
            public void run() {
                askPaste();
            }
        });
        row(list, "📌", "Закрепить последнюю копию", "Закреплённая копия не удаляется сама", new Runnable() {
            @Override
            public void run() {
                pinLatest();
            }
        });
        gap(list, 4);
        list.addView(label("Если переустановишь TikTok или плагин, файл из «Загрузок» от прошлой установки Android прячет от приложения. "
                + "Текст работает всегда: скопируй его заранее, сохрани в заметки или Telegram, потом вставь и восстанови.", 12, look.sub, false));
        return col;
    }

    private void textJob(final boolean share) {
        owner.job("текст", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                pendingText = backup.asText();
                return null;
            }
        }, new Runnable() {
            @Override
            public void run() {
                try {
                    if (pendingText.length() == 0) {
                        owner.toast("Нечего сохранять: файлы margy t не найдены");
                        return;
                    }
                    String t = pendingText;
                    pendingText = "";
                    if (share) {
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("text/plain");
                        i.putExtra(Intent.EXTRA_TEXT, t);
                        a.startActivity(Intent.createChooser(i, "Копия настроек margy t"));
                    } else {
                        copy("margyt-safe", t);
                        owner.toast("Скопировано (" + (t.length() / 1024 + 1) + " КБ). Сохрани в заметки или отправь себе.");
                    }
                } catch (Throwable e) {
                    SafeNet.fail("textJob", e);
                    owner.toast("Текст слишком большой, используй файл");
                }
            }
        });
    }

    private void askPaste() {
        TextView msg = label("Копия из буфера обмена заменит такие же значения в margy t. После этого перезапусти TikTok.", 14, look.text, false);
        modal("Восстановить из буфера?", msg, "Восстановить", new Ok() {
            @Override
            public boolean run() {
                String text = "";
                try {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    ClipData d = cm == null ? null : cm.getPrimaryClip();
                    if (d != null && d.getItemCount() > 0 && d.getItemAt(0).getText() != null) text = d.getItemAt(0).getText().toString();
                } catch (Throwable t) {
                    SafeNet.fail("paste", t);
                }
                final String raw = text;
                owner.job("из буфера", new SafeNet.Job() {
                    @Override
                    public String run() throws Exception {
                        if (raw.trim().length() == 0) return "Буфер пуст. Сначала скопируй текст копии.";
                        JSONObject snap;
                        try {
                            snap = Backup.decode(raw);
                        } catch (Exception e) {
                            return "В буфере не копия SafeNet или она повреждена";
                        }
                        int n = backup.restore(snap);
                        if (n == 0) return "Из текста ничего не подошло";
                        owner.clearDamage();
                        return "Восстановлено: " + plural(n, "значение", "значения", "значений") + skippedNote() + ". Перезапусти TikTok.";
                    }
                }, refreshAny());
                return true;
            }
        });
    }

    // ---- restore list ------------------------------------------------------

    private View buildRestore() {
        LinearLayout col = page("Восстановить", "Назад");
        LinearLayout list = body(col);
        List<Backup.Info> all = backup.list();
        if (all.isEmpty()) {
            list.addView(label("Копий пока нет", 15, look.sub, false));
            return col;
        }
        list.addView(label("Нажми на копию, чтобы вернуть её настройки. Долгое нажатие удаляет копию.", 13, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(10)));
        for (int i = 0; i < all.size(); i++) {
            final Backup.Info in = all.get(i);
            LinearLayout row = card();
            row.setClickable(true);
            row.addView(label((in.pinned ? "📌 " : "") + Health.when(in.time) + (backup.isBad(in) ? "  ⚠ повреждена" : ""), 15, look.accent, true));
            row.addView(label(stamp(in.time) + " · " + plural(in.files, "файл", "файла", "файлов") + " · "
                    + plural(in.keys, "настройка", "настройки", "настроек"), 13, look.text, false));
            row.setOnClickListener(SafeNet.click(new Runnable() {
                @Override
                public void run() {
                    askRestore(in);
                }
            }));
            row.setOnLongClickListener(SafeNet.longClick(new Runnable() {
                @Override
                public void run() {
                    askDelete(in);
                }
            }));
            list.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(10)));
        }
        return col;
    }

    private String skippedNote() {
        int n = backup.skipped;
        if (n <= 0) return "";
        return " (" + plural(n, "значение оставлено", "значения оставлены", "значений оставлено")
                + " как в приложении: в новой версии margy t они хранятся иначе)";
    }

    private void askRestore(final Backup.Info in) {
        TextView msg = label("Копия от " + stamp(in.time) + ". Значения из неё заменят такие же значения в margy t, остальное не тронется. "
                + "После этого перезапусти TikTok.", 14, look.text, false);
        modal("Восстановить копию?", msg, "Восстановить", new Ok() {
            @Override
            public boolean run() {
                doRestore(in, true);
                return true;
            }
        });
    }

    private void doRestore(final Backup.Info in, final boolean backToMain) {
        owner.job("восстановление", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                JSONObject snap;
                try {
                    snap = backup.load(in);
                } catch (Exception e) {
                    return "Эта копия повреждена и пропущена. Выбери другую.";
                }
                int n = backup.restore(snap);
                if (n == 0) return "Из копии ничего не подошло";
                owner.clearDamage();
                return "Восстановлено: " + plural(n, "настройка", "настройки", "настроек") + skippedNote() + ". Перезапусти TikTok, чтобы всё применилось.";
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (isShowing() && backToMain) go(MAIN);
            }
        });
    }

    private void askDelete(final Backup.Info in) {
        TextView msg = label("Копия от " + stamp(in.time), 14, look.text, false);
        modal("Удалить копию?", msg, "Удалить", new Ok() {
            @Override
            public boolean run() {
                backup.delete(in);
                if (isShowing() && page == RESTORE) rerender();
                return true;
            }
        });
    }

    // ---- other plugins -----------------------------------------------------

    private static final String CK_LINK = "https://github.com/mewrm/margyt-creatorkit";
    private static final String CHANNEL_LINK = "https://t.me/mewrm";

    private View buildPlugins() {
        LinearLayout col = page("Другие плагины mewrm", "Назад");
        LinearLayout list = body(col);
        list.addView(label("Мои плагины для margy t работают вместе. SafeNet копирует их настройки вместе с настройками margy t, "
                + "замечает, если они подвисают, и просит их не мешать, когда приложению тяжело.", 13, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(10)));

        boolean found = Bridge.creatorKit(a);
        String ver = Bridge.creatorKitVersion(a);
        LinearLayout c = card();
        c.addView(label("Creator Kit", 17, look.text, true));
        c.addView(label("Шпаргалка хештегов для креаторов: больше 500 хештегов в 25 группах, поиск и свои наборы. Кнопка # рядом с подписью к видео.",
                13, look.sub, false), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(4), 0, look.dp(8)));
        Flow st = new Flow(a, look.dp(6), look.dp(6));
        st.addView(chip(found ? "найден" + (ver.length() > 0 ? " · " + ver : "") : "не найден"));
        if (found) st.addView(chip("настройки под защитой"));
        c.addView(st);
        String blame = Bridge.blameLine("creatorkit");
        if (blame.length() > 0) {
            c.addView(label(blame + ". Подробности в отчёте для форума.", 13, look.accent, false),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));
        }
        boolean lite = Pulse.laggy() || Bridge.recentCrashes() >= 2;
        c.addView(label(lite ? "Приложению сейчас тяжело: Creator Kit просят работать в лёгком режиме."
                : "Если приложение начнёт тормозить, Creator Kit получит просьбу включить лёгкий режим (нужен Creator Kit 2.1 или новее; кнопка настроек работает с 3.0).",
                13, look.sub, false), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));
        String ckState = Bridge.note("creatorkit", "state");
        String ckCost = Bridge.note("creatorkit", "cost");
        if (found && (ckState.length() > 0 || ckCost.length() > 0)) {
            c.addView(label((ckState.length() > 0 ? "Состояние: " + ckState + ". " : "") + ckCost, 13, look.sub, false),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));
        }
        Flow bt = new Flow(a, look.dp(8), look.dp(8));
        if (found) {
            bt.addView(button("Настройки Creator Kit", true, new Runnable() {
                @Override
                public void run() {
                    dismiss();
                    Bridge.openCreatorKitSettings(a);
                }
            }));
        }
        bt.addView(button("Скопировать ссылку", !found, new Runnable() {
            @Override
            public void run() {
                copy("creatorkit", CK_LINK);
                owner.toast("Ссылка на Creator Kit скопирована");
            }
        }));
        c.addView(bt, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(10), 0, 0));
        list.addView(c, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(12)));

        LinearLayout c2 = card();
        c2.addView(label("Новые плагины", 15, look.text, true));
        c2.addView(label("Все плагины, обновления и исходники выходят в канале автора.", 13, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(4), 0, look.dp(8)));
        c2.addView(button("Скопировать ссылку на канал", false, new Runnable() {
            @Override
            public void run() {
                copy("mewrm", CHANNEL_LINK);
                owner.toast("Ссылка на канал скопирована");
            }
        }));
        list.addView(c2, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(12)));
        return col;
    }

    // ---- which files -------------------------------------------------------

    private View buildFiles() {
        LinearLayout col = page("Что сохранять", "Назад");
        col.addView(label("Файлы настроек margy t находятся сами (в названии есть margy). Если оформление хранится в другом файле, отметь его. "
                + "Логины и токены не копируются в любом случае.", 13, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        EditText search = new EditText(a);
        search.setHint("Найти файл");
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        search.setTextColor(look.text);
        search.setHintTextColor(look.sub);
        search.setBackground(look.box(look.card, look.rChip, true));
        search.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        search.setText(fileQuery);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable e) {
                try {
                    String q = e.toString();
                    if (!q.equals(fileQuery)) {
                        fileQuery = q;
                        fillFiles();
                    }
                } catch (Throwable t) {
                    SafeNet.fail("fileSearch", t);
                }
            }
        });
        col.addView(search, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        fileList = body(col);
        fillFiles();
        return col;
    }

    private void fillFiles() {
        fileList.removeAllViews();
        String q = fileQuery.trim().toLowerCase(Locale.ROOT);
        List<String> all = backup.allPrefs();
        List<String> extra = store.extraFiles();
        int shown = 0;
        int hidden = 0;
        for (int i = 0; i < all.size(); i++) {
            final String name = all.get(i);
            if (name.equals(Store.PREFS)) continue;
            boolean auto = Backup.isAuto(name);
            boolean on = auto || extra.contains(name);
            boolean match = q.length() > 0 ? name.toLowerCase(Locale.ROOT).contains(q) : on;
            if (!match) continue;
            if (shown >= 80) {
                hidden++;
                continue;
            }
            shown++;
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
            row.setBackground(on ? look.box(look.chip, look.rChip, true) : look.box(look.card, look.rChip, true));
            row.setClickable(!auto);
            row.addView(label(name, 14, look.text, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(label(auto ? "авто ✓" : (on ? "✓" : ""), 14, look.accent, true));
            if (!auto) {
                row.setOnClickListener(SafeNet.click(new Runnable() {
                    @Override
                    public void run() {
                        store.toggleExtra(name);
                        owner.rewatch();
                        fillFiles();
                    }
                }));
            }
            fileList.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        }
        if (shown == 0) {
            fileList.addView(label(q.length() > 0 ? "Ничего не найдено" : "Пока ничего не выбрано. Найди файл через поиск.", 14, look.sub, false));
        } else if (q.length() == 0) {
            fileList.addView(label("Показаны только выбранные файлы. Остальные ищи через поиск.", 12, look.sub, false));
        }
        if (hidden > 0) fileList.addView(label("Ещё " + hidden + ": уточни поиск.", 12, look.sub, false));
    }

    // ---- options -----------------------------------------------------------

    private View buildOptions() {
        LinearLayout col = page("Настройки", "Готово");
        LinearLayout list = body(col);

        section(list, "Защита nlane");
        list.addView(pills(new String[]{"Лёгкая", "Сбалансированная", "Максимум"}, store.shield(), new Pick() {
            @Override
            public void on(int i) {
                store.setShield(i);
                rerender();
            }
        }));
        list.addView(label(shieldText(store.shield()), 12, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, look.dp(6)));
        toggle(list, "∿", "Монитор плавности и зависаний", "Меряет кадры и замечает, где завис главный поток. Только измеряет, ничего не меняет", store.jank(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setJank(v);
                owner.jankChanged();
            }
        });
        toggle(list, "◈", "Метка nlane в настройках margy t", "Добавляет «· nlane» к версии margy t на экране. Только надпись, сам margy t не меняется", store.edition(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setEdition(v);
                owner.editionChanged();
            }
        });

        section(list, "Защита настроек");
        toggle(list, "⟳", "Автокопии", "Раз в несколько минут и при выходе", store.autoBackup(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setAutoBackup(v);
            }
        });
        toggle(list, "✦", "Копия при изменении", "Через несколько секунд после правки настроек", store.watch(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setWatch(v);
                if (v) owner.rewatch();
            }
        });
        toggle(list, "▣", "Картинки и файлы оформления", "Фоны, json и картинки из папок margy t", store.blobs(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setBlobs(v);
            }
        });
        toggle(list, "◐", "Внешний вид TikTok", "Тема, тёмный режим, AMOLED и подобные простые настройки самого TikTok. Аккаунт, ID и пароли не копируются", store.ui(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setUi(v);
            }
        });
        toggle(list, "⬇", "Файл в «Загрузках» сам", "Обновляется после изменений, не чаще раза в 10 минут", store.autoFile(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setAutoFile(v);
            }
        });
        section(list, "Лёгкость и стабильность");
        toggle(list, "⚡", "Освобождать память сам", "При заполнении от 85%: просит приложение сбросить кэши", store.relief(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setRelief(v);
            }
        });
        toggle(list, "⌫", "Чистить старый кэш", "При запуске, если кэш больше 400 МБ. Свежие файлы не трогаю", store.cacheAuto(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setCacheAuto(v);
            }
        });
        toggle(list, "⛨", "Защита фоновых потоков (опыт)", "Ошибка в фоновом потоке больше не роняет приложение целиком. Ошибки главного потока не трогаю", store.threadGuard(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setThreadGuard(v);
            }
        });
        if (store.reliefCount() > 0) {
            list.addView(label("Облегчений памяти: " + store.reliefCount() + (store.reliefTime() > 0 ? ", последнее " + Health.when(store.reliefTime()) : ""),
                    12, look.sub, false));
        }

        section(list, "Кнопка 🛡");
        list.addView(pills(new String[]{"На экранах настроек", "Везде", "Скрыта"}, store.show(), new Pick() {
            @Override
            public void on(int i) {
                store.setShow(i);
                rerender();
            }
        }));
        list.addView(label("Кнопку можно перетащить пальцем, она прилипает к краю и через пару секунд становится полупрозрачной. "
                + "Если кнопка скрыта, окно откроется само, когда настройки пропадут.", 12, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, look.dp(6)));
        list.addView(button("Вернуть кнопку на место", false, new Runnable() {
            @Override
            public void run() {
                store.resetHandle();
                owner.toast("Кнопка вернётся на место при следующем открытии экрана");
            }
        }));

        section(list, "Оформление окна");
        list.addView(pills(new String[]{"Авто", "Material 3", "Liquid Glass", "Fluent"}, store.style(), new Pick() {
            @Override
            public void on(int i) {
                store.setStyle(i);
                rerender();
            }
        }));
        section(list, "Тема");
        list.addView(pills(new String[]{"Авто", "Тёмная", "Светлая", "AMOLED"}, store.theme(), new Pick() {
            @Override
            public void on(int i) {
                store.setTheme(i);
                rerender();
            }
        }));
        section(list, "Цвет акцента");
        list.addView(accentRow());
        list.addView(label("Авто сейчас: " + look.styleName() + " (" + look.styleSource + "), акцент (" + look.accentSource + ").", 12, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));

        section(list, "Скругление углов");
        list.addView(pills(new String[]{"Строже", "Обычное", "Мягче"}, store.round(), new Pick() {
            @Override
            public void on(int i) {
                store.setRound(i);
                rerender();
            }
        }));
        section(list, "Прозрачность окна");
        list.addView(pills(new String[]{"Прозрачнее", "Как задумано", "Плотное"}, store.glass(), new Pick() {
            @Override
            public void on(int i) {
                store.setGlass(i);
                rerender();
            }
        }));
        section(list, "Размер кнопки 🛡");
        list.addView(pills(new String[]{"Меньше", "Обычная", "Больше"}, store.handleSize(), new Pick() {
            @Override
            public void on(int i) {
                store.setHandleSize(i);
                owner.toast("Размер кнопки изменится при следующем открытии экрана");
            }
        }));
        toggle(list, "✺", "Лёгкая вибрация при нажатии", "Короткий отклик в окне SafeNet", store.haptic(), new Flag() {
            @Override
            public void set(boolean v) {
                store.setHaptic(v);
                SafeNet.hapticOn = v;
            }
        });

        section(list, "Служебное");
        list.addView(button("Скопировать данные margy t", false, new Runnable() {
            @Override
            public void run() {
                copy("margyt-data", Margy.dump(a));
                owner.toast("Скопировано, отправь разработчику плагина");
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        list.addView(button("Сбросить настройки плагина", false, new Runnable() {
            @Override
            public void run() {
                TextView msg = label("Копии настроек margy t останутся.", 14, look.text, false);
                modal("Сбросить настройки плагина?", msg, "Сбросить", new Ok() {
                    @Override
                    public boolean run() {
                        store.resetSettings();
                        rerender();
                        return true;
                    }
                });
            }
        }));
        return col;
    }

    private static String shieldText(int level) {
        if (level == Store.SHIELD_MAX) {
            return "Память освобождается с 70%, копия настроек делается при 82%, кэш чистится от 200 МБ, ошибки фоновых потоков не роняют приложение. "
                    + "Самая надёжная защита, но чаще работает фоновая уборка.";
        }
        if (level == Store.SHIELD_BALANCED) {
            return "Память освобождается с 80%, копия настроек при 88%, кэш чистится от 300 МБ, при рывках уборка включается раньше. Подходит почти всем.";
        }
        return "Память освобождается с 88%, кэш чистится от 400 МБ. Меньше фоновой работы, защита слабее.";
    }

    private void section(LinearLayout list, String title) {
        list.addView(label(title, 13, look.sub, true), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(14), 0, look.dp(8)));
    }

    private View pills(String[] labels, int selected, final Pick pick) {
        Flow f = new Flow(a, look.dp(8), look.dp(8));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == selected;
            TextView p = label(labels[i], 14, on ? look.onAccent : look.text, on);
            p.setPadding(look.dp(14), look.dp(8), look.dp(14), look.dp(8));
            p.setBackground(on ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, true));
            p.setClickable(true);
            p.setContentDescription(labels[i]);
            p.setOnClickListener(SafeNet.click(new Runnable() {
                @Override
                public void run() {
                    pick.on(idx);
                }
            }));
            f.addView(p);
        }
        return f;
    }

    private View accentRow() {
        Flow f = new Flow(a, look.dp(10), look.dp(10));
        int chosen = store.accent();
        TextView auto = label("Авто", 14, chosen == 0 ? look.onAccent : look.text, chosen == 0);
        auto.setGravity(Gravity.CENTER);
        auto.setPadding(look.dp(14), 0, look.dp(14), 0);
        auto.setBackground(chosen == 0 ? look.box(look.accent, look.rChip, false) : look.box(look.chip, look.rChip, true));
        auto.setClickable(true);
        auto.setContentDescription("Цвет акцента: авто");
        auto.setOnClickListener(SafeNet.click(new Runnable() {
            @Override
            public void run() {
                store.setAccent(0);
                rerender();
            }
        }));
        f.addView(auto, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(40)));
        for (int i = 0; i < SWATCHES.length; i++) {
            final int c = SWATCHES[i];
            View v = new View(a);
            v.setBackground(look.circle(c, look.text, chosen == c ? look.dp(3) : 0));
            v.setClickable(true);
            v.setContentDescription("Цвет акцента");
            v.setOnClickListener(SafeNet.click(new Runnable() {
                @Override
                public void run() {
                    store.setAccent(c);
                    rerender();
                }
            }));
            f.addView(v, new ViewGroup.LayoutParams(look.dp(40), look.dp(40)));
        }
        return f;
    }

    // ---- "settings lost" page ----------------------------------------------

    private View buildLost() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(look.dp(22), look.dp(20), look.dp(22), look.dp(18));
        col.addView(label("Настройки margy t сбросились?", 20, look.text, true));
        String t = "В последней копии";
        if (lostInfo != null) t += " (" + stamp(lostInfo.time) + ")";
        t += " есть " + lostTotal + ", а сейчас не хватает " + lostMissing + ". Такое бывает после вылета. Восстановить из копии?";
        col.addView(label(t, 14, look.sub, false), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(10), 0, look.dp(16)));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.addView(button("Не сейчас", false, new Runnable() {
            @Override
            public void run() {
                owner.snoozeLost();
                dismiss();
            }
        }));
        row.addView(button("Восстановить", true, new Runnable() {
            @Override
            public void run() {
                if (lostInfo != null) doRestore(lostInfo, false);
                dismiss();
            }
        }), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(8), 0, 0, 0));
        col.addView(row);
        return col;
    }

    // ---- small dialog ------------------------------------------------------

    private void modal(String title, View body, String okLabel, final Ok ok) {
        if (a.isFinishing()) return;
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(look.dp(22), look.dp(20), look.dp(22), look.dp(16));
        box.addView(label(title, 18, look.text, true));
        box.addView(body, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(12), 0, look.dp(14)));
        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);
        btns.addView(button("Отмена", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        }));
        btns.addView(button(okLabel, true, new Runnable() {
            @Override
            public void run() {
                if (ok.run()) d.dismiss();
            }
        }), lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(8), 0, 0, 0));
        box.addView(btns);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(look.dialogBg());
            int sw = a.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(sw - look.dp(40), look.dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setDimAmount(0.5f);
        }
        d.show();
    }
}
