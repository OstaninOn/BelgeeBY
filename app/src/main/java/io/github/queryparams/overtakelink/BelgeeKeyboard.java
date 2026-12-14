package io.github.queryparams.overtakelink;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** In-panel keyboard: no system IME, no other window or display. */
final class BelgeeKeyboard extends FrameLayout {
    interface Actions {
        void insert(String value);
        void delete();
        void search();
        void hide();
    }

    private static final String[] LANG = {"RU", "EN", "BE"};
    private static final String[] NAMES = {"Русский (RU)", "English (EN)", "Беларуская (BE)"};
    private static final String[][] LETTERS = {
            {"й ц у к е н г ш щ з х ъ", "ф ы в а п р о л д ж э", "я ч с м и т ь б ю ё"},
            {"q w e r t y u i o p", "a s d f g h j k l", "z x c v b n m"},
            {"й ц у к е н г ш ў з х", "ф ы в а п р о л д ж э", "я ч с м і т ь б ю ё"}
    };
    private static final String[] SYMBOLS = {
            "! @ # $ % ^ & * ( )", "- _ + = / : ; \" ' ?", "[ ] { } < > | \\ ~ `"
    };
    private final Actions actions;
    private final LinearLayout rows;
    private LinearLayout languageMenu;
    private int language = 0;
    private boolean shifted, symbols;

    BelgeeKeyboard(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setFocusable(false);
        setBackground(shape(0xFF171B22, 14, 0xFF262C36));
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(7), dp(6), dp(7), dp(6));
        addView(rows, new FrameLayout.LayoutParams(-1, -1));
        int saved = context.getSharedPreferences("belgee_keyboard", Context.MODE_PRIVATE).getInt("language", 0);
        language = saved >= 0 && saved < LANG.length ? saved : 0;
        rebuild();
    }

    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private StateListDrawable background(boolean blue) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, shape(blue ? 0xFF448AFF : 0xFF505A6B, 9, 0xFF7AA9FF));
        d.addState(new int[]{}, shape(blue ? 0xFF1264F5 : 0xFF2C323D, 9, blue ? 0xFF287BFF : 0xFF414957));
        return d;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER);
        rows.addView(row, new LinearLayout.LayoutParams(-1, 0, 1f));
        return row;
    }

    private void key(LinearLayout row, String label, float weight, boolean blue, Runnable click) {
        TextView v = new TextView(getContext());
        v.setText(label);
        v.setTextColor(Color.WHITE);
        v.setTextSize(label.length() > 3 ? 20 : 26);
        v.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setFocusable(false);
        v.setFocusableInTouchMode(false);
        v.setBackground(background(blue));
        v.setOnClickListener(w -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, weight);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        row.addView(v, p);
    }

    private void letters(LinearLayout row, String line) {
        for (String raw : line.split(" ")) {
            final String value = shifted && !symbols ? raw.toUpperCase(java.util.Locale.ROOT) : raw;
            key(row, value, 1f, false, () -> {
                closeLanguages();
                actions.insert(value);
                if (shifted && !symbols) { shifted = false; rebuild(); }
            });
        }
    }

    private void rebuild() {
        closeLanguages();
        rows.removeAllViews();
        letters(row(), "1 2 3 4 5 6 7 8 9 0");
        String[] keys = symbols ? SYMBOLS : LETTERS[language];
        letters(row(), keys[0]);
        letters(row(), keys[1]);
        LinearLayout lower = row();
        key(lower, "⇧", 1.25f, shifted, () -> { shifted = !shifted; rebuild(); });
        letters(lower, keys[2]);
        key(lower, "⌫", 1.35f, false, () -> { closeLanguages(); actions.delete(); });
        LinearLayout bottom = row();
        key(bottom, "⌄", 0.9f, false, () -> { closeLanguages(); actions.hide(); });
        key(bottom, LANG[language] + " ▴", 1.25f, false, this::toggleLanguages);
        key(bottom, symbols ? "АБВ" : "?123", 1.25f, false, () -> { symbols = !symbols; shifted = false; rebuild(); });
        key(bottom, ",", 0.8f, false, () -> actions.insert(","));
        key(bottom, "Пробел", 4.1f, false, () -> actions.insert(" "));
        key(bottom, ".", 0.8f, false, () -> actions.insert("."));
        key(bottom, "Найти", 2.4f, true, () -> { closeLanguages(); actions.search(); });
    }

    void closeLanguages() {
        if (languageMenu != null) { removeView(languageMenu); languageMenu = null; }
    }

    private void toggleLanguages() {
        if (languageMenu != null) { closeLanguages(); return; }
        languageMenu = new LinearLayout(getContext());
        languageMenu.setOrientation(LinearLayout.VERTICAL);
        languageMenu.setPadding(dp(5), dp(5), dp(5), dp(5));
        languageMenu.setBackground(shape(0xFF202630, 11, 0xFF71A7FF));
        for (int i = 0; i < LANG.length; i++) {
            final int selected = i;
            TextView item = new TextView(getContext());
            item.setText(NAMES[i] + (i == language ? "  ✓" : ""));
            item.setTextSize(20);
            item.setTextColor(Color.WHITE);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(12), 0, dp(8), 0);
            item.setFocusable(false);
            item.setBackground(shape(i == language ? 0xFF1256C7 : 0xFF202630, 7, Color.TRANSPARENT));
            languageMenu.addView(item, new LinearLayout.LayoutParams(-1, dp(42)));
            item.setOnClickListener(v -> {
                language = selected;
                getContext().getSharedPreferences("belgee_keyboard", Context.MODE_PRIVATE)
                        .edit().putInt("language", language).apply();
                symbols = shifted = false;
                rebuild();
            });
        }
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(244), -2, Gravity.BOTTOM | Gravity.LEFT);
        p.leftMargin = Math.max(dp(8), getWidth() / 13);
        p.bottomMargin = getHeight() / 5 + dp(5);
        addView(languageMenu, p);
    }
}
