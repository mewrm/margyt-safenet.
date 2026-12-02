package cat.mewrm.safe;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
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
import java.util.Locale;

/** The bottom sheet of the plugin. Pages: main, restore list, which files to protect, options, "settings lost". */
final class Panel {
    static final int MAIN = 0, RESTORE = 1, FILES = 2, OPTIONS = 3, LOST = 4;

    private interface Pick {
        void on(int index);
    }

    private interface Ok {
        boolean run();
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

    // ---- main page ---------------------------------------------------------

    private View buildMain() {
        LinearLayout col = page("Страховка", null);
        TextView gear = button("Настройки", false, new Runnable() {
            @Override
            public void run() {
                go(OPTIONS);
            }
        });
        ((LinearLayout) col.getChildAt(0)).addView(gear);
        LinearLayout list = body(col);

        List<Backup.Info> all = backup.list();
        List<String> targets = backup.targets();

        LinearLayout c1 = card();
        if (all.isEmpty()) {
            c1.addView(label("Копий пока нет", 16, look.text, true));
            c1.addView(label("Первая появится сама через несколько секунд после запуска. Можно сделать сразу кнопкой ниже.", 13, look.sub, false));
        } else {
            Backup.Info last = all.get(0);
            c1.addView(label("Последняя копия: " + Health.when(last.time), 16, look.text, true));
            c1.addView(label(plural(last.files, "файл", "файла", "файлов") + " · " + plural(last.keys, "настройка", "настройки", "настроек")
                    + " · копий всего " + all.size(), 13, look.sub, false));
        }
        String prot = "Защищено файлов настроек: " + targets.size();
        if (targets.isEmpty()) prot += ". Файлы margy t не найдены, открой «Что сохранять».";
        c1.addView(label(prot, 13, look.sub, false), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(4), 0, 0));
        if (owner.isDamaged()) {
            c1.addView(label("⚠ Похоже, настройки сбросились. Нажми «Восстановить».", 14, look.accent, true),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));
        }
        list.addView(c1);
        gap(list, 10);

        LinearLayout c2 = card();
        int p = Health.percent();
        c2.addView(label("Память приложения: " + Health.mb(Health.usedBytes()) + " из " + Health.mb(Health.maxBytes()) + " МБ (" + p + "%)",
                15, look.text, true));
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(look.box(look.chip, look.dp(4), false));
        int fill = Math.max(0, Math.min(100, p));
        View on = new View(a);
        on.setBackground(look.box(p >= 85 ? 0xFFE0523F : look.accent, look.dp(4), false));
        bar.addView(on, new LinearLayout.LayoutParams(0, look.dp(8), fill));
        bar.addView(new View(a), new LinearLayout.LayoutParams(0, look.dp(8), 100 - fill));
        c2.addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, look.dp(8), 0, look.dp(8), 0, look.dp(6)));
        List<Health.Exit> ex = owner.health().exits(1);
        if (ex.isEmpty()) {
            c2.addView(label("История закрытий приложения: нет данных (нужен Android 11+).", 13, look.sub, false));
        } else {
            Health.Exit e = ex.get(0);
            c2.addView(label("Последнее закрытие: " + Health.when(e.time) + ", " + Health.reasonName(e.reason) + ".", 13, look.sub, false));
        }
        if (p >= 80) {
            c2.addView(label("Память почти заполнена: из-за этого бывают лаги и вылеты. Копия настроек сохранится заранее.", 13, look.accent, false),
                    lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(4), 0, 0));
        }
        list.addView(c2);
        gap(list, 12);

        Flow f = new Flow(a, look.dp(8), look.dp(8));
        f.addView(button("Сохранить сейчас", true, new Runnable() {
            @Override
            public void run() {
                saveNow();
            }
        }));
        f.addView(button("Восстановить", owner.isDamaged(), new Runnable() {
            @Override
            public void run() {
                go(RESTORE);
            }
        }));
        f.addView(button("Закрепить последнюю", false, new Runnable() {
            @Override
            public void run() {
                pinLatest();
            }
        }));
        f.addView(button("Файл в «Загрузки»", false, new Runnable() {
            @Override
            public void run() {
                exportFile();
            }
        }));
        f.addView(button("Из файла в «Загрузках»", false, new Runnable() {
            @Override
            public void run() {
                askImport();
            }
        }));
        f.addView(button("Что сохранять", false, new Runnable() {
            @Override
            public void run() {
                go(FILES);
            }
        }));
        f.addView(button("Отчёт для форума", false, new Runnable() {
            @Override
            public void run() {
                copy("safenet-report", owner.health().report(backup));
                owner.toast("Отчёт скопирован. Вставь его в ветку «Обсуждение плагинов».");
            }
        }));
        list.addView(f);
        gap(list, 10);
        list.addView(label("Логины, пароли и токены никуда не копируются. Плагин не заменяет исправление ошибок в margy t: он только страхует твои настройки.",
                12, look.sub, false));
        return col;
    }

    private void saveNow() {
        owner.job("копия", new SafeNet.Job() {
            @Override
            public String run() throws Exception {
                if (backup.targets().isEmpty()) return "Нечего сохранять: файлы margy t не найдены";
                Backup.Info in = backup.save(false);
                if (in == null) return "Без изменений: свежая копия уже есть";
                return "Копия сохранена: " + plural(in.keys, "настройка", "настройки", "настроек");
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
        }, refreshMain());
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
        }, null);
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
                            return "В «Загрузках» нет файла margyt-safe-latest.json (файлы от прошлой установки приложение не видит)";
                        }
                        int n = backup.restore(snap);
                        if (n == 0) return "Из файла ничего не подошло";
                        return "Восстановлено: " + plural(n, "настройка", "настройки", "настроек") + ". Перезапусти TikTok.";
                    }
                }, refreshMain());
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
            row.addView(label((in.pinned ? "📌 " : "") + Health.when(in.time), 15, look.accent, true));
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
                int n = backup.restore(backup.load(in));
                if (n == 0) return "Из копии ничего не подошло";
                owner.clearDamage();
                return "Восстановлено: " + plural(n, "настройка", "настройки", "настроек") + ". Перезапусти TikTok, чтобы всё применилось.";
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

        section(list, "Автокопии");
        list.addView(pills(new String[]{"Включены", "Выключены"}, store.autoBackup() ? 0 : 1, new Pick() {
            @Override
            public void on(int i) {
                store.setAutoBackup(i == 0);
                rerender();
            }
        }));
        section(list, "Кнопка 🛡");
        list.addView(pills(new String[]{"На экранах настроек", "Везде", "Скрыта"}, store.show(), new Pick() {
            @Override
            public void on(int i) {
                store.setShow(i);
                rerender();
            }
        }));
        list.addView(label("Если кнопка скрыта, окно откроется само только когда настройки пропадут.", 12, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, 0));

        section(list, "Стиль");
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
