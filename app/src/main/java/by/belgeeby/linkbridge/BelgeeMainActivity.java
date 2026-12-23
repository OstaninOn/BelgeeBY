package by.belgeeby.linkbridge;

import by.belgeeby.linkbridge.gap.GapService;
import android.app.AlertDialog;
import android.widget.EditText;
import android.text.InputType;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.andrerinas.openheadunit.R;
import com.andrerinas.openheadunit.main.SettingsActivity;
import com.andrerinas.openheadunit.utils.ToastUtils;


import by.belgeeby.linkbridge.link.EventLog;

/** Интерфейс OvertakeLink по макету: Статус · Настройки · Журнал и мастер первой настройки. */
public final class BelgeeMainActivity extends Activity {
    static final int BG = 0xFF0F1216, CARD = 0xFF181C22, LINE = 0xFF262B33, TEXT = 0xFFE8EAED, MUTED = 0xFFA0A8B3,
            ACCENT = 0xFFFF7A45, OK = 0xFF3DDC97, WARN = 0xFFFFB020, IDLE = 0xFF2E343D, DONATE = 0xFFFF8FB1;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout content;
    private GlassNavigation glassNavigation;
    private String screen = "status";
    /** Условия этой версии приняты: в «Условиях» — кнопка «Назад», а не «Принимаю». */
//    private boolean termsSeen;
//    /** Экран, на который вернёт «Назад» из условий, открытых кнопкой в шапке. */
//    private String beforeTerms = "status";
//    /** Экран, на который вернёт «Назад» из «Поддержать». */
    private String beforeDonate = "status";
    private int setupStep;
    /** Слушает ли сервер головного устройства Android Auto; null — ещё не проверили (не пугаем «выключен» зря). */
    private volatile Boolean aaServerUp;
    private long logVersion = -1;
    /** Состояние, с которым нарисован «Статус» или мастер: изменилось — перерисуем. */
    private String shownSignature = "";
    private TextView logView;
    private android.widget.ScrollView logScroll;
    private SettingsSection logSection;
    private boolean logSaving;
    private TextView screenLine;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            renderScreenLine();
            refreshLog(false);

            if (screen.equals("status") || screen.equals("setup")) {
                if (!screenSignature().equals(shownSignature)) {
                    render();
                }
            }

            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        UpdateInstaller.cleanup(this);
        super.onCreate(state);
        // Приняли эту версию условий — больше не показываем; изменились (Terms.VERSION) — спросят один раз заново.
        //termsSeen = Terms.accepted(this) || state != null && state.getBoolean("termsSeen");
        EventLog.init(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        LinearLayout head = row();
        head.setPadding(dp(20), dp(16), dp(16), dp(8));
        LinearLayout title = new LinearLayout(this);
        title.setOrientation(LinearLayout.VERTICAL);
        TextView logo = text("AA-FreeTUGA", 22, TEXT, true);
        logo.setText(android.text.Html.fromHtml(
                "<font color='#FFFFFF'>AA-Free</font><font color='#E53935'>TUGA</font>", 0));
        title.addView(logo);
        screenLine = text("", 12, MUTED, false);
        title.addView(screenLine);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout buttons = row();
        head.addView(buttons);
        // «Поддержать» — только в русском интерфейсе: перевод на карту Сбербанка — с российских карт.
        if (donateAvailable()) {
            // Заметно, но не кричит: розовая рамка и лёгкая заливка, как кнопка «Условия» рядом.
            TextView heart = text("\u2665\uFE0E", 18, 0xFFFF8FB1, true);
            heart.setGravity(Gravity.CENTER);
            heart.setIncludeFontPadding(false);
            heart.setContentDescription("Поддержать");
            GradientDrawable heartBg = round(0x26FF8FB1, 15);
            heartBg.setStroke(dp(1), 0xFFFF8FB1);

            // Keep a 48 dp touch area around the visible 50 x 32 dp badge.
            heart.setBackground(new android.graphics.drawable.InsetDrawable(
                    heartBg, 0, dp(8), 0, dp(8)));
            heart.setPadding(0, 0, 0, 0);
            heart.setOnClickListener(v -> {
                if (!screen.equals("donate")) {
                    beforeDonate = screen;
                }
                show("donate");
            });
            LinearLayout.LayoutParams hlp =
                    new LinearLayout.LayoutParams(dp(50), dp(48));

            hlp.gravity = Gravity.CENTER_VERTICAL;
            hlp.rightMargin = dp(12);
            buttons.addView(heart, hlp);
        }
        TextView help = new TextView(this) {

            private final android.graphics.Paint paint =
                    new android.graphics.Paint(
                            android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);

                canvas.save();
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                canvas.scale(dp(20) / 24f, dp(20) / 24f);
                canvas.translate(-12f, -12f);

                paint.setColor(0xFF42A5F5);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(2f);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);

                // USB
                canvas.drawLine(12, 21, 12, 3, paint);

                canvas.drawLine(12, 3, 9, 6, paint);
                canvas.drawLine(12, 3, 15, 6, paint);

// Левая ветка
                canvas.drawLine(12, 16, 5, 10, paint);
                canvas.drawLine(5, 10, 5, 7, paint);
                canvas.drawCircle(5, 5, 1.5f, paint);

// Правая ветка
                canvas.drawLine(12, 12, 19, 7, paint);
                canvas.drawLine(19, 7, 19, 5, paint);
                canvas.drawRect(17.5f, 2, 20.5f, 5, paint);

// Нижний круг
                canvas.drawCircle(12, 21, 1.5f, paint);

                canvas.restore();
            }
        };
        help.setGravity(Gravity.CENTER);
        help.setPadding(0, 0, 0, 0);
        help.setIncludeFontPadding(false);
        help.setContentDescription("Инструкция по подключению");

        GradientDrawable helpBg = round(0x2642A5F5, 15);
        helpBg.setShape(GradientDrawable.OVAL);
        helpBg.setStroke(dp(1), 0xFF42A5F5);

        help.setBackground(helpBg);
        help.setOnClickListener(v -> showConnectionHelp());

        LinearLayout.LayoutParams helpParams =
                new LinearLayout.LayoutParams(dp(30), dp(30));

        helpParams.gravity = Gravity.CENTER_VERTICAL;

        buttons.addView(help, helpParams);
        root.addView(head);
        // Узкий экран или крупный шрифт: название с кнопками в строку не влезает — кнопки строкой под ним. Решает
        // ширина шапки, а не перенос названия: окно расширили — снова одна строка.
        head.addOnLayoutChangeListener((v, l, tp, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && head.getTag() != null) {
                return;
            }
            // Ширина по тексту и отступам, без пробного измерения: оно перестроило бы текст уже показанных кнопок.
            int need = textWidth(logo);
            for (int i = 0; i < buttons.getChildCount(); i++) {
                TextView bt = (TextView) buttons.getChildAt(i);
                ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) bt.getLayoutParams();
                need += (m.width > 0 ? m.width : textWidth(bt) + bt.getPaddingLeft() + bt.getPaddingRight())
                        + m.leftMargin + m.rightMargin;
            }
            boolean stack = need > r - l - head.getPaddingLeft() - head.getPaddingRight();
            if (Boolean.valueOf(stack).equals(head.getTag())) {
                return;
            }
            head.setTag(stack);
            head.post(() -> {
                head.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
                title.setLayoutParams(stack
                        ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.setMargins(0, stack ? dp(10) : 0, 0, 0);
                buttons.setLayoutParams(blp);
            });
        });

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(16));
        scroll.addView(content);
        scroll.setClipToPadding(false);
        FrameLayout page = new FrameLayout(this);
        page.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        root.addView(page, new LinearLayout.LayoutParams(-1, 0, 1f));
        glassNavigation = new GlassNavigation(this, scroll, content,
                getString(R.string.ol_tab_status), getString(R.string.ol_tab_settings), this::show);
        FrameLayout.LayoutParams navParams = new FrameLayout.LayoutParams(
                -1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        navParams.setMargins(dp(20), 0, dp(20), dp(10));
        page.addView(glassNavigation, navParams);
        page.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int navWidth = Math.min(dp(420), Math.max(1, r - l - dp(40)));
            if (navParams.width != navWidth) {
                navParams.width = navWidth;
                glassNavigation.setLayoutParams(navParams);
            }
        });
        FrameLayout frame = new FrameLayout(this);
        frame.addView(root);
        setContentView(frame);
        if (state == null) {
            SplashOverlay.show(frame);
        }

        boolean firstRun = !LinkPreferences.get(BelgeeMainActivity.this).getBoolean("setupDone", false);
        show(firstRun ? "setup" : "status");
    }

