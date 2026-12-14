package by.belgeeby.update;
import org.junit.Test;
import static org.junit.Assert.*;

public class BelgeeUpdatePolicyTest {
    @Test public void onlyExplicitProductionReleaseMayCheck() {
        assertFalse(BelgeeUpdatePolicy.PRODUCTION_OTA_ENABLED);
        assertFalse(BelgeeUpdatePolicy.canCheck("by.belgeeby.v2", false, true));
        assertFalse(BelgeeUpdatePolicy.canCheck("by.belgeeby.app", true, true));
        assertFalse(BelgeeUpdatePolicy.canCheck("by.belgeeby.app", false, false));
        assertTrue(BelgeeUpdatePolicy.canCheck("by.belgeeby.app", false, true));
        assertFalse(BelgeeUpdatePolicy.canCheck(null, false, true));
    }
    @Test public void onlyOwnHttpsReleaseApksAndSha256AreAccepted() {
        String url = BelgeeUpdatePolicy.RELEASES_URL + "/download/v1.5.4/belgeeby.apk";
        assertTrue(BelgeeUpdatePolicy.validApk(url));
        assertFalse(BelgeeUpdatePolicy.validApk(url + "?x=1"));
        assertFalse(BelgeeUpdatePolicy.validApk("https://github.com/queryParams/OvertakeLink/releases/download/v1/a.apk"));
        assertFalse(BelgeeUpdatePolicy.validApk(url.replace("https:", "http:")));
        assertFalse(BelgeeUpdatePolicy.validApk(null));
        assertTrue(BelgeeUpdatePolicy.validHash(new String(new char[64]).replace('\0', 'a')));
        assertFalse(BelgeeUpdatePolicy.validHash("bad"));
        assertTrue(BelgeeUpdatePolicy.validReleaseLink(BelgeeUpdatePolicy.RELEASES_URL));
        assertFalse(BelgeeUpdatePolicy.validReleaseLink("https://example.org"));
    }
}
