package io.github.queryparams.overtakelink;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowInsets;

/** Internal handset browser preview; the car uses the same BrowserPanel inside its Presentation. */
public class BrowserActivity extends Activity {
    private BrowserPanel browser;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        browser = new BrowserPanel(this, getIntent().getBooleanExtra("youtube", false), this::finish);
        browser.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        setContentView(browser);
    }

    @Override public void onBackPressed() {
        if (browser == null || !browser.goBack()) finish();
    }
    @Override protected void onPause() {
        if (browser != null) browser.pause();
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        if (browser != null) browser.resume();
    }
    @Override protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();
    }
    @Override protected void onDestroy() {
        if (browser != null) { browser.release(); browser = null; }
        super.onDestroy();
    }
}
