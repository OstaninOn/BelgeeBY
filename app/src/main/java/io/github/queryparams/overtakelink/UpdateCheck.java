package io.github.queryparams.overtakelink;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.andrerinas.openheadunit.BuildConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import io.github.queryparams.overtakelink.link.EventLog;

/**
 * Новая версия OvertakeLink: самый свежий релиз на GitHub, включая бета-версии (их GitHub не считает
 * «последним» релизом): при открытии приложения не чаще раза в 10 минут (неудачная — повторяется при
 * следующем открытии) и по кнопке в настройках. Найденное запоминается, экран «Статус» предлагает обновиться.
 */
public final class UpdateCheck {
    public static final String REPO = "queryParams/OvertakeLink";

    public static final String OTA_REPO = "OstaninOn/bby-release-7294";
    private static final boolean OTA_ENABLED = false;

    private static final String UPDATE_URL =
            "https://raw.githubusercontent.com/" + OTA_REPO + "/main/version.json";
    /** GitHub без входа даёт 60 запросов в час с одного адреса — раз в 10 минут с запасом. */
    private static final long INTERVAL_MS = 10 * 60 * 1000L;
    private static final String PREFS = "belgeeby_updates";

    private static volatile boolean checking;

    private UpdateCheck() {
    }

    /** Версия новее установленной или null. */
    public static String availableVersion(Context context) {
        if (!OTA_ENABLED) return null;
        SharedPreferences p = prefs(context);

        int remoteVersionCode = p.getInt("updateVersionCode", 0);

        if (remoteVersionCode > BuildConfig.VERSION_CODE) {
            return p.getString("updateVersion", null);
        }

        return null;
    }

    public static String downloadUrl(Context context) {
        return "https://github.com/" + OTA_REPO + "/releases";
    }

    /** Прямая ссылка на APK новой версии или null (тогда — страница релиза). */
    public static String apkUrl(Context context) {
        return prefs(context).getString("updateApk", null);
    }

    /** SHA-256 APK, если GitHub его сообщил, иначе null. */
    public static String apkSha256(Context context) {
        return prefs(context).getString("updateApkSha256", null);
    }

    public interface Result {
        /** В главном потоке; ok — GitHub ответил (новая версия — в {@link #availableVersion}). */
        void done(boolean ok);
    }

    /** В фоне; результат появится на экране при следующей перерисовке. */
    public static void maybeCheck(Context context) {
        long lastCheck = prefs(context).getLong("updateCheckedAt", 0);

        if (System.currentTimeMillis() - lastCheck >= INTERVAL_MS) {
            start(context, null);
        }
    }

    /** Проверка по кнопке — сразу, без интервала. */
    public static void checkNow(Context context, Result result) {
        start(context, result);
    }

    /** Кто ждёт результата идущей проверки (кнопка, нажатая во время автоматической, — тоже). */
    private static final java.util.List<Result> waiting = new java.util.ArrayList<>();

    private static void start(Context context, Result result) {
        if (!OTA_ENABLED) {
            if (result != null) {
                result.done(false);
            }
            return;
        }
        synchronized (waiting) {
            if (result != null) {
                waiting.add(result);
            }
            if (checking) {
                return;
            }
            checking = true;
        }
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = check(app);
            } finally {
                java.util.List<Result> done;
                synchronized (waiting) {
                    checking = false;
                    done = new java.util.ArrayList<>(waiting);
                    waiting.clear();
                }
                boolean result1 = ok;
                for (Result r : done) {
                    main.post(() -> r.done(result1));
                }
            }
        }, "ol-update").start();
    }

    private static boolean check(Context context) {
        HttpURLConnection c = null;

        try {
            c = (HttpURLConnection) new URL(UPDATE_URL).openConnection();

            c.setConnectTimeout(10_000);
            c.setReadTimeout(10_000);
            c.setUseCaches(false);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent",
                    "BelgeeBY/" + BuildConfig.VERSION_NAME);

            int responseCode = c.getResponseCode();

            if (responseCode != 200) {
                EventLog.add("BelgeeBY OTA: HTTP " + responseCode);
                return false;
            }

            JSONObject data = new JSONObject(read(c.getInputStream()));

            boolean enabled = data.getBoolean("enabled");
            int versionCode = data.getInt("versionCode");

            if (!enabled || versionCode <= BuildConfig.VERSION_CODE) {
                prefs(context).edit()
                        .remove("updateVersionCode")
                        .remove("updateVersion")
                        .remove("updateApk")
                        .remove("updateApkSha256")
                        .remove("updateChangelog")
                        .putLong("updateCheckedAt", System.currentTimeMillis())
                        .apply();

                return true;
            }

            String versionName = data.getString("versionName");
            String apk = data.getString("apkUrl");
            String sha256 = data.getString("sha256");
            String changelog = data.optString("changelog", "");

            if (versionName.trim().isEmpty()
                    || !apk.matches("https://github\\.com/OstaninOn/bby-release-7294/releases/download/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+\\.apk")
                    || !sha256.matches("[a-fA-F0-9]{64}")) {
                EventLog.add("BelgeeBY OTA: некорректные данные обновления");
                return false;
            }

            prefs(context).edit()
                    .putInt("updateVersionCode", versionCode)
                    .putString("updateVersion", versionName)
                    .putString("updateApk", apk)
                    .putString("updateApkSha256", sha256)
                    .putString("updateChangelog", changelog)
                    .putLong("updateCheckedAt", System.currentTimeMillis())
                    .apply();

            EventLog.add("BelgeeBY OTA: доступна версия " + versionName);

            return true;

        } catch (Exception e) {
            EventLog.add("BelgeeBY OTA: ошибка проверки (" + e.getMessage() + ")");
            return false;

        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    /** Опубликованный релиз с наибольшей версией (черновики пропускаем). */
    private static JSONObject newest(JSONArray releases) throws Exception {
        JSONObject best = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject r = releases.getJSONObject(i);
            if (r.optBoolean("draft")) {
                continue;
            }
            if (best == null || newer(r.getString("tag_name").replaceFirst("^v", ""), best.getString("tag_name").replaceFirst("^v", ""))) {
                best = r;
            }
        }
        return best;
    }

    /** «0.10» новее «0.9»: сравнение по числам, нечисловые хвосты («-beta») не учитываются. */
    static boolean newer(String candidate, String installed) {
        String[] a = candidate.split("[^0-9]+");
        String[] b = installed.split("[^0-9]+");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = s.read(buf)) > 0; ) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
