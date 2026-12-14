package by.belgeeby.update;

import java.util.regex.Pattern;

/** BelgeeBY V2: the production release channel cannot update the test package. */
public final class BelgeeUpdatePolicy {
    public static final String RELEASE_REPO = "OstaninOn/bby-release-7294";
    public static final String SUPPORT_URL = "https://github.com/OstaninOn/BelgeeBY/issues";
    public static final String RELEASES_URL = "https://github.com/" + RELEASE_REPO + "/releases";
    public static final String MANIFEST_URL = "https://raw.githubusercontent.com/" + RELEASE_REPO + "/main/version.json";
    // Deliberately off until a separately signed production release is reviewed.
    public static final boolean PRODUCTION_OTA_ENABLED = false;
    private static final Pattern APK = Pattern.compile(Pattern.quote(RELEASES_URL + "/download/")
            + "[A-Za-z0-9._-]+/[A-Za-z0-9._-]+\\.apk");
    private static final Pattern SHA = Pattern.compile("[0-9a-fA-F]{64}");
    private BelgeeUpdatePolicy() {}

    public static boolean canCheck(String packageName, boolean debuggable, boolean enabled) {
        return enabled && !debuggable && "by.belgeeby.app".equals(packageName);
    }

    public static boolean validApk(String url) {
        return url != null && APK.matcher(url).matches();
    }

    public static boolean validHash(String sha256) {
        return sha256 != null && SHA.matcher(sha256).matches();
    }

    public static boolean validReleaseLink(String url) {
        return RELEASES_URL.equals(url) || validApk(url);
    }
}
