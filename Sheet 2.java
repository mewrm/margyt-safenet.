package cat.mewrm.creatorkit;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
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
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * The bottom sheet: hashtag groups, a search box, and the settings page.
 * It is a separate window (a Dialog), so it never sits on top of or inside TikTok's own views.
 */
final class Sheet {

    private interface Pick {
        void on(int index);
    }

    private interface Ok {
        boolean run();
    }

    private static final class Group {
        final String name;
        final List<String> tags;
        final int customIndex; // -1 for built-in groups

        Group(String name, List<String> tags, int customIndex) {
            this.name = name;
            this.tags = tags;
            this.customIndex = customIndex;
        }
    }

    private static final int[] SWATCHES = {
        0xFFE0806F, 0xFFFF9A3C, 0xFFF2C14E, 0xFF8FD1B1, 0xFF4DB6AC,
        0xFF5AA9FF, 0xFFB79CFF, 0xFFFF7EB6, 0xFFFF5A5F,
    };

    private final Activity a;
    private final Store store;
    private final WeakReference<EditText> target;
    private Look look;
    private Dialog dialog;
    private FrameLayout holder;
    private boolean settingsMode;

    private final LinkedHashSet<String> picked = new LinkedHashSet<String>();
    private final HashSet<String> open = new HashSet<String>();
    private final List<Flow> builtBodies = new ArrayList<Flow>();
    private String query = "";
    private LinearLayout groupsCol;
    private TextView insertBtn;
    private TextView statusLine;
    private final java.util.Random rnd = new java.util.Random();
    private ScrollView settingsScroll;
    private int settingsY;
    private Runnable onClose;

    Sheet(Activity a, Store store, EditText target, boolean settings) {
        this.a = a;
        this.store = store;
        this.target = new WeakReference<EditText>(target);
        this.settingsMode = settings;
        open.add(Tags.GROUPS[0][0]);
    }

