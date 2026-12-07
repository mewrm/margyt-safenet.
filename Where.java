package cat.mewrm.creatorkit;

import android.app.Activity;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decides whether a text field is the description of a video that is being posted, so that the "#" button
 * stays away from chats, comments, search and every other field of the app.
 *
 * Nothing here relies on the names of TikTok's own classes for the field itself. Four weak signals are added up:
 *  - the screen (activity) has "publish", "post" or "upload" in its class name;
 *  - the hint, content description or id name of the field talks about a description or a caption;
 *  - the screen has the buttons and rows of the posting screen (Post, Drafts, Hashtags, Mention ...);
 *  - the field is multi-line or tall.
 * Names that belong to chats, comments, search, profile and logins veto the field. The result is judged once per field
 * and remembered, and the screen is read at most once per judgement (at most a few hundred views).
 * The last few judgements are kept as text, so that a person can send them if the button does not show where it should.
 */
final class Where {
    private Where() {}

    static final class Verdict {
        boolean ok;
        int score;
        String reason = "";
        String info = "";
    }

    private static final String[] NEG = {
        "search", "поиск", "найти", "искать", "query", "comment", "коммент", "chat", "чат", "message", "сообщен", "msg",
        "reply", "ответ", "bio", "о себе", "nick", "ник", "username", "email", "phone", "телефон", "password", "парол",
        "sms", "promo", "промокод", "feedback", "отзыв", "report", "жалоб", "support", "поддержк", "display_name", "имя"
    };
    private static final String[] DESCR = {
        "descr", "описан", "caption", "describe", "опишите", "расскаж", "tell us", "about your video", "о видео", "о чём", "о чем"
    };
    private static final String[] CLASS_POS = {"publish", "post", "upload"};
    private static final String[] CLASS_NEG = {"chat", "search", "comment", "inbox", "profile", "login", "signup", "signin", "setting", "message", "conversation"};
    private static final String[] STRONG = {"опубликовать", "publish", "post", "опубликовать сейчас", "post now"};
    private static final String[] WEAK = {
        "черновики", "drafts", "хештеги", "hashtags", "упомянуть", "mention", "добавить место", "add location",
        "кто может смотреть это видео", "who can watch this video", "разрешить комментарии", "allow comments",
        "разрешить дуэты", "allow duet", "сохранить в черновики", "save draft"
    };

    private static final int MAX_NODES = 400;
    private static final int KEEP = 8;
    private static final List<String> LOG = new ArrayList<String>();

    // ---- the pure part (tested without a phone) ------------------------------

    static boolean has(String hay, String[] words) {
        if (hay == null || hay.length() == 0) return false;
        String s = hay.toLowerCase(Locale.ROOT);
        for (int i = 0; i < words.length; i++) {
            if (s.contains(words[i])) return true;
        }
        return false;
    }

