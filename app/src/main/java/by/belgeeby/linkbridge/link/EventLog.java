package by.belgeeby.linkbridge.link;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Журнал: в памяти (для экрана), в logcat и в файл приложения.
 * Файл переживает падения; в «Загрузки» попадает только по запросу.
 * Процесс может стартовать до разблокировки телефона (приёмник загрузки), когда файлы приложения
 * ещё недоступны: тогда файл открывается при первой записи после разблокировки.
 * Частые одинаковые сообщения (сердцебиения ГУ, повторы AA — чаще раза в {@link #RAPID_MS}) пишутся полностью в
 * первый раз, дальше — не чаще раза в {@link #REPEAT_WINDOW_MS} со счётчиком; редкие повторы (переподключения
 * кабеля) пишутся каждый раз со своим временем; на диск — пакетами раз в секунду в фоне (ошибки — сразу); файл
 * ограничен {@link #MAX_FILE} и при записи, прежний уходит в .old.
 */
public final class EventLog {
    private static final String TAG = "OL";
    private static final int MAX_LINES = 5000;
    private static final long MAX_FILE = 8L << 20;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static long version;
    private static File file;
    private static BufferedWriter writer;
    private static final String APP_VERSION = com.andrerinas.openheadunit.BuildConfig.VERSION_NAME;
    private static final String BASE = "FreeTUGA-" + APP_VERSION + "-" + com.andrerinas.openheadunit.BuildConfig.VERSION_CODE;
    private static final java.util.regex.Pattern BRAND = java.util.regex.Pattern.compile(
            "(?i)com[.]andrerinas[.]openheadunit|by[.]belgeeby(?:[.]app)?|belgeeby|overtake[ _-]?link|open[ _-]?head[ _-]?unit");
    private static final java.util.regex.Pattern IDS = java.util.regex.Pattern.compile(
            "(?i)([\"'](?:CarUUID|ProjectID|PhoneUUID|DeviceID|password|passphrase|token)[\"']\\s*:\\s*[\"'])[^\"']*");
    private static String clean(String message) {
        String text = BRAND.matcher(message).replaceAll("FreeTUGA");
        return text.indexOf(':') < 0 ? text : IDS.matcher(text).replaceAll("$1***");
    }
    /** Строк в памяти, ещё не записанных в файл. */
    private static int unsaved;

    /** Повтор того же сообщения раньше этого — только в счётчик. */
    private static final long REPEAT_WINDOW_MS = 60_000;
    /** Повтор сворачивается, только если пришёл раньше этого после предыдущего: события сеанса идут реже. */
    private static final long RAPID_MS = 2_000;
    private static final int MAX_TRACKED = 256;
    /** Сообщение → [когда последний раз записано, сколько повторов пропущено с тех пор, когда пришло последний раз]. */
    private static final java.util.LinkedHashMap<String, long[]> recent = new java.util.LinkedHashMap<>(64, 0.75f, true);
    /** Сколько записано в текущий файл (растёт и в долгом процессе — лимит проверяется при записи). */
    private static long fileSize;
    private static android.os.Handler flusher;
    private static boolean flushScheduled;
    private static final Runnable flushTask = EventLog::flushNow;
    /** Выгрузки идут по одной; сам журнал при этом занят только на время снимка. */
    private static final Object EXPORT = new Object();

    private EventLog() {
    }

    public static synchronized void init(Context context) {
        if (file != null) {
            return;
        }
        file = new File(context.getCacheDir(), BASE + ".txt");
        android.os.HandlerThread t = new android.os.HandlerThread("ol-log");
        t.start();
        flusher = new android.os.Handler(t.getLooper());
        open();
        add("FreeTUGA " + APP_VERSION + " · " + new SimpleDateFormat("dd.MM.yyyy", Locale.US).format(new Date()));
        // Падение приложения — в журнал: иначе после вылета в нём не видно, что случилось.
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            error("ПАДЕНИЕ приложения в потоке «" + thread.getName() + "»", e);
            if (previous != null) {
                previous.uncaughtException(thread, e);
            }
        });
    }

    /** Журнал запущен приложением (в модульных тестах Open Headunit — нет: там нет ни Context, ни logcat). */
    public static synchronized boolean isStarted() {
        return file != null;
    }

    /** Открыть файл, дописав в него то, что накопилось в памяти, пока он был недоступен. */
    private static boolean open() {
        try {
            if (file.length() > MAX_FILE) {
                File old = new File(file.getParentFile(), BASE + ".old.txt");
                old.delete();
                file.renameTo(old);
            }
            writer = new BufferedWriter(new FileWriter(file, true));
            fileSize = file.length();
            if (unsaved > 0) {
                int skip = Math.max(0, lines.size() - unsaved);
                for (String line : lines) {
                    if (skip-- > 0) {
                        continue;
                    }
                    writer.write(line);
                    writer.newLine();
                }
                writer.flush();
                unsaved = 0;
            }
            return true;
        } catch (IOException e) {
            writer = null;
            return false;
        }
    }

    public static synchronized void add(String msg) {
        msg = clean(String.valueOf(msg));
        long now = System.currentTimeMillis();
        long[] seen = recent.get(msg);
        if (seen != null && now - seen[2] < RAPID_MS && now - seen[0] < REPEAT_WINDOW_MS) {
            seen[1]++;
            seen[2] = now;
            return;
        }
        if (seen != null && seen[1] > 0) {
            msg = msg + "\n    (повторилось ещё " + seen[1] + " раз за " + (now - seen[0]) / 1000 + " с)";
        }
        if (seen == null) {
            seen = new long[3];
            recent.put(msg, seen);
            if (recent.size() > MAX_TRACKED) {
                java.util.Iterator<java.util.Map.Entry<String, long[]>> it = recent.entrySet().iterator();
                java.util.Map.Entry<String, long[]> eldest = it.next();
                it.remove();
                if (eldest.getValue()[1] > 0) {
                    write("(«" + firstLine(eldest.getKey()) + "» повторилось ещё " + eldest.getValue()[1] + " раз)", false);
                }
            }
        }
        seen[0] = now;
        seen[1] = 0;
        seen[2] = now;
        write(msg, msg.startsWith("ОШИБКА") || msg.startsWith("ПАДЕНИЕ") || msg.startsWith("AA ОШИБКА"));
    }

    private static String firstLine(String s) {
        int nl = s.indexOf('\n');
        return nl < 0 ? s : s.substring(0, nl);
    }

    /** Записать строку: в память, logcat и файл; urgent — сразу на диск (ошибка, падение). */
    private static void write(String msg, boolean urgent) {
        String line = TIME.format(new Date()) + "  " + msg;
        Log.i(TAG, msg);
        lines.addLast(line);
        while (lines.size() > MAX_LINES) {
            lines.removeFirst();
        }
        version++;
        unsaved = Math.min(unsaved + 1, MAX_LINES);
        if (file == null || (writer == null && !open())) {
            return;
        }
        try {
            if (fileSize > MAX_FILE) {
                // Долгий процесс: файл не растёт бесконечно — прежний уходит в .old.
                writer.close();
                writer = null;
                if (!open()) {
                    return;
                }
            }
            writer.write(line);
            writer.newLine();
            fileSize += line.length() * 2L + 1;
            unsaved = 0;
            if (urgent || flusher == null) {
                writer.flush();
            } else if (!flushScheduled) {
                flushScheduled = true;
                flusher.postDelayed(flushTask, 1000);
            }
        } catch (IOException e) {
            writer = null;
        }
    }

    private static synchronized void flushNow() {
        flushScheduled = false;
        if (writer != null) {
            try {
                writer.flush();
            } catch (IOException e) {
                writer = null;
            }
        }
    }

    /** Пропущенные повторы — итогом в журнал (перед выгрузкой: иначе последняя минута повторов не видна). */
    private static void writeRepeatTotals() {
        for (java.util.Map.Entry<String, long[]> e : recent.entrySet()) {
            if (e.getValue()[1] > 0) {
                write("(«" + firstLine(e.getKey()) + "» повторилось ещё " + e.getValue()[1] + " раз)", false);
                e.getValue()[1] = 0;
            }
        }
    }

    /**
     * Новое подключение машины: итоги повторов прошлого — в журнал, счёт заново. Строки подключения при быстром
     * переподключении иначе свернулись бы в счётчик без своего времени.
     */
    public static synchronized void newConnection() {
        writeRepeatTotals();
        recent.clear();
    }

    public static void error(String what, Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        add("ОШИБКА: " + what + "\n" + sw);
    }

    public static synchronized long version() {
        return version;
    }

    public static synchronized String tail(int count) {
        StringBuilder sb = new StringBuilder();
        int skip = Math.max(0, lines.size() - count);
        for (String line : lines) {
            if (skip-- > 0) {
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    public static synchronized void clear() {
        lines.clear();
        version++;
    }

    /** Export a bounded snapshot on the user's explicit request. */
    public static String export(Context context) throws Exception {
        synchronized (EXPORT) {
            android.content.ContentResolver resolver = context.getContentResolver();
            String name = "FreeTUGA-" + APP_VERSION + "-" +
                    new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date()) + ".txt";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/FreeTUGA/");
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("Не удалось создать файл");
            boolean saved = false;
            try {
                try (OutputStream out = resolver.openOutputStream(uri, "w")) {
                    if (out == null) throw new IOException("Файл недоступен");
                    out.write(("FreeTUGA " + APP_VERSION + " · " +
                            new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US).format(new Date()) +
                            "\n\n").getBytes(StandardCharsets.UTF_8));
                    snapshot(out);
                }
                values.clear();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                if (resolver.update(uri, values, null, null) != 1) throw new IOException("Не удалось сохранить файл");
                saved = true;
                return "Загрузки/FreeTUGA/" + name;
            } finally {
                if (!saved) {
                    try { resolver.delete(uri, null, null); } catch (RuntimeException ignored) {}
                }
            }
        }
    }

    private static void snapshot(OutputStream out) throws IOException {
        java.io.FileInputStream prior = null, active = null;
        long before = 0, current = 0;
        String memory = null;
        try {
            synchronized (EventLog.class) {
                writeRepeatTotals();
                if (writer != null) writer.flush();
                if (file == null || unsaved > 0 || !file.isFile()) {
                    memory = tail(MAX_LINES);
                } else {
                    File old = new File(file.getParentFile(), BASE + ".old.txt");
                    if (old.isFile()) {
                        prior = new java.io.FileInputStream(old);
                        before = old.length();
                    }
                    active = new java.io.FileInputStream(file);
                    current = file.length();
                }
            }
            if (memory != null) out.write(memory.getBytes(StandardCharsets.UTF_8));
            else {
                byte[] buffer = new byte[32768];
                copy(prior, before, out, buffer);
                copy(active, current, out, buffer);
            }
        } finally {
            try { if (prior != null) prior.close(); }
            finally { if (active != null) active.close(); }
        }
    }

    private static void copy(java.io.InputStream in, long size, OutputStream out, byte[] buffer) throws IOException {
        while (size > 0) {
            int read = in.read(buffer, 0, (int) Math.min(size, buffer.length));
            if (read < 0) throw new IOException("Неполный журнал");
            out.write(buffer, 0, read);
            size -= read;
        }
    }

    /** Полностью очищает файл журнала (по кнопке); идущая выгрузка сначала дочитает его. */
    public static void wipeFile() {
        try {
            clearForUser();
        } catch (IOException failure) {
            Log.w(TAG, "Failed to clear log", failure);
        }
    }

    public static void clearForUser() throws IOException {
        synchronized (EXPORT) {
            synchronized (EventLog.class) {
                if (file == null) throw new IOException("Log not initialized");
                File old = new File(file.getParentFile(), BASE + ".old.txt");
                if (old.exists() && !old.delete()) throw new IOException("Cannot remove old log");
                BufferedWriter previous = writer;
                writer = null;
                if (previous != null) previous.close();
                writer = new BufferedWriter(new FileWriter(file, false));
                fileSize = 0;
                unsaved = 0;
                recent.clear();
                lines.clear();
                version++;
            }
        }
    }

    public static String hex(byte[] data, int off, int len, int max) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(len, max);
        for (int i = 0; i < n; i++) {
            if (i > 0 && i % 32 == 0) {
                sb.append("\n    ");
            } else if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format(Locale.US, "%02x", data[off + i] & 0xff));
        }
        if (len > max) {
            sb.append(" … (+").append(len - max).append(" байт)");
        }
        return sb.toString();
    }

    public static String text(byte[] data, int off, int len) {
        return new String(data, off, len, StandardCharsets.UTF_8).replaceAll("[^\\x20-\\x7e\\u0400-\\u04ff]", "·");
    }
}