//    @Override
//    protected void onSaveInstanceState(Bundle out) {
//        super.onSaveInstanceState(out);
//        out.putBoolean("termsSeen", termsSeen);
//    }

    @Override
    protected void onResume() {
        super.onResume();
        checkAaServer();
        // Вывод в GAP Smart Tool выбран и не остановлен руками — служба ждёт его (после перезапуска телефона тоже).
        if (GapService.selected(this) && !GapService.stoppedByUser(this) && GapService.state() == BelgeeLinkService.State.WAITING) {
            startForegroundService(new Intent(this, GapService.class).setAction(GapService.ACTION_START));
        }
        UpdateCheck.maybeCheck(this);
        ui.post(refresh);
        UpdateInstaller.visible(this, true);
    }

    @Override
    protected void onPause() {
        UpdateInstaller.visible(this, false);
        ui.removeCallbacks(refresh);
        super.onPause();
    }

    private void show(String id) {
        screen = id;
        glassNavigation.select(id);
        render();
    }

    /** Под названием — место для Android Auto: у GAP Smart Tool — что он прислал, у кабеля — что сообщило ГУ. */
    private void renderScreenLine() {
        android.content.SharedPreferences p = LinkPreferences.get(BelgeeMainActivity.this);
        if (GapService.selected(this)) {
            String gap = p.getString(GapService.PREF_GAP_SCREEN, null);
            setIfChanged(screenLine, gap == null ? getString(R.string.ol_gap_never) : getString(R.string.ol_gap_screen, gap));
        } else {
            String car = p.getString("carScreen", null);
            setIfChanged(screenLine, car == null ? getString(R.string.ol_car_never) : getString(R.string.ol_car_screen, car));
        }
    }

    /** Тот же текст не ставим: лишняя перекладка экрана раз в секунду. */
    private static void setIfChanged(TextView v, String s) {
        if (!s.contentEquals(v.getText())) {
            v.setText(s);
        }
    }

    private void render() {
        renderScreenLine();
        shownSignature = screenSignature();
        expandedSettings = null;
        logButton = null;
        logClearButton = null;
        logView = null;
        logScroll = null;
        logSection = null;
        glassNavigation.refreshGlass();
        content.removeAllViews();

        switch (screen) {
            case "setup": renderSetup(); break;
            case "donate": renderDonate(); break;
            case "settings": renderSettings(); break;
            default: renderStatus();
        }
    }

    // ---------- Статус ----------

    private void renderStatus() {
        String update = UpdateCheck.availableVersion(this);
        if (update != null) {
            LinearLayout u = card();
            u.addView(text("Доступна новая версия AA-FreeTUGA " + update, 16, TEXT, true));
            u.addView(text(getString(R.string.ol_update_note), 13, MUTED, false));
            String changelog = UpdateCheck.changelog(this);

            TextView details = text(
                    changelog.isEmpty()
                            ? "Описание обновления отсутствует"
                            : changelog,
                    14, TEXT, false
            );

            details.setPadding(dp(12), dp(12), dp(12), dp(12));
            details.setBackground(round(LINE, 12));
            details.setVisibility(View.GONE);

            u.addView(button("Что нового", false, v -> {
                boolean opened = details.getVisibility() == View.VISIBLE;
                details.setVisibility(opened ? View.GONE : View.VISIBLE);
                ((Button) v).setText(opened ? "Что нового" : "Свернуть");
            }));

            u.addView(details);
            Button get = button(UpdateInstaller.label(this), true, null);

            UpdateInstaller.Progress progress = state ->
                    get.setText(state == null ? UpdateInstaller.label(this) : state);

            UpdateInstaller.attach(progress);
            get.setOnClickListener(v -> UpdateInstaller.start(this, progress));

            u.addView(get);
            content.addView(u, cardLp());
        }
        boolean gap = GapService.selected(this);
        BelgeeLinkService.State st = gap ? GapService.state() : BelgeeLinkService.state();
        LinearLayout card = card();
        int done = connectionSteps(gap, st);
        boolean ready = done == 4;
        boolean aaOff = done < 3 && st != BelgeeLinkService.State.RUNNING && Boolean.FALSE.equals(aaServerUp);
        String title = ready ? "Подключено" : gap ? GapService.title(this) : "Подключите USB";
        TextView heading = text(title, 19, ready ? OK : gap ? TEXT : 0xFFFF5B61, true);
        heading.setGravity(Gravity.CENTER);
        card.addView(heading, -1, -2);

        String detail = gap ? GapService.detail(this) : BelgeeLinkService.detail(this);
        if (!gap && getString(R.string.ol_plug_cable).equals(detail)) detail = "";
        if (!gap && getString(R.string.ol_car_not_found).equals(detail)) detail = "Машина не найдена";
        if (aaOff) statusMessage(card, getString(R.string.ol_aa_server_off), WARN);
        if (detail != null && !detail.trim().isEmpty()) statusMessage(card, detail, MUTED);

        String[] labels = gap
                ? new String[]{"Wi-Fi", "GAP Smart Tool", "Android Auto", getString(R.string.ol_step_video)}
                : new String[]{"USB", "Головное устройство", "Android Auto", getString(R.string.ol_step_video)};
        for (int i = 0; i < labels.length; i++) {
            addStatusBlock(card, labels[i], i < done, i == 0, i == labels.length - 1);
        }
        if (aaOff) {
            card.addView(button(getString(R.string.ol_open_aa), true, v -> openAndroidAuto()));
        }
        if (gap) card.addView(gapServiceButton(st, !aaOff));
        content.addView(card, cardLp());
        renderReady();
    }

    private void addStatusBlock(LinearLayout card, String title, boolean complete,
                                boolean first, boolean last) {
        int tint = complete ? OK : 0xFFFFD45B;
        LinearLayout step = row();
        step.setMinimumHeight(dp(36));
        step.setPadding(dp(12), dp(5), dp(12), dp(5));
        GradientDrawable fill = round(complete ? 0xFF16382F : 0xFF393323, 12);
        fill.setStroke(dp(1), complete ? 0x803DDC97 : 0x80FFD45B);
        step.setBackground(fill);
        step.setClickable(false);
        step.setFocusable(false);
        step.setContentDescription(title + (complete ? ", готово" : ", ожидание"));
        TextView label = text(title, 15, tint, true);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        step.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        if (complete) {
            step.addView(settingsIcon("M4 12L9 17L20 6", tint), dp(18), dp(18));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(first ? 10 : 5);
        if (last) lp.bottomMargin = dp(3);
        card.addView(step, lp);
    }

    private void statusMessage(LinearLayout card, String message, int color) {
        TextView line = text(message, 13, color, false);
        line.setGravity(Gravity.CENTER);
        line.setPadding(0, dp(5), 0, 0);
        card.addView(line, -1, -2);
    }

    // Only read existing connection signals. No service starts or setting changes.
    private int connectionSteps(boolean gap, BelgeeLinkService.State state) {
        if (state == BelgeeLinkService.State.WAITING) return 0;
        if (gap && !GapService.clientConnected()) return 0;
        if (!gap && by.belgeeby.linkbridge.car.CarScreen.current() == null) return 1;
        boolean aa = com.andrerinas.openheadunit.App.Companion.provide(this)
                .getCommManager().getConnectionState().getValue()
                instanceof com.andrerinas.openheadunit.connection.CommManager.ConnectionState.TransportStarted;
        if (!aa) return 2;
        return state == BelgeeLinkService.State.RUNNING ? 4 : 3;
    }

    // USB follows accessory attach/detach. GAP still needs its own start/stop control.
    private Button gapServiceButton(BelgeeLinkService.State st, boolean primary) {
        return st != BelgeeLinkService.State.WAITING
                ? button(getString(R.string.ol_stop), false, v -> startService(new Intent(this, GapService.class).setAction(GapService.ACTION_STOP)))
                : button(getString(R.string.ol_gap_start), primary, v -> startForegroundService(new Intent(this, GapService.class)
                        .setAction(GapService.ACTION_START)));
    }

    private void styleManualConnect(Button manual, boolean primary) {
        styleGlassAction(manual, primary ? 0xFFFFCFAD : TEXT,
                primary ? new int[]{0xFFFFECD7, 0x99FFA36A, 0x42FF9661, 0xD6FFD5AC}
                        : new int[]{0xD9EFF6FF, 0x667B8697, 0x337F8EA5, 0xAAE2E9F7},
                primary ? new int[]{0xFA935D42, 0xFA583725, 0xFB412D25, 0xFB664332}
                        : new int[]{0xFA465060, 0xFB2A313D, 0xFB222831, 0xFB374150});
    }

    private void styleGlassAction(Button manual, int labelColor, int[] rim, int[] fill) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(10);
        manual.setLayoutParams(lp);
        manual.setGravity(Gravity.CENTER);
        manual.setMinWidth(0);
        manual.setMinimumWidth(0);
        manual.setTypeface(Typeface.DEFAULT_BOLD);
        manual.setTextColor(labelColor);
        GradientDrawable edge = new GradientDrawable(GradientDrawable.Orientation.TL_BR, rim);
        edge.setCornerRadius(dp(40));
        GradientDrawable lens = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, fill);
        lens.setCornerRadius(dp(39));
        android.graphics.drawable.LayerDrawable shell = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{edge, lens});
        int border = Math.max(1, dp(1));
        shell.setLayerInset(1, border, border, border, border);
        android.graphics.drawable.RippleDrawable ripple = new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x68FFF1E4), shell, round(Color.WHITE, 40));
        manual.setBackground(ripple);
        manual.setPadding(dp(24), dp(12), dp(24), dp(12));
        manual.setStateListAnimator(null);
        manual.setElevation(dp(3));
        android.animation.StateListAnimator states = new android.animation.StateListAnimator();
        android.animation.ObjectAnimator down = android.animation.ObjectAnimator.ofPropertyValuesHolder(
                manual, android.animation.PropertyValuesHolder.ofFloat("scaleX", .962f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY", .90f));
        down.setDuration(95);
        android.animation.ObjectAnimator up = android.animation.ObjectAnimator.ofPropertyValuesHolder(
                manual, android.animation.PropertyValuesHolder.ofFloat("scaleX", 1f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY", 1f));
        up.setDuration(320);
        up.setInterpolator(new android.view.animation.OvershootInterpolator(1.7f));
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled}, down);
        states.addState(new int[0], up);
        manual.setStateListAnimator(states);
    }

    /** The checklist is informational. Only the button opens the setup wizard. */
    private void renderReady() {
        LinearLayout ready = card();
        Check[] checks = checks();
        boolean complete = checks.length > 0;
        for (Check check : checks) complete &= check.ok;
        TextView heading = text(getString(R.string.ol_ready), 19,
                complete ? OK : 0xFFFF5B61, true);
        heading.setGravity(Gravity.CENTER);
        ready.addView(heading, -1, -2);
        for (int i = 0; i < checks.length; i++) {
            Check check = checks[i];
            addStatusBlock(ready, check.label, check.ok, i == 0, i == checks.length - 1);
        }

        Button grant = button(complete ? "Разрешения получены" : "Выдать разрешения", false, v -> {
            setupStep = 0;
            show("setup");
        });
        styleReadinessButton(grant, complete);
        grant.setTextSize(14);
        grant.setPadding(dp(9), dp(6), dp(9), dp(6));
        grant.setMinHeight(dp(48));
        grant.setMinimumHeight(dp(48));
        grant.setMaxWidth(Math.max(dp(132), (int) Math.ceil(grant.getPaint().measureText("Разрешения")) + dp(22)));
        ready.addView(grant);
        content.addView(ready, cardLp());
    }

    private void styleReadinessButton(Button grant, boolean complete) {
        if (complete) {
            styleGlassAction(grant, 0xFFE0FFED,
                    new int[]{0xFFDDFFED, 0xBE56F99F, 0x666BFFA6, 0xE2B1FFD8},
                    new int[]{0xFB258B5A, 0xFB14613C, 0xFC0F4931, 0xFB1B764A});
        } else {
            styleGlassAction(grant, 0xFFFFF1F1,
                    new int[]{0xFFFFE6E6, 0xD6FF6666, 0x66FF5757, 0xE2FFB2B2},
                    new int[]{0xFBD34B4B, 0xFB9E2C31, 0xFC771E29, 0xFBB6323D});
        }
    }

    static final class Check {
        final String label;
        final boolean ok;
        final String note;

        Check(String label, boolean ok, String okNote, String badNote) {
            this.label = label;
            this.ok = ok;
            this.note = ok ? okNote : badNote;
        }
    }

    private Check[] checks() {
        // Разрешение на уведомления появилось в Android 13; до него уведомления разрешены всегда.
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean battery = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        boolean usbDefault = LinkPreferences.get(BelgeeMainActivity.this).getBoolean("usbSeen", false);
        // Вывод в GAP идёт по Wi-Fi телефона: вместо проверки кабеля — на связи ли GAP Smart Tool (ГУ в сети
        // телефона). Включена ли раздача, на новых Android приложению не узнать — проверяем то, что нужно.
        boolean gap = GapService.selected(this);
        boolean bt = false;
        for (AudioDeviceInfo d : getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) bt = true;
        }
        return new Check[]{
                new Check(getString(R.string.ol_check_permissions), notif && mic,
                        getString(R.string.ol_check_permissions_ok), getString(R.string.ol_check_permissions_bad)),
                new Check(getString(R.string.ol_check_battery), battery, getString(R.string.ol_yes), getString(R.string.ol_check_battery_bad)),
                new Check(getString(R.string.ol_check_aa_server), Boolean.TRUE.equals(aaServerUp),
                        getString(R.string.ol_check_aa_server_ok), getString(R.string.ol_check_aa_server_bad)),
                gap ? new Check(getString(R.string.ol_check_hotspot), GapService.clientConnected(),
                        getString(R.string.ol_check_hotspot_ok), getString(R.string.ol_check_hotspot_bad))
                        : new Check(getString(R.string.ol_check_usb), usbDefault, getString(R.string.ol_yes), getString(R.string.ol_check_usb_bad)),
                new Check(getString(R.string.ol_check_bt), bt, getString(R.string.ol_check_bt_ok), getString(R.string.ol_check_bt_bad))
        };
    }

    private String screenSignature() {
        StringBuilder sb = new StringBuilder(BelgeeLinkService.state().name()).append('|').append(BelgeeLinkService.detail(this))
                .append('|').append(GapService.state().name()).append('|').append(GapService.detail(this))
                .append('|').append(UpdateCheck.availableVersion(this)).append('|').append(aaServerUp).append('|');
        boolean gap = GapService.selected(this);
        sb.append(gap).append('|').append(connectionSteps(gap,
                gap ? GapService.state() : BelgeeLinkService.state())).append('|');
        for (Check c : checks()) {
            sb.append(c.ok ? '1' : '0');
        }
        return sb.toString();
    }

    private void checkAaServer() {
        new Thread(() -> aaServerUp = AaServer.isListening(), "ol-aa-check").start();
    }

    // ---------- Условия использования ----------