    static boolean oneOf(String text, String[] words) {
        if (text == null) return false;
        String s = text.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < words.length; i++) {
            if (s.equals(words[i])) return true;
        }
        return false;
    }

    static int score(boolean classPos, boolean descr, int evidence, boolean big) {
        return (classPos ? 3 : 0) + (descr ? 2 : 0) + Math.min(3, evidence) + (big ? 1 : 0);
    }

    /** mode: Store.SCOPE_POST (strict), SCOPE_LONG (any big field) or SCOPE_ALL (everywhere but search). */
    static boolean decide(int mode, int score, boolean negative, boolean searchy, boolean big) {
        if (searchy) return false;
        if (mode == Store.SCOPE_ALL) return true;
        if (negative) return false;
        if (mode == Store.SCOPE_LONG) return score >= 3 || big;
        return score >= 4;
    }

    static boolean classPositive(String cls) {
        return has(cls, CLASS_POS) && !has(cls, CLASS_NEG);
    }

    static boolean classNegative(String cls) {
        return has(cls, CLASS_NEG);
    }

    // ---- the part that looks at views -----------------------------------------

    static Verdict judge(Activity a, EditText f, int mode) {
        Verdict v = new Verdict();
        try {
            int type = f.getInputType();
            int cls = type & InputType.TYPE_MASK_CLASS;
            if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) {
                return finish(v, a, f, "число, телефон или дата", false);
            }
            if (cls == InputType.TYPE_CLASS_TEXT) {
                int t = type & InputType.TYPE_MASK_VARIATION;
                if (t == InputType.TYPE_TEXT_VARIATION_PASSWORD || t == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        || t == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD || t == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                        || t == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || t == InputType.TYPE_TEXT_VARIATION_URI) {
                    return finish(v, a, f, "пароль, почта или адрес", false);
                }
            }
            boolean searchImeAction = (f.getImeOptions() & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH;

            String hint = str(f.getHint());
            String desc = str(f.getContentDescription());
            String idName = idName(f);
            String all = hint + " " + desc + " " + idName;
            String activity = a == null ? "" : a.getClass().getName();

            boolean searchy = searchImeAction || has(all, new String[]{"search", "поиск", "найти", "искать", "query"});
            boolean negative = has(all, NEG) || classNegative(activity);
            boolean classPos = classPositive(activity);
            boolean descr = has(all, DESCR);
            float density = f.getResources().getDisplayMetrics().density;
            boolean multi = (type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0 || f.getMaxLines() > 1;
            boolean big = multi || f.getHeight() >= 56 * density;

            int evidence = 0;
            if (mode != Store.SCOPE_ALL && !searchy && !negative) evidence = evidence(a, f);
            int sc = score(classPos, descr, evidence, big);
            boolean ok = decide(mode, sc, negative, searchy, big);
            v.score = sc;
            String why = searchy ? "поиск" : (negative ? "чат, комментарий, поиск или профиль" : (ok ? "похоже на описание видео" : "не похоже на описание видео"));
            return finish(v, a, f, why + " (баллы " + sc + ": экран " + (classPos ? 3 : 0) + ", подсказка " + (descr ? 2 : 0)
                    + ", кнопки экрана " + Math.min(3, evidence) + ", большое поле " + (big ? 1 : 0) + ")", ok);
        } catch (Throwable t) {
            CreatorKit.fail("judge", t);
            v.ok = false;
            v.reason = "ошибка при проверке";
            return v;
        }
    }

    private static Verdict finish(Verdict v, Activity a, EditText f, String why, boolean ok) {
        v.ok = ok;
        v.reason = why;
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(ok ? "ПОКАЗАТЬ" : "СКРЫТЬ").append(": ").append(why).append('\n');
            sb.append("  экран: ").append(a == null ? "?" : a.getClass().getName()).append('\n');
            sb.append("  подсказка: ").append(cut(str(f.getHint()), 60)).append('\n');
            sb.append("  описание: ").append(cut(str(f.getContentDescription()), 60)).append('\n');
            sb.append("  имя id: ").append(cut(idName(f), 60)).append('\n');
            sb.append("  тип ввода: ").append(f.getInputType()).append(", строк до ").append(f.getMaxLines())
                    .append(", размер ").append(f.getWidth()).append("x").append(f.getHeight()).append('\n');
            v.info = sb.toString();
            synchronized (LOG) {
                LOG.add(v.info);
                while (LOG.size() > KEEP) LOG.remove(0);
            }
        } catch (Throwable ignored) {
            // the note is optional
        }
        return v;
    }

    /** How many rows and buttons of the posting screen are on the screen (a count, 0 to 5). */
    private static int evidence(Activity a, EditText f) {
        int found = 0;
        try {
            View root = a == null ? null : a.findViewById(android.R.id.content);
            if (root == null) return 0;
            ArrayList<View> stack = new ArrayList<View>();
            stack.add(root);
            int seen = 0;
            boolean strong = false;
            java.util.HashSet<String> weak = new java.util.HashSet<String>();
            while (!stack.isEmpty() && seen < MAX_NODES) {
                View v = stack.remove(stack.size() - 1);
                seen++;
                if (v.getVisibility() != View.VISIBLE) continue;
                if (v instanceof ViewGroup) {
                    ViewGroup g = (ViewGroup) v;
                    for (int i = g.getChildCount() - 1; i >= 0; i--) {
                        View c = g.getChildAt(i);
                        if (c != null) stack.add(c);
                    }
                } else if (v instanceof TextView && !(v instanceof EditText)) {
                    CharSequence cs = ((TextView) v).getText();
                    if (cs == null || cs.length() == 0 || cs.length() > 40) continue;
                    String s = cs.toString();
                    if (oneOf(s, STRONG)) strong = true;
                    else if (oneOf(s, WEAK)) weak.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
            found = (strong ? 2 : 0) + weak.size();
        } catch (Throwable t) {
            CreatorKit.fail("evidence", t);
        }
        return found;
    }

    private static String idName(EditText f) {
        try {
            if (f.getId() != View.NO_ID) {
                String n = f.getResources().getResourceEntryName(f.getId());
                return n == null ? "" : n;
            }
        } catch (Throwable ignored) {
            // a field without a readable id name is judged by the rest
        }
        return "";
    }

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString();
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** The last judgements as text, for the "copy data about the field" button. */
    static String dump() {
        StringBuilder sb = new StringBuilder("Creator Kit ").append(CreatorKit.VERSION).append(", проверка полей (последние)\n");
        synchronized (LOG) {
            if (LOG.isEmpty()) sb.append("пока ни одно поле не проверялось\n");
            for (int i = 0; i < LOG.size(); i++) sb.append(LOG.get(i));
        }
        return sb.toString();
    }
}
