package io.github.queryparams.overtakelink;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.Gravity;
import android.view.MotionEvent;
import org.json.JSONObject;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class BrowserPanel extends FrameLayout {

    private final Runnable onClose;

    private static final String GOOGLE =
            "https://www.google.com/";

    private static final String YOUTUBE =
            "https://www.youtube.com/";

    private WebView web;
    private final TextView menuButton;
    private final TextView backButton;
    private final boolean youtube;
    private final FrameLayout root;
    private final BelgeeKeyboard keyboard;
    private final LinearLayout.LayoutParams keyboardParams;
    private static final int NONE = 0, PAGE = 2;
    private int inputTarget = NONE;
    private int probeGeneration = 0;
    private boolean released = false;

    // Find the actual editable element (including open shadow roots and same-origin frames).
    private static final String ACTIVE_FIELD =
            "function field(){var d=document,e=d.activeElement;" +
            "for(var i=0;e&&i<12;i++){try{var n=e.shadowRoot&&e.shadowRoot.activeElement;" +
            "if(!n&&e.tagName==='IFRAME')n=e.contentDocument&&e.contentDocument.activeElement;" +
            "if(!n||n===e)break;e=n;}catch(x){break;}}" +
            "if(!e||e.disabled||e.readOnly)return null;" +
            "if(e.tagName==='TEXTAREA'||(e.tagName==='INPUT'&&" +
            "/^(text|search|url|tel|email|password|number)$/.test(e.type))||e.isContentEditable)return e;" +
            "return null;}";

    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;

    private int dp(int value) {
        return Math.round(value *
                getResources().getDisplayMetrics().density);
    }

    public BrowserPanel(Context context, boolean youtube, Runnable onClose) {
        super(context);
        this.onClose = onClose;
        this.youtube = youtube;
        root = this;
        root.setBackgroundColor(0xFF101419);

        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xFF101419);

        root.addView(layout, new FrameLayout.LayoutParams(
                -1, -1
        ));

        // Сам браузер
        web = new WebView(getContext());
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        web.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                ++probeGeneration;
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                scheduleFieldProbe();
            }
            return false;
        });

        WebSettings settings = web.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);

        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);

        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);

        settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        settings.setMediaPlaybackRequiresUserGesture(true);

        web.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest request) {

                String scheme = request.getUrl().getScheme();

                return !"https".equalsIgnoreCase(scheme);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                hideKeyboard(false);
            }

        });

        // Полноэкранный просмотр видео
        web.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onShowCustomView(
                    View view, CustomViewCallback callback) {

                if (web == null || fullscreen != null) {
                    callback.onCustomViewHidden();
                    return;
                }

                hideKeyboard(true);
                fullscreen = view;
                fullscreenCallback = callback;

                // Keep the floating menu button above fullscreen content too.
                // The view is rendered inside the browser content area, never a separate display.
                web.setVisibility(View.GONE);
                layout.addView(view, new LinearLayout.LayoutParams(-1, 0, 1f));
            }

            @Override
            public void onHideCustomView() {
                closeFullscreen();
            }
        });

        layout.addView(web,
                new LinearLayout.LayoutParams(-1, 0, 1f));

        keyboard = new BelgeeKeyboard(getContext(), new BelgeeKeyboard.Actions() {
            @Override public void insert(String value) { editInput(value, false); }
            @Override public void delete() { editInput("", true); }
            @Override public void search() { submitInput(); }
            @Override public void hide() { hideKeyboard(true); }
        });
        keyboardParams = new LinearLayout.LayoutParams(-1, dp(320));
        layout.addView(keyboard, keyboardParams);
        keyboard.setVisibility(View.GONE);
        // Overlay: the website fills the entire panel, without reserving a toolbar row.
        // The two positions correspond to the free spaces in the user's screenshots.
        menuButton = new TextView(getContext());
        menuButton.setText("×");
        menuButton.setTextSize(35);
        menuButton.setTypeface(Typeface.DEFAULT_BOLD);
        menuButton.setTextColor(Color.WHITE);
        menuButton.setGravity(Gravity.CENTER);
        menuButton.setIncludeFontPadding(false);
        menuButton.setContentDescription("Вернуться в меню BelgeeBY");
        menuButton.setFocusable(false);
        StateListDrawable menuBackground = new StateListDrawable();
        menuBackground.addState(new int[]{android.R.attr.state_pressed}, menuShape(0xFF4B637A));
        menuBackground.addState(new int[]{}, menuShape(0xED242A32));
        menuButton.setBackground(menuBackground);
        menuButton.setOnClickListener(v -> this.onClose.run());
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(dp(70), dp(40),
                Gravity.BOTTOM | Gravity.LEFT);
        menuParams.bottomMargin = dp(4);
        root.addView(menuButton, menuParams);

        backButton = new TextView(getContext());
        backButton.setText("❮");
        backButton.setTextSize(21);
        backButton.setTypeface(Typeface.DEFAULT_BOLD);
        backButton.setTextColor(Color.WHITE);
        backButton.setGravity(Gravity.CENTER);
        backButton.setIncludeFontPadding(false);
        backButton.setContentDescription("Предыдущая страница");
        backButton.setFocusable(false);
        StateListDrawable backBackground = new StateListDrawable();
        backBackground.addState(new int[]{android.R.attr.state_pressed}, menuShape(0xFF4B637A));
        backBackground.addState(new int[]{}, menuShape(0xED242A32));
        backButton.setBackground(backBackground);
        backButton.setOnClickListener(v -> {
            if (released) return;
            if (inputTarget != NONE) hideKeyboard(true);
            goBack();
        });
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(dp(70), dp(40), Gravity.BOTTOM | Gravity.LEFT);
        backParams.bottomMargin = dp(4);
        root.addView(backButton, backParams);
        web.loadUrl(youtube ? YOUTUBE : GOOGLE);
    }

    private GradientDrawable menuShape(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(dp(18));
        return shape;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (menuButton != null && w > 0) {
            float edge = Math.max(0, Math.min(w * 0.005f, (w - 2f * dp(70)) / 2f));
            menuButton.setTranslationX(Math.max(0, w - dp(70) - edge));
            if (backButton != null) {
                backButton.setTranslationX(edge);
            }
        }
        if (keyboard != null && inputTarget != NONE && h > 0) {
            int size = Math.round(h * 0.53f);
            if (keyboardParams.height != size) {
                keyboardParams.height = size;
                keyboard.setLayoutParams(keyboardParams);
            }
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Keep browser navigation above the keyboard while it is visible.
        if (menuButton != null && backButton != null) {
            float offset = keyboard != null && keyboard.getVisibility() == View.VISIBLE
                    ? -keyboard.getHeight() : 0f;
            menuButton.setTranslationY(offset);
            backButton.setTranslationY(offset);
        }
    }

    private void hideSystemIme() {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && getWindowToken() != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
    }

    private void showKeyboard(int target) {
        if (released || keyboard == null || fullscreen != null) return;
        boolean changed = inputTarget != target || keyboard.getVisibility() != View.VISIBLE;
        inputTarget = target;
        if (changed) {
            keyboardParams.height = getHeight() > 0 ? Math.round(getHeight() * 0.53f) : dp(320);
            keyboard.setLayoutParams(keyboardParams);
            keyboard.setVisibility(View.VISIBLE);
            android.util.Log.d("BelgeeKeyboard", "show target=page");
            if (target == PAGE) postDelayed(() -> {
                if (!released && inputTarget == PAGE && web != null) {
                    web.evaluateJavascript("(function(){" + ACTIVE_FIELD +
                            "var e=field();if(e)e.scrollIntoView({block:'nearest',inline:'nearest'});})()", null);
                }
            }, 120);
        }
        hideSystemIme();
    }

    private void hideKeyboard(boolean blur) {
        ++probeGeneration;
        int previous = inputTarget;
        inputTarget = NONE;
        if (keyboard != null) {
            keyboard.closeLanguages();
            keyboard.setVisibility(View.GONE);
        }
        if (blur && previous == PAGE && web != null) {
            web.evaluateJavascript("(function(){" + ACTIVE_FIELD + "var e=field();if(e)e.blur();})()", null);
        }
        hideSystemIme();
        if (previous != NONE) android.util.Log.d("BelgeeKeyboard", "hide");
    }

    // QDLink injects touch into this panel. Check DOM focus after WebView handles the tap.
    // Delayed checks also cover the YouTube search button which opens an input asynchronously.
    private void scheduleFieldProbe() {
        final int generation = ++probeGeneration;
        for (long delay : new long[]{80, 260, 650, 1250}) {
            postDelayed(() -> {
                if (released || web == null || fullscreen != null || generation != probeGeneration) return;
                web.evaluateJavascript("(function(){" + ACTIVE_FIELD + "return !!field();})()", result -> {
                    if (released || generation != probeGeneration) return;
                    if ("true".equals(result)) showKeyboard(PAGE);
                    else if (delay == 1250 && inputTarget != NONE) hideKeyboard(false);
                });
            }, delay);
        }
    }

    private void editInput(String value, boolean delete) {
        if (released || web == null) return;
        if (inputTarget != PAGE) return;
        // Native value setter + input event keep controlled website fields in sync.
        String js = "(function(){" + ACTIVE_FIELD + "var e=field();if(!e)return;" +
                "var val=" + JSONObject.quote(value) + ",del=" + delete + ";" +
                "var doc=e.ownerDocument,w=doc.defaultView;" +
                "if(e.isContentEditable){doc.execCommand(del?'delete':'insertText',false,del?null:val);return;}" +
                "var old=e.value,a=e.selectionStart,b=e.selectionEnd;" +
                "if(a==null||b==null)a=b=old.length;" +
                "if(del&&a===b&&a>0)a-=Array.from(old.slice(0,a)).pop().length;" +
                "var next=old.slice(0,a)+(del?'':val)+old.slice(b);" +
                "var setter=Object.getOwnPropertyDescriptor(e.tagName==='TEXTAREA'?w.HTMLTextAreaElement.prototype:w.HTMLInputElement.prototype,'value').set;" +
                "setter.call(e,next);try{e.setSelectionRange(a+(del?0:val.length),a+(del?0:val.length));}catch(x){}" +
                "e.dispatchEvent(new w.InputEvent('input',{bubbles:true,composed:true,inputType:del?'deleteContentBackward':'insertText',data:del?null:val}));})()";
        web.evaluateJavascript(js, null);
    }

    private void submitInput() {
        if (released || web == null) return;
        if (inputTarget != PAGE) { hideKeyboard(true); return; }
        // Send Enter for normal page forms. Use dedicated search URLs for recognized Google/YouTube search fields.
        // No JavaScript bridge or arbitrary Java access is exposed to websites.
        String js = "(function(){" + ACTIVE_FIELD + "var e=field();if(!e)return;" +
                "var d=e.ownerDocument,w=d.defaultView,h=w.location.hostname.toLowerCase(),q=(e.value||'').trim();" +
                "var meta=[e.name,e.id,e.type,e.placeholder,e.getAttribute('aria-label')].join(' ').toLowerCase();" +
                "var search=e.type==='search'||/search|query|поиск/.test(meta);" +
                "if(q&&(h==='youtube.com'||h.endsWith('.youtube.com'))&&(search||e.name==='search_query')){" +
                "e.blur();w.location.assign('https://www.youtube.com/results?search_query='+encodeURIComponent(q));return;}" +
                "if(q&&(h==='google.com'||h.endsWith('.google.com')||/^(www\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?$/.test(h))&&e.name==='q'){" +
                "e.blur();w.location.assign('https://www.google.com/search?q='+encodeURIComponent(q));return;}" +
                "var ev=new w.KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true});" +
                "var proceed=e.dispatchEvent(ev);e.dispatchEvent(new w.KeyboardEvent('keyup',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));" +
                "if(proceed&&e.form){if(e.form.requestSubmit)e.form.requestSubmit();else e.form.submit();}e.blur();})()";
        web.evaluateJavascript(js, null);
        hideKeyboard(false);
    }

    private void closeFullscreen() {

        if (fullscreen == null) return;

        if (fullscreen.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) fullscreen.getParent()).removeView(fullscreen);
        }
        fullscreen = null;

        if (web != null) web.setVisibility(View.VISIBLE);

        if (fullscreenCallback != null) {
            WebChromeClient.CustomViewCallback callback = fullscreenCallback;
            fullscreenCallback = null;
            callback.onCustomViewHidden();
        }
    }

    public boolean goBack() {
        if (inputTarget != NONE) { hideKeyboard(true); return true; }
        if (fullscreen != null) {
            closeFullscreen();
            return true;
        }
        if (web != null && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return false;
    }

    public void pause() {
        hideKeyboard(true);
        closeFullscreen();
        if (web != null) {
            web.evaluateJavascript(
                    "document.querySelectorAll('video,audio').forEach(e => e.pause());", null);
            web.onPause();
        }
    }

    public void resume() {
        if (web != null) web.onResume();
    }

    /** Must be called whenever the panel is removed, or access is revoked. */
    public void release() {
        hideKeyboard(true);
        released = true;
        closeFullscreen();
        if (web != null) {
            web.stopLoading();
            web.onPause();
            if (web.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) web.getParent()).removeView(web);
            }
            web.destroy();
            web = null;
        }
        removeAllViews();
    }
}