//    private void renderTerms() {
//        LinearLayout card = card();
//        card.addView(text(getString(R.string.ol_terms_title), 22, TEXT, true));
//        TextView body = text(getString(R.string.ol_terms_text), 14, 0xFFC3C9D1, false);
//        body.setPadding(0, dp(12), 0, dp(12));
//        card.addView(body);
//        card.addView(text(getString(R.string.ol_terms_license, "github.com/" + "OstaninOn/BelgeeBY/blob/main/LICENSE"), 12, MUTED, false));
//        if (termsSeen) {
//            card.addView(button(getString(R.string.ol_back), false, v -> show(beforeTerms)));
//        } else {
//            card.addView(button(getString(R.string.ol_accept), true, v -> {
//                if (!Terms.accepted(this)) {
//                    EventLog.add("Условия использования приняты (версия " + Terms.VERSION + ")");
//                }
//                Terms.accept(this);
//                termsSeen = true;
//                boolean firstRun = !LinkPreferences.get(BelgeeMainActivity.this).getBoolean("setupDone", false);
//                show(firstRun ? "setup" : "status");
//            }));
//            card.addView(button(getString(R.string.ol_decline), false, v -> finishAndRemoveTask()));
//        }
//        content.addView(card, cardLp());
//    }

    // ---------- Поддержать ----------

    private boolean donateAvailable() {
        return true;
    }

    private void showConnectionHelp() {

        String instruction =

                "<font color='#E13935'><b>ANDROID AUTO НА ШТАТНЫХ ГОЛОВНЫХ УСТРОЙСТВАХ С QDLINK или CarbitLink</b></font><br><br>" +

                        "<b>Без установки чего-либо на ГУ.</b><br><br>" +

                        "Многие автомобили Geely и Belgee из коробки умеют только зеркалить экран телефона через фирменное приложение QDLink или CarbitLink. " +
                        "AA-FreeTUGA заменяет это приложение на телефоне и вместо зеркала показывает на экране машины полноценный Android Auto: " +
                        "карты, музыку, звонки, Ассистента — с управлением касаниями.<br><br>" +

                        "• Ничего не устанавливается на ГУ, машина не модифицируется.<br><br>" +
                        "• Работает, когда телефон заблокирован и лежит в кармане.<br><br>" +
                        "• Ассистент — фразой «Окей, Google» или значком микрофона на экране машины.<br><br>" +
                        "• Звук идёт в машину по Bluetooth, как обычно.<br><br>" +

                        "<font color='#E53935'><b>УСТАНОВКА И ПЕРВАЯ НАСТРОЙКА</b></font><br><br>" +

                        "<font color='#E53935'><b>1.</b></font> Установите приложение AA-FreeTUGA на телефон.<br><br>" +

                        "<font color='#E53935'><b>2.</b></font> Установите Android Auto из Google Play, если его ещё нет.<br><br>" +

                        "<font color='#E53935'><b>3.</b></font> Откройте AA-FreeTUGA. Мастер из пяти шагов проведёт по настройке:<br><br>" +

                        "• <b>Разрешения</b> — микрофон для голосовых команд и уведомления.<br><br>" +

                        "• <b>Батарея без ограничений</b> — иначе телефон может прерывать связь с автомобилем.<br><br>" +

                        "• <font color='#E53935'><b>Сервер Android Auto.</b></font> " +
                        "Откройте настройки Android Auto и 10 раз нажмите на номер версии, чтобы активировать режим разработчика. " +
                        "Затем нажмите на три точки в правом верхнем углу и выберите «Запустить сервер головного устройства».<br><br>" +

                        "<font color='#E53935'><b>Важно:</b></font> после перезагрузки телефона сервер необходимо запустить повторно.<br><br>" +

                        "• <b>Кабель</b> — подключение и выбор приложения по умолчанию.<br><br>" +

                        "• <b>Bluetooth</b> — телефон должен быть подключён к машине для передачи звука.<br><br>" +

                        "<font color='#E53935'><b>4.</b></font> Подключите телефон кабелем к USB-разъёму автомобиля. " +
                        "Android спросит, чем открыть. " +
                        "Выберите AA-FreeTUGA и нажмите «Всегда».<br><br>" +

                        "Родное приложение QDLink или CarbitLink на телефоне рекомендуется удалить.<br><br>" +

                        "<font color='#E53935'><b>5.</b></font> На головном устройстве откройте QDLink или CarbitLink. " +
                        "Изображение Android Auto будет отображаться в нём.<br><br>" +

                        "AA-FreeTUGA не дублирует экран телефона: на ГУ выводится Android Auto, работающий на телефоне.<br><br>" +

                        "<font color='#E53935'><b>6.</b></font> При первом подключении Android Auto попросит принять условия использования " +
                        "и предоставить доступ к уведомлениям. Выполните это на стоянке.<br><br>" +

                        "<font color='#E53935'><b>ЕЖЕДНЕВНОЕ ИСПОЛЬЗОВАНИЕ</b></font><br><br>" +

                        "Подключите телефон кабелем, откройте QDLink или CarbitLink на головном устройстве и дождитесь запуска Android Auto.<br><br>" +

                        "<font color='#E53935'><b>КНОПКИ НА РУЛЕ</b></font><br><br>" +

                        "Кнопки «Вперёд» и «Назад» автомобиль передаёт тому источнику звука, который выбран на головном устройстве. " +
                        "Они переключают треки, когда на ГУ открыт штатный Bluetooth-плеер.<br><br>" +

                        "Голосовая кнопка руля работает только в том случае, если автомобиль передаёт её телефону по Bluetooth. " +
                        "В противном случае используйте фразу «Окей, Google» или значок микрофона на экране автомобиля.<br><br>" +

                        "<font color='#E53935'><b>ТРЕБОВАНИЯ К ТЕЛЕФОНУ</b></font><br><br>" +

                        "• Android 11 или новее.<br><br>" +
                        "• Установленное приложение Android Auto.<br><br>" +
                        "• Процессор 2018 года или новее.<br><br>" +
                        "• От 4 ГБ оперативной памяти.<br><br>" +
                        "• Bluetooth для передачи звука и команд с руля.<br><br>" +
                        "• USB-кабель с поддержкой передачи данных, а не только зарядки.<br><br>" +
                        "• Интернет для карт и онлайн-сервисов Android Auto.<br><br>" +

                        "<font color='#E53935'><b>РЕЖИМЫ ВИДЕО</b></font><br><br>" +

                        "<b>Совместимый режим</b> — телефон распаковывает и заново сжимает видео. " +
                        "Для работы требуется аппаратный видеокодек H.264.<br><br>" +

                        "<b>Прямой 1080p</b> — телефон пересылает готовое видео Android Auto. " +
                        "Нагрузка на телефон меньше, задержка ниже, изображение чётче.<br><br>" +

                        "Если на экране автомобиля появляется чёрный экран — переключитесь на совместимый режим.</b></font><br><br>" +

                        "<font color='#E53935'><b>ЯЗЫК ИНТЕРФЕЙСА</b></font><br><br>" +

                        "Русский или английский — в зависимости от языка телефона.<br><br>" +

                        "<font color='#E53935'><b>О ПРИЛОЖЕНИИ</b></font><br><br>" +

                        "AA-FreeTUGA — бесплатный независимый любительский проект. " +
                        "Приложение не связано с Neusoft, Geely, Belgee или Google. " +
                        "QDLink, Geely, Belgee и Android Auto являются товарными знаками своих владельцев " +
                        "и упоминаются для указания совместимости.<br><br>" +

                        "Проект развивается и в будущем появится возможность подключения по wifi" +
                        "<br><br>" +

                        "<font color='#E53935'><b>ВНИМАНИЕ!</b></font><br><br>" +

                        "Используйте приложение на свой риск. AA-FreeTUGA распространяется «как есть», без каких-либо гарантий. " +
                        "Авторы не отвечают за последствия использования, в том числе за неисправности телефона, " +
                        "головного устройства, автомобиля и дорожные ситуации.<br><br>" +

                        "<font color='#E53935'><big><big><b>Не отвлекайтесь от дороги! Настраивайте приложение и Android Auto только на стоянке.</b></big></big></font>";

        android.app.Dialog dialog = new android.app.Dialog(this);

        dialog.requestWindowFeature(
                android.view.Window.FEATURE_NO_TITLE);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xFF101419);
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));