    Sheet onClose(Runnable r) {
        onClose = r;
        return this;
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
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                try {
                    if (onClose != null) onClose.run();
                } catch (Throwable t) {
                    CreatorKit.fail("onClose", t);
                }
            }
        });
        render();
        dialog.show();
    }

    void dismiss() {
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (Throwable t) {
            CreatorKit.fail("sheet.dismiss", t);
        }
        dialog = null;
    }

    // ---- rendering ---------------------------------------------------------

    private void render() {
        look = new Look(a, store);
        builtBodies.clear();
        holder.removeAllViews();
        holder.addView(settingsMode ? buildSettings() : buildMain(),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        styleWindow();
    }

    private void styleWindow() {
        Window w = dialog.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(look.sheetBg());
        int screenH = a.getResources().getDisplayMetrics().heightPixels;
        int screenW = a.getResources().getDisplayMetrics().widthPixels;
        w.setLayout(Math.min(screenW, look.dp(640)), Math.min(look.dp(640), Math.round(screenH * 0.84f)));
        w.setGravity(Gravity.BOTTOM);
        w.setDimAmount(0.45f);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (look.style == Store.STYLE_GLASS && Build.VERSION.SDK_INT >= 31 && !Bridge.lite()) {
            try {
                w.setBackgroundBlurRadius(look.dp(28));
            } catch (Throwable t) {
                // blur is a nicety; without it the glass is simply see-through
            }
        }
    }

    // ---- small view helpers ------------------------------------------------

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

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    private void toast(String s) {
        try {
            Toast.makeText(a, s, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            CreatorKit.fail("toast", t);
        }
    }

    // ---- the main page -----------------------------------------------------

    private View buildMain() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(look.dp(20), look.dp(18), look.dp(20), look.dp(14));

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("Хештеги", 22, look.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView gear = button("Настроить", false);
        gear.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                settingsMode = true;
                render();
            }
        }));
        head.addView(gear, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(head);

        EditText search = new EditText(a);
        search.setHint("Найти хештег");
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        search.setTextColor(look.text);
        search.setHintTextColor(look.sub);
        search.setBackground(look.box(look.card, look.rChip, true));
        search.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        search.setText(query);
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
                    if (!q.equals(query)) {
                        query = q;
                        fillGroups();
                    }
                } catch (Throwable t) {
                    CreatorKit.fail("search", t);
                }
            }
        });
        col.addView(search, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, look.dp(10), 0, look.dp(8)));

        ScrollView sc = new ScrollView(a);
        groupsCol = new LinearLayout(a);
        groupsCol.setOrientation(LinearLayout.VERTICAL);
        sc.addView(groupsCol, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        statusLine = label("", 12, look.sub, false);
        col.addView(statusLine, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, 0));

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        insertBtn = button("Выбери хештеги", true);
        insertBtn.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                insert();
            }
        }));
        bar.addView(insertBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = button("Сброс", false);
        clear.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                picked.clear();
                refreshAll();
            }
        }));
        bar.addView(clear, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(8), 0, 0, 0));
        TextView dice = button("Подобрать", false);
        dice.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                suggest();
            }
        }));
        bar.addView(dice, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(8), 0, 0, 0));
        col.addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));

        fillGroups();
        return col;
    }

    private List<Group> collect() {
        List<Group> out = new ArrayList<Group>();
        List<String> fav = store.favorites();
        if (!fav.isEmpty()) out.add(new Group("💛 Избранное", fav, -1));
        List<String> rec = store.recent();
        if (!rec.isEmpty()) out.add(new Group("🕘 Недавние", rec, -1));
        List<String[]> mine = store.customSets();
        for (int i = 0; i < mine.size(); i++) {
            List<String> tags = split(mine.get(i)[1]);
            if (!tags.isEmpty()) out.add(new Group("⭐ " + mine.get(i)[0], tags, i));
        }
        for (int i = 0; i < Tags.GROUPS.length; i++) {
            out.add(new Group(Tags.GROUPS[i][0], split(Tags.GROUPS[i][1]), -1));
        }
        return out;
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<String>();
        String[] parts = s.split(" ");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].length() > 1) out.add(parts[i]);
        }
        return out;
    }

    private void fillGroups() {
        groupsCol.removeAllViews();
        builtBodies.clear();
        String q = query.trim().toLowerCase(Locale.ROOT);
        boolean searching = q.length() > 0;
        boolean any = false;
        List<Group> groups = collect();
        for (int i = 0; i < groups.size(); i++) {
            Group g = groups.get(i);
            List<String> shown = new ArrayList<String>();
            for (int k = 0; k < g.tags.size(); k++) {
                String t = g.tags.get(k);
                if (!searching || t.toLowerCase(Locale.ROOT).contains(q)) shown.add(t);
            }
            if (shown.isEmpty()) continue;
            any = true;
            groupsCol.addView(groupView(g, shown, searching));
        }
        if (!any) {
            TextView none = label("Ничего не найдено", 14, look.sub, false);
            none.setPadding(look.dp(4), look.dp(12), look.dp(4), look.dp(12));
            groupsCol.addView(none);
        }
        if (!searching) {
            TextView add = button("+ Свой набор", false);
            add.setOnClickListener(CreatorKit.click(new Runnable() {
                @Override
                public void run() {
                    askNewSet();
                }
            }));
            groupsCol.addView(add, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(6)));
        }
        updateInsert();
    }

    private View groupView(final Group g, final List<String> shown, boolean forceOpen) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(look.dp(14), look.dp(12), look.dp(14), look.dp(12));
        box.setBackground(look.box(look.card, look.rCard, true));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);

        TextView name = label(g.name, 15, look.accent, true);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(label(String.valueOf(shown.size()), 13, look.sub, false),
                lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, look.dp(10), 0));
        TextView all = label("Все", 13, look.text, true);
        all.setPadding(look.dp(10), look.dp(4), look.dp(10), look.dp(4));
        all.setBackground(look.box(look.chip, look.rChip, true));
        all.setClickable(true);
        row.addView(all, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, look.dp(8), 0));
        final TextView arrow = label("▾", 16, look.sub, false);
        row.addView(arrow);
        box.addView(row);

        final Flow body = new Flow(a, look.dp(8), look.dp(8));
        body.setPadding(0, look.dp(10), 0, 0);
        box.addView(body);

        final boolean[] isOpen = {forceOpen || open.contains(g.name)};
        final boolean[] built = {false};
        final Runnable apply = new Runnable() {
            @Override
            public void run() {
                arrow.setText(isOpen[0] ? "▾" : "▸");
                body.setVisibility(isOpen[0] ? View.VISIBLE : View.GONE);
                if (isOpen[0] && !built[0]) {
                    built[0] = true;
                    for (int i = 0; i < shown.size(); i++) body.addView(chipFor(shown.get(i)));
                    builtBodies.add(body);
                }
            }
        };
        apply.run();

        row.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                isOpen[0] = !isOpen[0];
                if (isOpen[0]) open.add(g.name);
                else open.remove(g.name);
                apply.run();
            }
        }));
        all.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                boolean every = true;
                for (int i = 0; i < shown.size(); i++) {
                    if (!picked.contains(shown.get(i))) every = false;
                }
                for (int i = 0; i < shown.size(); i++) {
                    if (every) picked.remove(shown.get(i));
                    else picked.add(shown.get(i));
                }
                isOpen[0] = true;
                open.add(g.name);
                apply.run();
                refreshAll();
            }
        }));
        if (g.customIndex >= 0) {
            row.setOnLongClickListener(CreatorKit.longClick(new Runnable() {
                @Override
                public void run() {
                    askDelete(g);
                }
            }));
        }

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = look.dp(10);
        box.setLayoutParams(p);
        return box;
    }

    private TextView chipFor(final String tag) {
        final TextView c = label(tag, 14 * look.textScale, look.text, false);
        c.setPadding(look.dp(12), look.dp(7), look.dp(12), look.dp(7));
        c.setTag(tag);
        c.setClickable(true);
        c.setContentDescription(tag);
        styleChip(c, picked.contains(tag));
        c.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                if (picked.contains(tag)) picked.remove(tag);
                else picked.add(tag);
                refreshAll();
            }
        }));
        c.setOnLongClickListener(CreatorKit.longClick(new Runnable() {
            @Override
            public void run() {
                boolean on = store.toggleFavorite(tag);
                toast(on ? tag + " в избранном" : tag + " убран из избранного");
                fillGroups();
            }
        }));
        return c;
    }

    private void styleChip(TextView c, boolean on) {
        if (on) {
            c.setBackground(look.box(look.accent, look.rChip, false));
            c.setTextColor(look.onAccent);
        } else {
            c.setBackground(look.box(look.chip, look.rChip, true));
            c.setTextColor(look.text);
        }
    }

    private void refreshAll() {
        for (int b = 0; b < builtBodies.size(); b++) {
            Flow body = builtBodies.get(b);
            for (int i = 0; i < body.getChildCount(); i++) {
                View v = body.getChildAt(i);
                if (v instanceof TextView && v.getTag() instanceof String) {
                    styleChip((TextView) v, picked.contains((String) v.getTag()));
                }
            }
        }
        updateInsert();
    }

    private void updateInsert() {
        if (insertBtn == null) return;
        int n = picked.size();
        insertBtn.setText(n > 0 ? "Вставить (" + n + ")" : "Выбери хештеги");
        insertBtn.setBackground(n > 0 ? look.box(look.accent, look.rButton, false) : look.box(look.chip, look.rButton, true));
        insertBtn.setTextColor(n > 0 ? look.onAccent : look.sub);
        if (statusLine != null) {
            if (n == 0) {
                statusLine.setText("Нажми на хештег, чтобы выбрать. Удерживай, чтобы добавить в избранное.");
                statusLine.setTextColor(look.sub);
            } else if (n > 5 && store.warnMany()) {
                statusLine.setText("Выбрано " + n + ". Обычно хватает 3–5 хештегов, остальные могут не помочь.");
                statusLine.setTextColor(look.accent);
            } else {
                statusLine.setText("Выбрано " + n + (n >= 3 && n <= 5 ? ". Хороший размер." : "."));
                statusLine.setTextColor(look.sub);
            }
        }
    }

    /**
     * Fills the selection up to five tags: two from the popular group, the rest from what the search found (or, with no search,
     * from the groups that are open, then from the recent ones). Not a promise of reach, only a quick start.
     */
    private void suggest() {
        try {
            String q = query.trim().toLowerCase(Locale.ROOT);
            List<String> pool = new ArrayList<String>();
            List<String> popular = split(Tags.GROUPS[0][1]);
            List<Group> groups = collect();
            for (int i = 0; i < groups.size(); i++) {
                Group g = groups.get(i);
                if (g.name.equals(Tags.GROUPS[0][0])) continue;
                boolean use = q.length() > 0 || open.contains(g.name) || g.name.startsWith("💛") || g.name.startsWith("🕘");
                if (!use) continue;
                for (int k = 0; k < g.tags.size(); k++) {
                    String t = g.tags.get(k);
                    if (q.length() > 0 && !t.toLowerCase(Locale.ROOT).contains(q)) continue;
                    if (!pool.contains(t)) pool.add(t);
                }
            }
            if (pool.isEmpty()) {
                Group g = groups.get(rnd.nextInt(groups.size()));
                pool.addAll(g.tags);
            }
            int before = picked.size();
            int goal = Math.max(before, 5);
            for (int tries = 0; tries < 2 && picked.size() < goal && !popular.isEmpty(); tries++) {
                picked.add(popular.get(rnd.nextInt(popular.size())));
            }
            int guard = 0;
            while (picked.size() < goal && !pool.isEmpty() && guard++ < 60) {
                picked.add(pool.remove(rnd.nextInt(pool.size())));
            }
            open.add(Tags.GROUPS[0][0]);
            fillGroups();
            refreshAll();
        } catch (Throwable t) {
            CreatorKit.fail("suggest", t);
        }
    }

    // ---- inserting ---------------------------------------------------------

    private void insert() {
        if (picked.isEmpty()) return;
        List<String> tags = new ArrayList<String>(picked);
        EditText f = target.get();
        int added = 0;
        if (f != null) {
            try {
                Editable e = f.getText();
                String[] have = e.toString().toLowerCase(Locale.ROOT).split("\\s+");
                HashSet<String> present = new HashSet<String>();
                for (int i = 0; i < have.length; i++) present.add(have[i]);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < tags.size(); i++) {
                    String t = tags.get(i);
                    if (present.contains(t.toLowerCase(Locale.ROOT))) continue;
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(t);
                    added++;
                }
                if (added > 0) {
                    if (store.insertMode() == Store.INSERT_END) {
                        int end = e.length();
                        String pre = end == 0 ? "" : (e.charAt(end - 1) == '\n' ? "" : "\n");
                        e.insert(end, pre + sb + " ");
                    } else {
                        int pos = f.getSelectionStart();
                        if (pos < 0 || pos > e.length()) pos = e.length();
                        String pre = (pos > 0 && !Character.isWhitespace(e.charAt(pos - 1))) ? " " : "";
                        e.insert(pos, pre + sb + " ");
                    }
                }
            } catch (Throwable t) {
                CreatorKit.fail("insert", t);
                added = 0;
            }
        }
        try {
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < tags.size(); i++) {
                if (i > 0) all.append(' ');
                all.append(tags.get(i));
            }
            copy("hashtags", all.toString());
            store.pushRecent(tags);
        } catch (Throwable t) {
            CreatorKit.fail("copy", t);
        }
        if (f == null) toast("Скопировано: " + tags.size());
        else if (added == 0) toast("Эти хештеги уже в поле");
        else toast("Вставлено: " + added);
        dismiss();
    }

    private void copy(String label, String text) {
        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
    }

    // ---- user sets ---------------------------------------------------------

    private void askNewSet() {
        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        final EditText name = field("Название набора");
        final EditText tags = field("Хештеги через пробел");
        form.addView(name);
        form.addView(tags, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));
        modal("Свой набор", form, "Сохранить", new Ok() {
            @Override
            public boolean run() {
                try {
                    String n = name.getText().toString().trim();
                    String t = Store.normalize(tags.getText().toString());
                    if (n.length() == 0) n = "Мой набор";
                    if (t.length() == 0) {
                        toast("Нет хештегов");
                        return false;
                    }
                    store.addCustom(n, t);
                    open.add("⭐ " + n);
                    fillGroups();
                    return true;
                } catch (Throwable e) {
                    CreatorKit.fail("save", e);
                    return true;
                }
            }
        });
    }

    private void askDelete(final Group g) {
        TextView msg = label(g.name, 15, look.text, false);
        modal("Удалить набор?", msg, "Удалить", new Ok() {
            @Override
            public boolean run() {
                try {
                    store.removeCustom(g.customIndex);
                    fillGroups();
                } catch (Throwable e) {
                    CreatorKit.fail("delete", e);
                }
                return true;
            }
        });
    }

    private EditText field(String hint) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        e.setTextColor(look.text);
        e.setHintTextColor(look.sub);
        e.setBackground(look.box(look.card, look.rChip, true));
        e.setPadding(look.dp(14), look.dp(10), look.dp(14), look.dp(10));
        return e;
    }

    /** A small centred dialog in the same style. The OK action returns true to close it. */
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
        TextView cancel = button("Отмена", false);
        cancel.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        }));
        TextView go = button(okLabel, true);
        go.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                if (ok.run()) d.dismiss();
            }
        }));
        btns.addView(cancel);
        btns.addView(go, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(8), 0, 0, 0));
        box.addView(btns);

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(look.dialogBg());
            int sw = a.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(sw - look.dp(40), look.dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.setDimAmount(0.5f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
    }

    // ---- the settings page -------------------------------------------------

    private View buildSettings() {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(look.dp(20), look.dp(18), look.dp(20), look.dp(14));

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label("Настройки", 22, look.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView done = button("Готово", true);
        done.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                settingsMode = false;
                render();
            }
        }));
        head.addView(done);
        col.addView(head, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));

        settingsScroll = new ScrollView(a);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        settingsScroll.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(settingsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        section(list, "Стиль");
        list.addView(pills(new String[]{"Авто", "Material 3", "Liquid Glass", "Fluent"}, store.style(), new Pick() {
            @Override
            public void on(int i) {
                store.setStyle(i);
                rerenderKeepingScroll();
            }
        }));
        section(list, "Тема");
        list.addView(pills(new String[]{"Авто", "Тёмная", "Светлая", "AMOLED"}, store.theme(), new Pick() {
            @Override
            public void on(int i) {
                store.setTheme(i);
                rerenderKeepingScroll();
            }
        }));

        section(list, "Цвет акцента");
        list.addView(accentRow());
        TextView note = label("Авто сейчас: " + look.styleName() + " (" + look.styleSource + "), акцент "
                + hex(look.accent) + " (" + look.accentSource + ").", 12, look.sub, false);
        list.addView(note, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));

        section(list, "Кнопка #");
        list.addView(pills(new String[]{"У поля", "Сверху справа", "Снизу справа"}, store.place(), new Pick() {
            @Override
            public void on(int i) {
                store.setPlace(i);
                rerenderKeepingScroll();
            }
        }));
        section(list, "Размер кнопки");
        list.addView(pills(new String[]{"Малая", "Средняя", "Большая"}, store.size(), new Pick() {
            @Override
            public void on(int i) {
                store.setSize(i);
                rerenderKeepingScroll();
            }
        }));
        section(list, "Где показывать кнопку #");
        final int[] scopes = {Store.SCOPE_POST, Store.SCOPE_LONG, Store.SCOPE_ALL};
        int sc = store.scope();
        list.addView(pills(new String[]{"Только описание видео", "Любые большие поля", "Везде, кроме поиска"},
                sc == Store.SCOPE_POST ? 0 : (sc == Store.SCOPE_LONG ? 1 : 2), new Pick() {
            @Override
            public void on(int i) {
                store.setScope(scopes[i]);
                rerenderKeepingScroll();
            }
        }));
        list.addView(label(sc == Store.SCOPE_POST
                ? "Кнопка появляется только когда пишешь описание к видео. В чатах, комментариях, поиске и профиле её нет, так приложение не нагружается."
                : (sc == Store.SCOPE_LONG ? "Кнопка появляется в любых больших полях, кроме чатов, комментариев и поиска. Включай, если в описании её нет."
                : "Кнопка появляется почти в любом поле, кроме поиска. Так нагрузка выше."), 12, look.sub, false),
                lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));

        section(list, "Вставка хештегов");
        list.addView(pills(new String[]{"Туда, где курсор", "В конец, с новой строки"}, store.insertMode(), new Pick() {
            @Override
            public void on(int i) {
                store.setInsertMode(i);
                rerenderKeepingScroll();
            }
        }));
        section(list, "Предупреждать, если выбрано больше 5");
        list.addView(pills(new String[]{"Да", "Нет"}, store.warnMany() ? 0 : 1, new Pick() {
            @Override
            public void on(int i) {
                store.setWarnMany(i == 0);
                rerenderKeepingScroll();
            }
        }));

        section(list, "Оформление окна");
        list.addView(label("Скругление углов", 12, look.sub, false));
        list.addView(pills(new String[]{"Меньше", "Обычное", "Больше"}, store.round(), new Pick() {
            @Override
            public void on(int i) {
                store.setRound(i);
                rerenderKeepingScroll();
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, look.dp(8)));
        list.addView(label("Размер хештегов", 12, look.sub, false));
        list.addView(pills(new String[]{"Мелкий", "Обычный", "Крупный"}, store.textSize(), new Pick() {
            @Override
            public void on(int i) {
                store.setTextSize(i);
                rerenderKeepingScroll();
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, look.dp(8)));
        list.addView(label("Яркость кнопки #", 12, look.sub, false));
        list.addView(pills(new String[]{"Яркая", "Мягкая", "Прозрачная"}, store.dim(), new Pick() {
            @Override
            public void on(int i) {
                store.setDim(i);
                rerenderKeepingScroll();
            }
        }), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(6), 0, 0));

        section(list, "Нагрузка");
        list.addView(pills(new String[]{"Авто (просит SafeNet)", "Всегда лёгкий режим"}, store.forceLite() ? 1 : 0, new Pick() {
            @Override
            public void on(int i) {
                store.setForceLite(i == 1);
                rerenderKeepingScroll();
            }
        }));
        list.addView(label("Лёгкий режим убирает размытие окна и реже двигает кнопку. SafeNet включает его сам, когда приложение тормозит.",
                12, look.sub, false), lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(8), 0, 0));

        section(list, "Мои наборы");
        TextView exp = button("Скопировать мои наборы", false);
        exp.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                String text = exportSets();
                if (text.length() == 0) {
                    toast("Своих наборов пока нет");
                    return;
                }
                copy("creatorkit-sets", text);
                toast("Наборы скопированы");
            }
        }));
        list.addView(exp, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        TextView imp = button("Вставить наборы из буфера", false);
        imp.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                int n = importSets();
                toast(n > 0 ? "Добавлено наборов: " + n : "В буфере нет наборов");
                rerenderKeepingScroll();
            }
        }));
        list.addView(imp, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));

        section(list, "Служебное");
        TextView diag = button("Скопировать данные margy t", false);
        diag.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                copy("margyt-data", Margy.dump(a));
                toast("Скопировано, отправь разработчику");
            }
        }));
        list.addView(diag, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        TextView fdiag = button("Скопировать данные о полях", false);
        fdiag.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                copy("creatorkit-fields", Where.dump());
                toast("Скопировано. Если кнопки нет в описании, отправь это разработчику");
            }
        }));
        list.addView(fdiag, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, look.dp(8)));
        TextView reset = button("Сбросить настройки", false);
        reset.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                TextView msg = label("Свои наборы и недавние хештеги останутся.", 14, look.text, false);
                modal("Сбросить настройки?", msg, "Сбросить", new Ok() {
                    @Override
                    public boolean run() {
                        store.resetSettings();
                        rerenderKeepingScroll();
                        return true;
                    }
                });
            }
        }));
        list.addView(reset);

        if (settingsY > 0) {
            final int y = settingsY;
            settingsScroll.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        settingsScroll.scrollTo(0, y);
                    } catch (Throwable t) {
                        CreatorKit.fail("scroll", t);
                    }
                }
            });
        }
        return col;
    }

    /** One line per set: "name|#tag #tag". */
    private String exportSets() {
        StringBuilder sb = new StringBuilder();
        List<String[]> mine = store.customSets();
        for (int i = 0; i < mine.size(); i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(mine.get(i)[0].replace('|', '/').replace('\n', ' ')).append('|').append(mine.get(i)[1]);
        }
        return sb.toString();
    }

    /** Adds the sets found in the clipboard (see exportSets); a set with the same name is skipped. Returns how many were added. */
    private int importSets() {
        int added = 0;
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return 0;
            ClipData cd = cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0) return 0;
            CharSequence cs = cd.getItemAt(0).coerceToText(a);
            if (cs == null || cs.length() > 20000) return 0;
            List<String[]> have = store.customSets();
            String[] lines = cs.toString().split("\n");
            for (int i = 0; i < lines.length && added < 30; i++) {
                int bar = lines[i].indexOf('|');
                if (bar <= 0) continue;
                String name = lines[i].substring(0, bar).trim();
                String tags = Store.normalize(lines[i].substring(bar + 1));
                if (name.length() == 0 || name.length() > 40 || tags.length() == 0) continue;
                boolean dup = false;
                for (int k = 0; k < have.size(); k++) {
                    if (have.get(k)[0].equalsIgnoreCase(name)) dup = true;
                }
                if (dup) continue;
                store.addCustom(name, tags);
                have.add(new String[]{name, tags});
                added++;
            }
        } catch (Throwable t) {
            CreatorKit.fail("importSets", t);
        }
        return added;
    }

    private void rerenderKeepingScroll() {
        settingsY = settingsScroll == null ? 0 : settingsScroll.getScrollY();
        render();
    }

    private void section(LinearLayout list, String title) {
        TextView t = label(title, 13, look.sub, true);
        list.addView(t, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, look.dp(14), 0, look.dp(8)));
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
            p.setOnClickListener(CreatorKit.click(new Runnable() {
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
        auto.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                store.setAccent(0);
                rerenderKeepingScroll();
            }
        }));
        f.addView(auto, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(40)));

        boolean custom = chosen != 0;
        for (int i = 0; i < SWATCHES.length; i++) {
            final int col = SWATCHES[i];
            if (chosen == col) custom = false;
            f.addView(swatch(col, chosen == col), new ViewGroup.LayoutParams(look.dp(40), look.dp(40)));
        }

        TextView hexBtn = label(custom ? hex(chosen) : "HEX…", 14, custom ? look.onAccent : look.text, custom);
        hexBtn.setGravity(Gravity.CENTER);
        hexBtn.setPadding(look.dp(14), 0, look.dp(14), 0);
        hexBtn.setBackground(custom ? look.box(chosen, look.rChip, false) : look.box(look.chip, look.rChip, true));
        hexBtn.setClickable(true);
        hexBtn.setContentDescription("Свой цвет акцента");
        hexBtn.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                askHex();
            }
        }));
        f.addView(hexBtn, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(40)));
        return f;
    }

    private View swatch(final int color, boolean on) {
        View v = new View(a);
        v.setBackground(look.circle(color, look.text, on ? look.dp(3) : 0));
        v.setClickable(true);
        v.setContentDescription("Цвет " + hex(color));
        v.setOnClickListener(CreatorKit.click(new Runnable() {
            @Override
            public void run() {
                store.setAccent(color);
                rerenderKeepingScroll();
            }
        }));
        return v;
    }

    private void askHex() {
        final EditText e = field("Например E0806F");
        e.setSingleLine(true);
        modal("Свой цвет", e, "Применить", new Ok() {
            @Override
            public boolean run() {
                try {
                    String s = e.getText().toString().trim();
                    if (s.startsWith("#")) s = s.substring(1);
                    if (s.length() != 6) {
                        toast("Нужно 6 символов, например E0806F");
                        return false;
                    }
                    int c = Color.parseColor("#" + s) | 0xFF000000;
                    store.setAccent(c);
                    rerenderKeepingScroll();
                    return true;
                } catch (Throwable t) {
                    toast("Не получилось разобрать цвет");
                    return false;
                }
            }
        });
    }

    private static String hex(int c) {
        String s = Integer.toHexString(c & 0xFFFFFF).toUpperCase(Locale.ROOT);
        while (s.length() < 6) s = "0" + s;
        return "#" + s;
    }
}
