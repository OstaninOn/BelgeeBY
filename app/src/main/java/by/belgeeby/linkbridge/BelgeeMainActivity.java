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
    private TextView[] tabs;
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
   // private long logVersion = -1;
    /** Состояние, с которым нарисован «Статус» или мастер: изменилось — перерисуем. */
    private String shownSignature = "";
    //private TextView logView;
    private TextView screenLine;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            renderScreenLine();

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
            heartBg.setShape(GradientDrawable.OVAL);
            heartBg.setStroke(dp(1), 0xFFFF8FB1);

            heart.setBackground(heartBg);
            heart.setOnClickListener(v -> {
                if (!screen.equals("donate")) {
                    beforeDonate = screen;
                }
                show("donate");
            });
            LinearLayout.LayoutParams hlp =
                    new LinearLayout.LayoutParams(dp(30), dp(30));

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

                canvas.drawLine(8, 3, 8, 8, paint);
                canvas.drawLine(16, 3, 16, 8, paint);
                canvas.drawLine(5, 8, 19, 8, paint);
                canvas.drawLine(7, 8, 7, 12, paint);
                canvas.drawLine(17, 8, 17, 12, paint);

                canvas.drawArc(7, 7, 17, 17,
                        0, 180, false, paint);

                canvas.drawLine(12, 17, 12, 22, paint);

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
                need += textWidth(bt) + bt.getPaddingLeft() + bt.getPaddingRight() + m.leftMargin + m.rightMargin;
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
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout nav = row();
        nav.setBackgroundColor(0xFF12161B);
        nav.setPadding(dp(8), dp(8), dp(8), dp(12));
        String[][] items = {
                {"status", getString(R.string.ol_tab_status)},
                {"settings", getString(R.string.ol_tab_settings)}
        };
        tabs = new TextView[items.length];
        for (int i = 0; i < items.length; i++) {
            String id = items[i][0];
            TextView t = text(items[i][1], 13, MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, dp(12));
            t.setOnClickListener(v -> show(id));
            tabs[i] = t;
            nav.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        root.addView(nav);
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
        String[] ids = {"status", "settings"};

        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setTextColor(ids[i].equals(id) ? ACCENT : MUTED);
        }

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
        // Сервер AA выключен — без него машина телефон не увидит: заголовок говорит об этом и даёт кнопку в Android Auto
        // (сам сервер включается только там). Текст службы под заголовком — как есть: в нём и её ошибки.
        boolean aaOff = st != BelgeeLinkService.State.RUNNING && Boolean.FALSE.equals(aaServerUp);
        card.addView(aaOff ? text(getString(R.string.ol_aa_server_off), 19, WARN, true)
                : text(gap ? GapService.title(this) : BelgeeLinkService.title(this), 19, TEXT, true));
        card.addView(text(gap ? GapService.detail(this) : BelgeeLinkService.detail(this), 13, MUTED, false));
        int done = st == BelgeeLinkService.State.RUNNING ? 4 : st == BelgeeLinkService.State.HANDSHAKE
                ? (gap && !GapService.clientConnected() ? 0 : 2) : 0;
        LinearLayout steps = new LinearLayout(this);
        steps.setOrientation(LinearLayout.VERTICAL);
        steps.setPadding(0, dp(12), 0, dp(8));

        String[] labels = gap
                ? new String[]{"Wi-Fi", "GAP Smart Tool", "Android Auto", getString(R.string.ol_step_video)}
                : new String[]{"USB", getString(R.string.ol_step_hu), "Android Auto", getString(R.string.ol_step_video)};

        for (int i = 0; i < labels.length; i++) {

            LinearLayout s = new LinearLayout(this);
            s.setOrientation(LinearLayout.HORIZONTAL);
            s.setGravity(Gravity.CENTER_VERTICAL);

            View circle = new View(this);

            circle.setBackground(round(
                    i < done ? OK :
                            (i == done && st == BelgeeLinkService.State.HANDSHAKE
                                    ? WARN : IDLE), 14));

            s.addView(circle, new LinearLayout.LayoutParams(
                    dp(28), dp(28)));

            TextView l = text(labels[i], 14,
                    i < done ? TEXT : MUTED, false);

            l.setGravity(Gravity.CENTER_VERTICAL);
            l.setPadding(dp(12), 0, 0, 0);

            s.addView(l);

            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);

            lp.bottomMargin = dp(12);

            steps.addView(s, lp);
        }

        card.addView(steps);
        if (aaOff) {
            card.addView(button(getString(R.string.ol_open_aa), true, v -> openAndroidAuto()));
        }
        card.addView(serviceButton(gap, st, !aaOff));
        content.addView(card, cardLp());
        renderReady();
    }

    /** Кнопка службы в карточке состояния: «Остановить», пока идёт работа, иначе — включить вывод / подключить вручную. */
    private Button serviceButton(boolean gap, BelgeeLinkService.State st, boolean primary) {
        if (gap) {
            return st != BelgeeLinkService.State.WAITING
                    ? button(getString(R.string.ol_stop), false, v -> startService(new Intent(this, GapService.class).setAction(GapService.ACTION_STOP)))
                    : button(getString(R.string.ol_gap_start), primary, v -> startForegroundService(new Intent(this, GapService.class)
                            .setAction(GapService.ACTION_START)));
        }
        if (st != BelgeeLinkService.State.WAITING) {
            return button(getString(R.string.ol_stop), false, v -> startService(new Intent(this, BelgeeLinkService.class)
                    .setAction(BelgeeLinkService.ACTION_STOP)));
        }
        return button(getString(R.string.ol_connect_manually), primary, v -> startForegroundService(new Intent(this, BelgeeLinkService.class)
                .setAction(BelgeeLinkService.ACTION_CONNECT_USB)));
    }

    /** «Готовность»: что из настройки сделано; строка сервера AA — сразу в Android Auto, остальное — в мастер. */
    private void renderReady() {
        LinearLayout ready = card();
        Check[] checks = checks();
        int okCount = 0;
        for (Check c : checks) {
            if (c.ok) okCount++;
        }
        LinearLayout h = row();
        h.addView(text(getString(R.string.ol_ready), 16, TEXT, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        h.addView(text(getString(R.string.ol_ready_count, okCount, checks.length) + (okCount < checks.length ? getString(R.string.ol_ready_fix) : ""), 13,
                okCount < checks.length ? WARN : OK, false));
        ready.addView(h);
        for (int i = 0; i < checks.length; i++) {
            View r = checkRow(checks[i]);
            if (i == AA_CHECK && Boolean.FALSE.equals(aaServerUp)) {
                r.setOnClickListener(v -> openAndroidAuto());
            }
            ready.addView(r);
        }
        ready.setOnClickListener(v -> { setupStep = 0; show("setup"); });
        content.addView(ready, cardLp());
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

    /** Место проверки сервера AA в {@link #checks()}. */
    private static final int AA_CHECK = 2;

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

                "<font color='#E13935'><b>ANDROID AUTO НА ШТАТНЫХ ГОЛОВНЫХ УСТРОЙСТВАХ С QDLINK</b></font><br><br>" +

                        "<b>Без установки чего-либо на ГУ.</b><br><br>" +

                        "Многие автомобили Geely и Belgee из коробки умеют только зеркалить экран телефона через фирменное приложение QDLink. " +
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
                        "Android спросит, чем открыть QDriveLink или AndroidLink. " +
                        "Выберите AA-FreeTUGA и нажмите «Всегда».<br><br>" +

                        "Родное приложение QDLink на телефоне рекомендуется удалить.<br><br>" +

                        "<font color='#E53935'><b>5.</b></font> На головном устройстве автомобиля откройте приложение QDLink. " +
                        "Изображение Android Auto будет отображаться в нём.<br><br>" +

                        "AA-FreeTUGA не дублирует экран телефона: на ГУ выводится Android Auto, работающий на телефоне.<br><br>" +

                        "<font color='#E53935'><b>6.</b></font> При первом подключении Android Auto попросит принять условия использования " +
                        "и предоставить доступ к уведомлениям. Выполните это на стоянке.<br><br>" +

                        "<font color='#E53935'><b>ЕЖЕДНЕВНОЕ ИСПОЛЬЗОВАНИЕ</b></font><br><br>" +

                        "Подключите телефон кабелем, откройте QDLink на головном устройстве и дождитесь запуска Android Auto.<br><br>" +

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
                30, 0xFF42A5F5, true);

        title.setPadding(0, dp(10), 0, dp(16));
        title.setOnClickListener(v -> dialog.dismiss());

        layout.addView(title);

// Прокручиваемая инструкция
        android.widget.ScrollView scroll =
                new android.widget.ScrollView(this);

        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);

        TextView description = text("", 16, TEXT, false);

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

        TextView heart = text("\u2665\uFE0E", 22, 0xFFFF8FB1, true);
        heart.setGravity(Gravity.CENTER);
        card.addView(heart);

        TextView title = text(
                "Поддержать AA-FreeTUGA", 18, TEXT, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        TextView body = text(
                "Приложение бесплатное и останется бесплатным. Если оно вам помогает — можно поддержать автора любой суммой. Это добровольно и ни на что в приложении не влияет.",
                15, 0xFFC3C9D1, false);
        body.setGravity(Gravity.CENTER);
        body.setPadding(0, dp(12), 0, dp(16));
        card.addView(body);

        addDonateMethod(card, "БЕЛКАРТ",
                "9112 3820 5020 2140",
                "9112382050202140");

        addDonateMethod(card, "СМП",
                "375255233200",
                "375255233200");

        addDonateMethod(card, "Сбер",
                "9112 3880 1824 0353",
                "9112388018240353");

        TextView note = text(
                "Перевод можно выполнить в приложении вашего банка.",
                12, MUTED, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(8), 0, dp(12));
        card.addView(note);

        TextView thanks = text(
                "Спасибо за поддержку!", 14, DONATE, true);
        thanks.setGravity(Gravity.CENTER);
        thanks.setPadding(0, dp(12), 0, dp(12));
        card.addView(thanks);

        card.addView(button(
                getString(R.string.ol_back),
                false, v -> show(beforeDonate)));

        Button telegram = button("Telegram-канал", true, v -> {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://t.me/FreeTUGA001")));
        });

        telegram.setBackground(round(0xFF229ED9, 14));
        telegram.setTextColor(Color.WHITE);
        card.addView(telegram);

        content.addView(card, cardLp());
    }
    private void addDonateMethod(LinearLayout card, String label,
                                 String displayValue, String copyValue) {

        TextView heading = text(label, 14, TEXT, true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, dp(6), 0, dp(4));
        card.addView(heading);

        TextView number = text(displayValue, 18, TEXT, true);
        number.setGravity(Gravity.CENTER);
        number.setBackground(round(0xFF262B33, 12));
        number.setPadding(dp(6), dp(6), dp(6), dp(6));
        card.addView(number);

        View.OnClickListener copy = v -> {
            ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);

            if (clipboard != null) {
                clipboard.setPrimaryClip(
                        ClipData.newPlainText(label, copyValue)
                );

                ToastUtils.showToast(
                        this,
                        "Скопировано",
                        Toast.LENGTH_SHORT,
                        true
                );
            }
        };

        Button copyButton = button("Скопировать", true, copy);
        copyButton.setTextSize(13);
        copyButton.setMinHeight(dp(48));
        copyButton.setMinimumHeight(dp(48));
        copyButton.setPadding(dp(8), dp(4), dp(8), dp(4));

        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        lp.setMargins(0, dp(4), 0, 0);
        card.addView(copyButton, lp);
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
        // Шаг → проверка готовности: разрешения, батарея, сервер AA, (кабель — без проверки; точка доступа в GAP — с ней), Bluetooth.
        int[] checkOf = {0, 1, 2, GapService.selected(this) ? 3 : -1, 4};
        if (checkOf[setupStep] >= 0) {
            content.addView(checkRow(checks()[checkOf[setupStep]]));
        }
        content.addView(button(getString(s[2]), true, v -> setupAction()));
        LinearLayout nav = row();
        nav.addView(button(getString(R.string.ol_back), false, v -> {
            if (setupStep > 0) { setupStep--; render(); } else show("status");
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        nav.addView(button(getString(setupStep == steps.length - 1 ? R.string.ol_done : R.string.ol_next), false, v -> {
            if (setupStep < steps.length - 1) {
                setupStep++;
                render();
            } else {
                LinkPreferences.get(BelgeeMainActivity.this).edit().putBoolean("setupDone", true).apply();
                show("status");
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        content.addView(nav);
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
            nextSetupStep();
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

    private void renderSettings() {
        LinearLayout launch = card();

        launch.addView(text("Обновление приложения", 16, TEXT, true));

        launch.addView(text(
                "Текущая версия: " + com.andrerinas.openheadunit.BuildConfig.VERSION_NAME,
                13, MUTED, false));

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

        launch.addView(check);
        content.addView(launch, cardLp());

        LinearLayout aa = card();
        aa.addView(text("Android Auto", 16, TEXT, true));
        aa.addView(text(getString(R.string.ol_aa_note), 13, MUTED, false));
        aa.addView(button(getString(R.string.ol_aa_advanced), false, v -> startActivity(new Intent(this, SettingsActivity.class))));
        aa.addView(button(getString(R.string.ol_open_aa), false, v -> openAndroidAuto()));
        content.addView(aa, cardLp());

        LinearLayout preview = card();
        preview.addView(text("Предпросмотр интерфейса", 16, TEXT, true));
        preview.addView(text("Проверка меню, браузера, YouTube и Android Auto на телефоне без автомобиля.", 13, MUTED, false));
        preview.addView(button("Открыть предпросмотр", false, v -> startActivity(
                new Intent(this, by.belgeeby.linkbridge.car.PhonePreviewActivity.class))));
        content.addView(preview, cardLp());

        LinearLayout output = card();
        output.addView(text(getString(R.string.ol_output_title), 16, TEXT, true));
        boolean gap = GapService.selected(this);
        output.addView(text(getString(gap ? R.string.ol_output_gap_note : R.string.ol_output_usb_note), 13, MUTED, false));
        output.addView(button(getString(R.string.ol_output_usb), !gap, v -> setOutput(GapService.OUTPUT_USB)));
        output.addView(button(getString(R.string.ol_output_gap), gap, v -> showGapPassword()));
        content.addView(output, cardLp());
        if (!AaScale.LOCK_SCALE) {
            content.addView(interfaceSize(), cardLp());
        }

        if (gap) {
            // В GAP картинка всегда прямая: «Совместимого» нет, качество — своё, кабельное не трогаем.
            LinearLayout q = card();
            q.addView(text(getString(R.string.ol_gap_video_title), 16, TEXT, true));
            q.addView(text(getString(R.string.ol_gap_video_note), 13, MUTED, false));
            String g = GapService.videoMode(this);
            q.addView(button(getString(R.string.ol_gap_video_1080), BelgeeLinkService.VIDEO_DIRECT.equals(g), v -> setGapVideo(BelgeeLinkService.VIDEO_DIRECT)));
//            q.addView(button(getString(R.string.ol_gap_video_720), BelgeeLinkService.VIDEO_DIRECT_LIGHT.equals(g), v -> setGapVideo(BelgeeLinkService.VIDEO_DIRECT_LIGHT)));
//            q.addView(button(getString(R.string.ol_gap_video_480), BelgeeLinkService.VIDEO_DIRECT_SMALL.equals(g), v -> setGapVideo(BelgeeLinkService.VIDEO_DIRECT_SMALL)));
            q.addView(text(getString(R.string.ol_gap_video_hint), 12, MUTED, false));
            content.addView(q, cardLp());
            return;
        }
        LinearLayout video = card();
        video.addView(text(getString(R.string.ol_video_title), 16, TEXT, true));
        String mode = LinkPreferences.get(BelgeeMainActivity.this).getString(BelgeeLinkService.PREF_VIDEO_MODE, BelgeeLinkService.VIDEO_DEFAULT);
        video.addView(text(BelgeeLinkService.VIDEO_TRANSCODE.equals(mode)
                ? getString(R.string.ol_video_transcode_note) : getString(R.string.ol_video_direct_note), 13, MUTED, false));
        video.addView(button(getString(R.string.ol_video_direct), BelgeeLinkService.VIDEO_DIRECT.equals(mode), v -> setVideoMode(BelgeeLinkService.VIDEO_DIRECT)));
//        video.addView(button(getString(R.string.ol_video_direct_light), BelgeeLinkService.VIDEO_DIRECT_LIGHT.equals(mode),
//                v -> setVideoMode(BelgeeLinkService.VIDEO_DIRECT_LIGHT)));
//        video.addView(button(getString(R.string.ol_video_direct_small), BelgeeLinkService.VIDEO_DIRECT_SMALL.equals(mode),
//                v -> setVideoMode(BelgeeLinkService.VIDEO_DIRECT_SMALL)));
        video.addView(button(getString(R.string.ol_video_transcode), BelgeeLinkService.VIDEO_TRANSCODE.equals(mode),
                v -> setVideoMode(BelgeeLinkService.VIDEO_TRANSCODE)));
        video.addView(text(getString(R.string.ol_video_hint), 12, MUTED, false));
        content.addView(video, cardLp());
    }


    private void showGapPassword() {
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
        EventLog.add("Вывод Android Auto: " + (GapService.OUTPUT_GAP.equals(output) ? "в GAP Smart Tool по Wi-Fi" : "по кабелю (QDLink)"));
        if (GapService.OUTPUT_GAP.equals(output)) {
            // Экран и приёмник AA — у одного режима за раз. Останавливаем без оглядки на состояние: кабельное
            // подключение могло ещё открывать аксессуар (состояние пока WAITING) и запустилось бы уже при GAP.
            startService(new Intent(this, BelgeeLinkService.class).setAction(BelgeeLinkService.ACTION_STOP));
            startForegroundService(new Intent(this, GapService.class).setAction(GapService.ACTION_START));
        } else {
            // Так же без оглядки: служба GAP могла только что запуститься и ещё не объявить состояние.
            startService(new Intent(this, GapService.class).setAction(GapService.ACTION_STOP));
        }
        render();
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
        render();
    }

    private void setVideoMode(String mode) {
        LinkPreferences.get(BelgeeMainActivity.this).edit().putString(BelgeeLinkService.PREF_VIDEO_MODE, mode).apply();
        EventLog.add("Режим видео: " + mode);
        render();
    }

    // ---------- Журнал ----------

//    private void renderLog() {
//        LinearLayout card = card();
//        card.addView(text(getString(R.string.ol_tab_log), 16, TEXT, true));
//        // Кнопки — над журналом: до них не листать 300 строк.
//        LinearLayout r = row();
//        r.addView(button(getString(R.string.ol_save_log), false, v -> new Thread(() -> {
//            // Чтение и запись всего журнала — не на главном потоке; результат — плашкой.
//            String msg;
//            try {
//                msg = getString(R.string.ol_saved, EventLog.export(this));
//            } catch (Exception e) {
//                msg = getString(R.string.ol_save_failed, e.getMessage());
//            }
//            String m = msg;
//            ui.post(() -> ToastUtils.showToast(this, m, Toast.LENGTH_LONG, true));
//        }, "ol-log-save").start()), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
//        r.addView(button(getString(R.string.ol_clear), false, v -> new Thread(() -> {
//            // Очистка ждёт идущую выгрузку журнала — не на главном потоке.
//            EventLog.wipeFile();
//            ui.post(this::render);
//        }, "ol-log-wipe").start()),
//                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
//        card.addView(r);
//        logView = text(EventLog.tail(300), 11, 0xFFC3C9D1, false);
//        logView.setTypeface(Typeface.MONOSPACE);
//        logView.setTextIsSelectable(true);
//        logVersion = EventLog.version();
//        card.addView(logView);
//        content.addView(card, cardLp());
//    }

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