// Заголовок
        TextView title = text(
                "‹  Инструкция AA-FreeTUGA",
                25, 0xFF42A5F5, true);

        title.setPadding(0, dp(10), 0, dp(16));
        title.setOnClickListener(v -> dialog.dismiss());

        layout.addView(title);

// Прокручиваемая инструкция
        android.widget.ScrollView scroll =
                new android.widget.ScrollView(this);

        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);

        TextView description = text("", 14, TEXT, false);

        description.setText(
                android.text.Html.fromHtml(instruction, 0));

        description.setLineSpacing(dp(4), 1f);
        description.setPadding(0, dp(8), 0, dp(16));

        scroll.addView(description);

        layout.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        ));

// Нижняя кнопка
        TextView close = text(
                "Закрыть", 16, 0xFFFFFFFF, true);

        close.setGravity(Gravity.CENTER);
        close.setBackground(round(0xFFE53935, 12));
        close.setPadding(0, dp(14), 0, dp(14));
        close.setOnClickListener(v -> dialog.dismiss());

        LinearLayout.LayoutParams closeParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);

        closeParams.topMargin = dp(12);

        layout.addView(close, closeParams);

        dialog.setContentView(layout);
        dialog.show();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(
                    android.R.color.transparent);

            dialog.getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
    }

    private void renderDonate() {
        LinearLayout card = card();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = text("Поддержать AA-FreeTUGA", 18, TEXT, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);
        TextView body = text("Приложение бесплатное и останется бесплатным. Если оно вам помогает — можно поддержать автора любой суммой. Это добровольно и ни на что в приложении не влияет.",
                14, MUTED, false);
        body.setGravity(Gravity.CENTER);
        body.setPadding(dp(2), dp(4), dp(2), dp(6));
        card.addView(body);

        addDonateMethod(card, "Получатель", "ALIAKSANDR ASTANIN", true);

        addDonateCountry(card, "Переводы из России и Беларуси");
        addDonateMethod(card, "Сбер", "9112 3880 1824 0353", false);
        addDonateMethod(card, "СМП", "375255233200", false);
        addDonateMethod(card, "БЕЛКАРТ", "9112 3820 5020 2140", false);

        addDonateCountry(card, "Переводы из Казахстана");
        addDonateMethod(card, "Номер карты", "4916 9896 9484 5073", false);

        TextView thanks = text("Спасибо за поддержку!", 14, DONATE, true);
        thanks.setGravity(Gravity.CENTER);
        thanks.setPadding(0, dp(10), 0, dp(8));
        card.addView(thanks);

        LinearLayout actions = row();
        Button back = button(getString(R.string.ol_back), false, v -> show(beforeDonate));
        Button telegram = button("Telegram-канал", true, v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/FreeTUGA001"))));
        telegram.setBackground(round(0xFF197BAB, 14));
        telegram.setTextColor(Color.WHITE);
        for (Button item : new Button[]{back, telegram}) {
            item.setTextSize(14);
            item.setPadding(dp(6), dp(8), dp(6), dp(8));
            item.setMinHeight(dp(48));
            item.setMinimumHeight(dp(48));
        }
        actions.addView(back, new LinearLayout.LayoutParams(0, -2, 1f));
        actions.addView(new View(this), dp(10), 1);
        actions.addView(telegram, new LinearLayout.LayoutParams(0, -2, 1.65f));
        card.addView(actions, -1, -2);
        content.addView(card, cardLp());
    }

    private void addDonateCountry(LinearLayout card, String title) {
        TextView heading = text(title, 15, 0xFFFF5252, true);
        heading.setPadding(dp(3), dp(10), 0, dp(2));
        heading.setAccessibilityHeading(true);
        card.addView(heading, -1, -2);
    }

    private void addDonateMethod(LinearLayout card, String label, String value, boolean recipient) {
        String copyValue = recipient ? value : value.replace(" ", "");
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(dp(10), dp(6), dp(4), dp(6));
        details.addView(text(label, 12, recipient ? DONATE : MUTED, false));
        TextView number = text(value, 15, TEXT, true);
        number.setTextDirection(View.TEXT_DIRECTION_LTR);
        number.setFontFeatureSettings("tnum");
        details.addView(number);

        FrameLayout copy = new FrameLayout(this);
        copy.setMinimumWidth(dp(48));
        copy.setMinimumHeight(dp(48));
        copy.setFocusable(true);
        String description = "Скопировать · " + label;
        copy.setContentDescription(description);
        copy.setTooltipText(description);
        copy.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x45FFFFFF), null, round(Color.WHITE, 11)));
        TextView caption = text("Скопировать", 12, 0xFFFFB384, true);
        caption.setGravity(Gravity.CENTER);
        caption.setIncludeFontPadding(false);
        caption.setPadding(dp(8), dp(7), dp(8), dp(7));
        caption.setBackground(round(0x1FFF8743, 10));
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        copy.addView(caption, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        View glyph = settingsIcon("M9 8H19Q21 8 21 10V20Q21 22 19 22H9Q7 22 7 20V10Q7 8 9 8Z M4 16H3Q2 16 2 15V4Q2 2 4 2H14Q16 2 16 4V5", 0xFFFFB384);
        copy.addView(glyph, new FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER));
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(label, copyValue));
                ToastUtils.showToast(this, "Скопировано", Toast.LENGTH_SHORT, true);
            }
        });

        // Keep the entire value visible. On small screens only the copy label changes.
        LinearLayout line = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int available = View.MeasureSpec.getSize(widthSpec);
                int needed = textWidth(number) + textWidth(caption) + dp(48);
                boolean compact = View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.UNSPECIFIED
                        && available < needed;
                caption.setVisibility(compact ? View.GONE : View.VISIBLE);
                glyph.setVisibility(compact ? View.VISIBLE : View.GONE);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBackground(round(0xFF232932, 12));
        line.setPadding(0, 0, dp(5), 0);
        line.addView(details, new LinearLayout.LayoutParams(0, -2, 1f));
        line.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4);
        card.addView(line, lp);
    }

    // ---------- Первая настройка ----------

    private void renderSetup() {
        int[][] steps = {
                {R.string.ol_setup_0_title, R.string.ol_setup_0_text, R.string.ol_setup_0_action},
                {R.string.ol_setup_1_title, R.string.ol_setup_1_text, R.string.ol_setup_1_action},
                {R.string.ol_setup_2_title, R.string.ol_setup_2_text, R.string.ol_setup_2_action},
                {R.string.ol_setup_3_title, R.string.ol_setup_3_text, R.string.ol_setup_3_action},
                {R.string.ol_setup_4_title, R.string.ol_setup_4_text, R.string.ol_setup_4_action}
        };
        // В режиме GAP шаг про кабель — про точку доступа.
        if (GapService.selected(this)) {
            steps[3] = new int[]{R.string.ol_setup_3_gap_title, R.string.ol_setup_3_gap_text, R.string.ol_setup_3_gap_action};
        }
        int[] s = steps[setupStep];
        content.addView(text(getString(R.string.ol_setup_progress, setupStep + 1, steps.length), 12, MUTED, false));
        LinearLayout bars = row();
        for (int i = 0; i < steps.length; i++) {
            View b = new View(this);
            b.setBackground(round(i <= setupStep ? ACCENT : IDLE, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(4), 1);
            lp.setMargins(dp(3), dp(12), dp(3), dp(12));
            bars.addView(b, lp);
        }
        content.addView(bars);
        content.addView(text(getString(s[0]), 24, TEXT, true));
        TextView body = text(getString(s[1]), 15, 0xFFC3C9D1, false);
        body.setPadding(0, dp(12), 0, dp(16));
        content.addView(body);
        Check current = checks()[setupStep];
        content.addView(checkRow(current));
        String label = setupButtonLabel(setupStep, current.ok, GapService.selected(this), getString(s[2]));
        Button action = button(label, false, v -> setupAction());
        styleReadinessButton(action, current.ok);
        content.addView(action);

        LinearLayout nav = row();
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(12), 0, dp(12), 0);
        Button back = setupNavButton(getString(R.string.ol_back), v -> {
            if (setupStep > 0) { setupStep--; render(); } else show("status");
        });
        Button next = setupNavButton(getString(setupStep == steps.length - 1
                ? R.string.ol_done : R.string.ol_next), v -> {
            if (setupStep < steps.length - 1) {
                nextSetupStep();
            } else {
                LinkPreferences.get(BelgeeMainActivity.this).edit().putBoolean("setupDone", true).apply();
                show("status");
            }
        });
        nav.addView(back, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nav.addView(new View(this), new LinearLayout.LayoutParams(dp(16), 1));
        nav.addView(next, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.topMargin = dp(24);
        content.addView(nav, navLp);
    }

    private Button setupNavButton(String title, View.OnClickListener tap) {
        Button item = button(title, false, tap);
        styleManualConnect(item, false);
        item.setTextSize(14);
        item.setMinHeight(dp(48));
        item.setMinimumHeight(dp(48));
        item.setPadding(dp(8), dp(8), dp(8), dp(8));
        return item;
    }

    private static String setupButtonLabel(int step, boolean ok, boolean gap, String action) {
        if (!ok) return action;
        switch (step) {
            case 0: return "Разрешено";
            case 1: return "Без ограничений";
            case 2: return "Сервер запущен";
            // usbSeen records a past attachment, not a live USB session.
            case 3: return gap ? "Подключено" : "USB уже подключали";
            case 4: return "Подключено";
            default: return action;
        }
    }

    private void setupAction() {
        try {
            switch (setupStep) {
                case 0:
                    if (checks()[0].ok) {
                        nextSetupStep();
                    } else {
                        requestPermissions(SETUP_PERMISSIONS, 1);
                    }
                    break;
                case 1:
                    if (checks()[1].ok) {
                        nextSetupStep();
                        break;
                    }
                    try {
                        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        // Некоторые прошивки не дают этот диалог — тогда общий список оптимизации батареи.
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                    break;
                case 2:
                    openAndroidAuto();
                    break;
                case 3:
                    if (!GapService.selected(this)) {
                        nextSetupStep();
                        break;
                    }
                    // Настройки раздачи — всегда: и включить, и посмотреть пароль сети для ГУ. Действие экрана раздачи
                    // не публичное, но есть у большинства прошивок; нет — общий раздел «Сеть».
                    try {
                        startActivity(new Intent("android.settings.TETHER_SETTINGS"));
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                    }
                    break;
                default:
                    startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            }
        } catch (Exception e) {
            ToastUtils.showToast(this, getString(R.string.ol_open_failed, e.getMessage()), Toast.LENGTH_LONG, true);
        }
    }

    private static final String[] SETUP_PERMISSIONS = Build.VERSION.SDK_INT >= 33
            ? new String[]{Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.RECORD_AUDIO}
            : new String[]{Manifest.permission.RECORD_AUDIO};

    private void nextSetupStep() {
        setupStep++;
        render();
    }

    /**
     * Отказ «больше не спрашивать» (или два отказа подряд): Android перестаёт показывать запрос, и кнопка
     * молчала бы. Тогда ведём в настройки приложения — там разрешения включаются вручную.
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != 1 || !screen.equals("setup")) {
            return;
        }
        boolean blocked = false;
        for (int i = 0; i < permissions.length; i++) {
            if (results[i] != PackageManager.PERMISSION_GRANTED && !shouldShowRequestPermissionRationale(permissions[i])) {
                blocked = true;
            }
        }
        if (checks()[0].ok) {
            // Keep the successful state visible until the user chooses to continue.
            render();
        } else if (blocked) {
            ToastUtils.showToast(this, getString(R.string.ol_permissions_in_settings), Toast.LENGTH_LONG, true);
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        } else {
            render();
        }
    }

    private void openAndroidAuto() {
        try {
            startActivity(AaServer.settingsIntent());
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:com.google.android.projection.gearhead")));
        }
    }

    // ---------- Настройки ----------

    // Compact phone settings. The currently expanded section belongs to this tab visit.
    private SettingsSection expandedSettings;

    private static final String ICON_UPDATE = "M20 5V11H14 M20 11A8 8 0 1 0 19 16";
    private static final String ICON_AUTO = "M3 16L4 10L7 5H17L20 10L21 16V19H18V17H6V19H3Z M4 10H20 M7 13H8 M16 13H17";
    private static final String ICON_PREVIEW = "M7 2H17Q19 2 19 4V20Q19 22 17 22H7Q5 22 5 20V4Q5 2 7 2Z M10 18H14";
    private static final String ICON_USB = "M8 3V8 M16 3V8 M5 8H19V11Q19 17 12 17Q5 17 5 11Z M12 17V21";
    private static final String ICON_SCREEN = "M4 4H20Q22 4 22 6V15Q22 17 20 17H4Q2 17 2 15V6Q2 4 4 4Z M12 17V21 M8 21H16";
    private static final String ICON_BOLT = "M14 2L4 14H11L10 22L20 10H13Z";
    private static final String ICON_ARROW = "M6 9L12 15L18 9";

    private View settingsIcon(String data, int color) {
        android.graphics.Path path = androidx.core.graphics.PathParser.createPathFromPathData(data);
        android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pen.setStyle(android.graphics.Paint.Style.STROKE);
        pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        pen.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        pen.setStrokeWidth(1.9f);
        pen.setColor(color);
        return new View(this) {
            @Override protected void onDraw(android.graphics.Canvas c) {
                c.save();
                c.scale(getWidth()/24f, getHeight()/24f);
                c.drawPath(path, pen);
                c.restore();
            }
        };
    }

    private final class SettingsSection {
        final LinearLayout box = card(), header = row();
        final LinearLayout body = new LinearLayout(BelgeeMainActivity.this);
        final TextView summary = text("", 13, OK, false);
        final View arrow = settingsIcon(ICON_ARROW, MUTED);
        android.animation.ValueAnimator animation;

        SettingsSection(LinearLayout parent, String icon, String title, String value) {
            box.setPadding(dp(13), 0, dp(13), 0);
            header.setMinimumHeight(dp(60));
            header.setPadding(0, dp(9), 0, dp(9));
            header.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x24FFFFFF), null, round(Color.WHITE, 12)));
            android.widget.FrameLayout badge = new android.widget.FrameLayout(BelgeeMainActivity.this);
            int tint = ICON_LOG.equals(icon) ? 0xFFFF6469 : ICON_UPDATE.equals(icon) ? 0xFF61A9FF : ICON_AUTO.equals(icon) ? 0xFF63DFAC
                    : ICON_PREVIEW.equals(icon) ? 0xFFC19BFF : ICON_USB.equals(icon) ? 0xFF59D5E7
                    : ICON_BOLT.equals(icon) ? 0xFFFFCC54 : ACCENT;
            badge.setBackground(round((tint & 0x00FFFFFF) | 0x22000000, 10));
            badge.addView(settingsIcon(icon, tint), new android.widget.FrameLayout.LayoutParams(
                    dp(21), dp(21), Gravity.CENTER));
            header.addView(badge, dp(34), dp(34));
            TextView label = text(title, 15, TEXT, true);
            label.setPadding(dp(10), 0, dp(5), 0);
            header.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            summary.setText(value);
            summary.setMaxWidth((int)(getResources().getDisplayMetrics().widthPixels * .35f));
            summary.setGravity(Gravity.END);
            header.addView(summary, -2, -2);
            LinearLayout.LayoutParams arrowLp = new LinearLayout.LayoutParams(dp(19), dp(19));
            arrowLp.leftMargin = dp(5);
            header.addView(arrow, arrowLp);
            box.addView(header, -1, -2);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setVisibility(View.GONE);
            body.setPadding(0, 0, 0, dp(12));
            View divider = new View(BelgeeMainActivity.this);
            divider.setBackgroundColor(LINE);
            body.addView(divider, -1, dp(1));
            box.addView(body, -1, -2);
            LinearLayout.LayoutParams lp = cardLp();
            lp.setMargins(0, dp(4), 0, dp(4));
            parent.addView(box, lp);
            header.setOnClickListener(v -> {
                SettingsSection old = expandedSettings;
                if (old != null) old.expand(false);
                expandedSettings = old == this ? null : this;
                if (expandedSettings == this) expand(true);
            });
        }

        TextView note(String message) {
            TextView t = text(message, 13, MUTED, false);
            t.setPadding(dp(2), dp(9), dp(2), dp(4));
            body.addView(t, -1, -2);
            return t;
        }

        void expand(boolean open) {
            if (open && this == logSection) refreshLog(true);
            if (animation != null) {
                animation.removeAllListeners();
                animation.cancel();
            }
            int from = body.getVisibility() == View.VISIBLE ? body.getHeight() : 0;
            body.setVisibility(View.VISIBLE);
            body.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, header.getWidth()), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int target = open ? body.getMeasuredHeight() : 0;
            arrow.animate().rotation(open ? 180f : 0f).setDuration(210).start();
            header.setSelected(open);
            body.getLayoutParams().height = from;
            animation = android.animation.ValueAnimator.ofInt(from, target);
            animation.setDuration(220);
            animation.setInterpolator(new android.view.animation.DecelerateInterpolator());
            animation.addUpdateListener(a -> {
                body.getLayoutParams().height = (Integer)a.getAnimatedValue();
                body.requestLayout();
            });
            animation.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    body.setVisibility(open ? View.VISIBLE : View.GONE);
                    body.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    body.requestLayout();
                    animation = null;
                    if (open) box.post(() -> {
                        if (expandedSettings == SettingsSection.this && box.isAttachedToWindow())
                            box.requestRectangleOnScreen(new android.graphics.Rect(0, 0,
                                    box.getWidth(), box.getHeight()), false);
                    });
                }
            });
            animation.start();
        }
    }

    // One checked row per group. No implicit state change before password confirmation.
    private final class SwitchGroup {
        final java.util.List<SwitchRow> rows = new java.util.ArrayList<>();
        final SettingsSection section;
        int selected;
        SwitchGroup(SettingsSection section, int initial) {
            this.section = section;
            selected = initial;
        }
        void add(String label, Runnable request) {
            int index = rows.size();
            SwitchRow item = new SwitchRow(label, selected == index);
            item.setOnClickListener(v -> {
                if (selected != index) request.run();
            });
            rows.add(item);
            section.body.addView(item, -1, -2);
        }
        void select(int index, String value) {
            selected = index;
            for (int i=0; i<rows.size(); i++) rows.get(i).update(i == index);
            section.summary.setText(value);
        }
    }

    private final class SwitchRow extends LinearLayout {
        boolean checked;
        float position;
        android.animation.ValueAnimator motion;
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final View track;
        SwitchRow(String label, boolean initial) {
            super(BelgeeMainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(54));
            setFocusable(true);
            setContentDescription(label);
            setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x20FFFFFF), null, round(Color.WHITE, 10)));
            checked = initial;
            position = initial ? 1f : 0f;
            TextView name = text(label, 14, TEXT, false);
            name.setPadding(dp(2), dp(9), dp(12), dp(9));
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            track = new View(BelgeeMainActivity.this) {
                @Override protected void onDraw(android.graphics.Canvas c) {
                    float w = getWidth(), h = getHeight(), r = h / 2f;
                    paint.setColor(androidx.core.graphics.ColorUtils.blendARGB(0xFFFF453A, 0xFF30D158, position));
                    c.drawRoundRect(0, 0, w, h, r, r, paint);
                    float cx = r + (w - h) * position;
                    paint.setColor(0x30000000);
                    c.drawCircle(cx, r + dp(1), r - dp(2), paint);
                    paint.setColor(Color.WHITE);
                    c.drawCircle(cx, r, r - dp(2), paint);
                }
            };
            addView(track, dp(49), dp(30));
        }
        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Switch");
            info.setCheckable(true);
            info.setChecked(checked);
        }
        void update(boolean enabled) {
            if (checked == enabled) return;
            checked = enabled;
            if (motion != null) motion.cancel();
            motion = android.animation.ValueAnimator.ofFloat(position, enabled ? 1f : 0f);
            motion.setDuration(190);
            motion.addUpdateListener(a -> {
                position = (Float)a.getAnimatedValue();
                track.invalidate();
            });
            motion.start();
            sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        }
    }

    private void renderSettings() {
        expandedSettings = null;
        SettingsSection updates = new SettingsSection(content, ICON_UPDATE, "Обновление приложения",
                com.andrerinas.openheadunit.BuildConfig.VERSION_NAME);
        Button check = button("Проверить обновления", false, null);

        check.setOnClickListener(v -> {
            check.setEnabled(false);
            check.setText("Проверяем обновления...");

            UpdateCheck.checkNow(this, ok -> {
                check.setEnabled(true);
                check.setText("Проверить обновления");

                String update = UpdateCheck.availableVersion(this);

                if (!ok) {
                    ToastUtils.showToast(this,
                            "Не удалось проверить обновления",
                            Toast.LENGTH_LONG, true);
                } else if (update != null) {
                    show("status");
                } else {
                    ToastUtils.showToast(this,
                            "У вас установлена актуальная версия",
                            Toast.LENGTH_LONG, true);
                }
            });
        });

        updates.body.addView(check);

        SettingsSection aa = new SettingsSection(content, ICON_AUTO, "Android Auto", "");
        aa.note(getString(R.string.ol_aa_note));
        aa.body.addView(button(getString(R.string.ol_aa_advanced), false,
                v -> startActivity(new Intent(this, SettingsActivity.class))));
        aa.body.addView(button(getString(R.string.ol_open_aa), false, v -> openAndroidAuto()));
        if (!AaScale.LOCK_SCALE) aa.body.addView(interfaceSize(), cardLp());

        SettingsSection preview = new SettingsSection(content, ICON_PREVIEW, "Предпросмотр интерфейса", "");
        preview.arrow.setRotation(-90f);
        preview.header.setOnClickListener(v -> {
            if (expandedSettings != null) {
                expandedSettings.expand(false);
                expandedSettings = null;
            }
            startActivity(new Intent(this, by.belgeeby.linkbridge.car.PhonePreviewActivity.class));
        });

        boolean gap = GapService.selected(this);
        SettingsSection output = new SettingsSection(content, ICON_USB, "Способ подключения", gap ? "Wi-Fi" : "USB");
        SwitchGroup connection = new SwitchGroup(output, gap ? 1 : 0);
        LinearLayout modes = new LinearLayout(this);
        modes.setOrientation(LinearLayout.VERTICAL);
        content.addView(modes, -1, -2);
        TextView info = text("", 13, MUTED, false);
        info.setPadding(dp(2), dp(6), dp(2), dp(4));
        Runnable refreshOutput = () -> {
            boolean wifi = GapService.selected(this);
            connection.select(wifi ? 1 : 0, wifi ? "Wi-Fi" : "USB");
            info.setText(getString(wifi ? R.string.ol_output_gap_note : R.string.ol_output_usb_note));
            modes.removeAllViews();
            addVideoSettings(modes, wifi);
        };
        connection.add(getString(R.string.ol_output_usb), () -> {
            setOutput(GapService.OUTPUT_USB);
            refreshOutput.run();
        });
        connection.add(getString(R.string.ol_output_gap), () -> showGapPassword(refreshOutput));
        output.body.addView(info, -1, -2);
        refreshOutput.run();
        addLogPanel();
    }

    private void addVideoSettings(LinearLayout modes, boolean gap) {
        if (gap) {
            boolean menu = GapService.menuEnabled(this);
            SettingsSection outputMode = new SettingsSection(modes, ICON_SCREEN,
                    "Экран GAP", menu ? "FreeTUGA" : "Android Auto");
            SwitchGroup layouts = new SwitchGroup(outputMode, menu ? 0 : 1);
            layouts.add("FreeTUGA с плеером", () -> {
                LinkPreferences.get(this).edit().putBoolean(GapService.PREF_GAP_MENU, true).apply();
                layouts.select(0, "FreeTUGA");
            });
            layouts.add("Только Android Auto", () -> {
                LinkPreferences.get(this).edit().putBoolean(GapService.PREF_GAP_MENU, false).apply();
                layouts.select(1, "Android Auto");
            });
            outputMode.note("После выбора переподключите GAP Smart Tool. Если меню не отображается, выберите «Только Android Auto».");
            SettingsSection quality = new SettingsSection(modes, ICON_SCREEN,
                    getString(R.string.ol_gap_video_title),
                    BelgeeLinkService.VIDEO_DIRECT.equals(GapService.videoMode(this)) ? "1080p" : "");
            quality.note(getString(R.string.ol_gap_video_note));
            quality.body.addView(button(getString(R.string.ol_gap_video_1080),
                    BelgeeLinkService.VIDEO_DIRECT.equals(GapService.videoMode(this)), v -> {
                        setGapVideo(BelgeeLinkService.VIDEO_DIRECT);
                        quality.summary.setText("1080p");
                    }));
            quality.note(getString(R.string.ol_gap_video_hint));
            return;
        }

        String mode = LinkPreferences.get(this).getString(
                BelgeeLinkService.PREF_VIDEO_MODE, BelgeeLinkService.VIDEO_DEFAULT);
        String[] codes = {BelgeeLinkService.VIDEO_DIRECT, BelgeeLinkService.VIDEO_TRANSCODE,
                BelgeeLinkService.VIDEO_UNIVERSAL};
        String[] shortNames = {"Atlas Pro", "Совместимый", "Универсальный"};
        int[] labels = {R.string.ol_video_direct, R.string.ol_video_transcode, R.string.ol_video_universal};
        int[] notes = {R.string.ol_video_direct_note, R.string.ol_video_transcode_note, R.string.ol_universal_note};
        int selected = codes[0].equals(mode) ? 0 : codes[2].equals(mode) ? 2 : 1;
        SettingsSection video = new SettingsSection(modes, ICON_SCREEN, "Режим отображения", shortNames[selected]);
        SwitchGroup display = new SwitchGroup(video, selected);
        TextView description = text(getString(notes[selected]), 13, MUTED, false);
        description.setPadding(dp(2), dp(5), dp(2), 0);
        for (int i=0; i<codes.length; i++) {
            final int index = i;
            display.add(getString(labels[i]), () -> {
                setVideoMode(codes[index]);
                display.select(index, shortNames[index]);
                description.setText(getString(notes[index]));
            });
        }
        video.body.addView(description, -1, -2);
        video.note(getString(R.string.ol_universal_hint));

        boolean fast = LinkPreferences.get(this).getBoolean(BelgeeLinkService.PREF_CARBIT_FAST, false);
        String normalLabel = "Авто · 30 FPS", fastLabel = "До 60 FPS";
        SettingsSection carbit = new SettingsSection(modes, ICON_BOLT, "CarbitLink", fast ? fastLabel : normalLabel);
        SwitchGroup fps = new SwitchGroup(carbit, fast ? 1 : 0);
        fps.add("Авто · по запросу ГУ, до 30 к/с", () -> {
            setCarbitFast(false);
            fps.select(0, normalLabel);
        });
        fps.add("1920 × 1080 · до 60 к/с", () -> {
            setCarbitFast(true);
            fps.select(1, fastLabel);
        });
        carbit.note("До 60 к/с при запросе Full HD и поддержке телефоном. Для применения переподключите USB.");
    }

    private void showGapPassword(Runnable confirmed) {
        EditText password = new EditText(this);

        password.setHint("Введите пароль");
        password.setSingleLine(true);
        password.setInputType(
                InputType.TYPE_CLASS_NUMBER |
                        InputType.TYPE_NUMBER_VARIATION_PASSWORD
        );

        LinearLayout container = new LinearLayout(this);
        container.setPadding(dp(24), dp(8), dp(24), 0);
        container.addView(password, new LinearLayout.LayoutParams(
                -1, -2));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Введите пароль")
                .setMessage("Для подключения wifi")
                .setView(container)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Подтвердить", null)
                .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(v -> {
                        if ("4140".equals(password.getText().toString())) {
                            dialog.dismiss();
                            setOutput(GapService.OUTPUT_GAP);
                            confirmed.run();
                        } else {
                            password.setError("Неверный пароль");
                            password.setText("");
                        }
                    });
        });

        dialog.show();
    }
    /** Вывод выбирается только вручную: в GAP Smart Tool — служба ждёт его по Wi-Fi; по кабелю — служба GAP останавливается. */
    private void setOutput(String output) {
        LinkPreferences.get(BelgeeMainActivity.this).edit().putString(GapService.PREF_OUTPUT, output).apply();
        EventLog.add("Вывод Android Auto: " + (GapService.OUTPUT_GAP.equals(output) ? "в GAP Smart Tool по Wi-Fi" : "по кабелю (QDLink / CarbitLink)"));
        if (GapService.OUTPUT_GAP.equals(output)) {
            // Экран и приёмник AA — у одного режима за раз. Останавливаем без оглядки на состояние: кабельное
            // подключение могло ещё открывать аксессуар (состояние пока WAITING) и запустилось бы уже при GAP.
            startService(new Intent(this, BelgeeLinkService.class).setAction(BelgeeLinkService.ACTION_STOP));
            startForegroundService(new Intent(this, GapService.class).setAction(GapService.ACTION_START));
        } else {
            // Так же без оглядки: служба GAP могла только что запуститься и ещё не объявить состояние.
            startService(new Intent(this, GapService.class).setAction(GapService.ACTION_STOP));
        }
    }

    /** «Масштаб Android Auto»: 50–100 % шагом 5, 100 % — как было; сохраняется при каждом изменении. */
    private LinearLayout interfaceSize() {
        LinearLayout card = card();
        card.addView(text(getString(R.string.ol_aa_size_title), 16, TEXT, true));
        TextView value = text(sizeLabel(AaScale.percent(this)), 14, TEXT, false);
        card.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setMax((AaScale.MAX - AaScale.MIN) / AaScale.STEP);
        bar.setProgress((AaScale.percent(this) - AaScale.MIN) / AaScale.STEP);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                int pct = AaScale.MIN + p * AaScale.STEP;
                value.setText(sizeLabel(pct));
                if (fromUser) {
                    LinkPreferences.get(BelgeeMainActivity.this).edit().putInt(AaScale.PREF, pct).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                EventLog.add("Масштаб Android Auto: " + AaScale.percent(BelgeeMainActivity.this) + " %");
            }
        });
        card.addView(bar);
        card.addView(text(getString(R.string.ol_aa_size_hint), 12, MUTED, false));
        return card;
    }

    private String sizeLabel(int pct) {
        return pct >= AaScale.MAX ? getString(R.string.ol_aa_size_default) : getString(R.string.ol_aa_size_value, pct);
    }

    private void setGapVideo(String mode) {
        LinkPreferences.get(BelgeeMainActivity.this).edit().putString(GapService.PREF_GAP_VIDEO, mode).apply();
        EventLog.add("Качество в GAP Smart Tool: " + mode);
    }

    private void setCarbitFast(boolean fast) {
        LinkPreferences.get(this).edit().putBoolean(BelgeeLinkService.PREF_CARBIT_FAST, fast).apply();
    }

    private void setVideoMode(String mode) {
        LinkPreferences.get(BelgeeMainActivity.this).edit().putString(BelgeeLinkService.PREF_VIDEO_MODE, mode).apply();
        EventLog.add("Режим видео: " + mode);
    }

    private static final String ICON_LOG =
            "M6 3H14L19 8V20Q19 21 18 21H6Q5 21 5 20V4Q5 3 6 3Z M14 3V8H19 M8 12H16 M8 16H14";

    private void addLogPanel() {
        logSection = new SettingsSection(content, ICON_LOG, "Журнал FreeTUGA",
                com.andrerinas.openheadunit.BuildConfig.VERSION_NAME);
        logSection.summary.setTextColor(MUTED);
        logSection.note("Здесь показаны последние 150 событий. В файл сохраняется весь журнал этой версии.");
        logScroll = new android.widget.ScrollView(this) {
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN)
                    getParent().requestDisallowInterceptTouchEvent(canScrollVertically(-1) || canScrollVertically(1));
                else if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL)
                    getParent().requestDisallowInterceptTouchEvent(false);
                return super.dispatchTouchEvent(event);
            }
        };
        logScroll.setBackground(round(0xFF101319, 12));
        logScroll.setVerticalScrollBarEnabled(true);
        logView = text("", 12, 0xFFE0E4EB, false);
        logView.setTypeface(android.graphics.Typeface.MONOSPACE);
        logView.setPadding(dp(10), dp(10), dp(10), dp(10));
        logScroll.addView(logView, -1, -2);
        logSection.body.addView(logScroll, -1, dp(200));
        LinearLayout actions = row();
        actions.setBaselineAligned(false);
        logClearButton = logAction("Очистить лог", true, v -> confirmLogClear());
        logButton = logAction("Скачать лог", false, v -> saveLog());
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -2, 1f);
        left.rightMargin = dp(4);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1f);
        right.leftMargin = dp(4);
        actions.addView(logClearButton, left);
        actions.addView(logButton, right);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(-1, -2);
        bar.topMargin = dp(10);
        logSection.body.addView(actions, bar);
        updateLogButton();
    }

    private Button logButton, logClearButton;
    private boolean logClearing;

    private Button logAction(String label, boolean gold, View.OnClickListener action) {
        Button b = button(label, false, action);
        styleGlassAction(b, gold ? 0xFF322000 : Color.WHITE,
                gold ? new int[]{0xFFFFFFDC, 0xFFFFDA42, 0xDEC78506, 0xFFFFF3A0}
                     : new int[]{0xFFFFE6E6, 0xFFFF8686, 0xD6FC343F, 0xFFFFC1C1},
                gold ? new int[]{0xFFFFF59A, 0xFFFFD83D, 0xFFF4AE11, 0xFFFFD956}
                     : new int[]{0xFFE44451, 0xFFBD2131, 0xFF9D1225, 0xFFD52C40});
        b.setPadding(dp(5), dp(6), dp(5), dp(6));
        b.setTextSize(14);
        b.setMaxLines(2);
        if (Build.VERSION.SDK_INT >= 26)
            b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setStateListAnimator(null);
        android.animation.ObjectAnimator pulse = android.animation.ObjectAnimator.ofPropertyValuesHolder(
                b, android.animation.PropertyValuesHolder.ofFloat("scaleX",1f,.95f,1.016f,.992f,1.003f,1f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY",1f,.87f,1.065f,.975f,1.009f,1f));
        pulse.setDuration(740L);
        pulse.setInterpolator(new android.view.animation.LinearInterpolator());
        b.setOnClickListener(v -> {
            if (logSaving || logClearing) return;
            pulse.cancel();
            pulse.start();
            action.onClick(v);
        });
        return b;
    }

    private void updateLogButton() {
        if (logButton == null || logClearButton == null) return;
        boolean idle = !logSaving && !logClearing;
        logButton.setEnabled(idle);
        logClearButton.setEnabled(idle);
        logButton.setText(logSaving ? "Сохранение…" : "Скачать лог");
        logClearButton.setText(logClearing ? "Очистка…" : "Очистить лог");
    }

    private void confirmLogClear() {
        if (logSaving || logClearing) return;
        new AlertDialog.Builder(this)
                .setTitle("Очистить лог?")
                .setMessage("Все записи журнала этой версии будут удалены. Скачанные файлы останутся в Загрузках.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Очистить", (dialog, which) -> clearFreeTugaLog())
                .show();
    }

    private void clearFreeTugaLog() {
        if (logSaving || logClearing) return;
        logClearing = true;
        updateLogButton();
        new Thread(() -> {
            String result;
            try {
                EventLog.clearForUser();
                result = "Лог очищен";
            } catch (Exception failure) {
                result = "Не удалось полностью очистить лог. Попробуйте ещё раз.";
            }
            String message = result;
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                logClearing = false;
                updateLogButton();
                refreshLog(true);
                ToastUtils.showToast(this, message, Toast.LENGTH_SHORT, true);
            });
        }, "FreeTUGA-clear-log").start();
    }

    private void refreshLog(boolean force) {
        if (logSection == null || expandedSettings != logSection || logView == null) return;
        long change = EventLog.version();
        if (!force && (change == logVersion || logScroll.canScrollVertically(1))) return;
        logVersion = change;
        String tail = EventLog.tail(150);
        logView.setText(tail.isEmpty() ? "Событий пока нет" : tail);
        android.widget.ScrollView target = logScroll;
        target.post(() -> {
            if (target == logScroll && expandedSettings == logSection)
                target.scrollTo(0, target.getChildAt(0).getHeight());
        });
    }

    private void saveLog() {
        if (logSaving || logClearing) return;
        logSaving = true;
        updateLogButton();
        android.content.Context appContext = getApplicationContext();
        new Thread(() -> {
            String result;
            try {
                result = "Сохранено в " + EventLog.export(appContext);
            } catch (Exception failure) {
                EventLog.error("Сохранение журнала FreeTUGA", failure);
                result = "Не удалось сохранить журнал. Проверьте свободное место.";
            }
            String message = result;
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                logSaving = false;
                updateLogButton();
                ToastUtils.showToast(this, message, Toast.LENGTH_LONG, true);
            });
        }, "FreeTUGA-export").start();
    }

    // ---------- элементы ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private static int textWidth(TextView t) {
        return (int) Math.ceil(android.text.Layout.getDesiredWidth(t.getText(), t.getPaint()));
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = round(CARD, 20);
        g.setStroke(dp(1), LINE);
        c.setBackground(g);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        return c;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(7), 0, dp(7));
        return lp;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? 0xFF1A0E08 : TEXT);
        GradientDrawable g = round(primary ? ACCENT : Color.TRANSPARENT, 14);
        if (!primary) g.setStroke(dp(1), 0xFF3A4049);
        b.setBackground(g);
        b.setOnClickListener(l);
        // Высота по тексту: длинная подпись переносится, а не обрезается.
        b.setMinHeight(dp(50));
        b.setMinimumHeight(dp(50));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), dp(10), dp(3), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private View checkRow(Check c) {
        LinearLayout r = row();
        r.setPadding(0, dp(7), 0, dp(7));
        TextView dot = text(c.ok ? "✓" : "!", 12, BG, true);
        dot.setGravity(Gravity.CENTER);
        dot.setBackground(round(c.ok ? OK : WARN, 10));
        r.addView(dot, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView l = text(c.label, 14, TEXT, false);
        l.setPadding(dp(10), 0, 0, 0);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.addView(text(c.note, 12, c.ok ? MUTED : WARN, false));
        return r;
    }
}
