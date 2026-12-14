package by.belgeeby.linkbridge;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Shared settings for the link bridge; imports settings from previous versions once. */
public final class LinkPreferences {
    private static final String NAME = "belgeeby_link_settings";
    // Retain the old name solely to migrate installed versions without losing data.
    private static final String LEGACY_NAME = "overtakelink";
    private static final String MIGRATED = "__belgeeby_link_migration_v1";
    private static boolean migrationWriteFailed;

    private LinkPreferences() {}

    public static synchronized SharedPreferences get(Context context) {
        SharedPreferences current = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        if (!migrationWriteFailed && current.getBoolean(MIGRATED, false)) return current;

        SharedPreferences previous = context.getSharedPreferences(LEGACY_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = current.edit();
        for (Map.Entry<String, ?> entry : previous.getAll().entrySet()) {
            String key = entry.getKey();
            // After a write failure, the old store remains authoritative for the retry.
            if (MIGRATED.equals(key) || (!migrationWriteFailed && current.contains(key))) continue;
            Object value = entry.getValue();
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Set<?>) {
                Set<String> copy = new HashSet<>();
                for (Object item : (Set<?>) value) {
                    if (item instanceof String) copy.add((String) item);
                }
                editor.putStringSet(key, copy);
            }
        }
        // Synchronous persistence prevents marking a migration successful before saving it.
        migrationWriteFailed = !editor.putBoolean(MIGRATED, true).commit();
        // Keep the legacy file intact as a backup and fall back if storage is unavailable.
        return migrationWriteFailed ? previous : current;
    }
}
