package by.belgeeby.linkbridge;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.andrerinas.openheadunit.R;

/** Phone-only intro. The activity and connection services start independently. */
final class SplashOverlay extends FrameLayout implements TextureView.SurfaceTextureListener {
    private final TextureView video;
    private final Runnable timeout = this::dismiss;
    private MediaPlayer player;
    private Surface surface;
    private boolean done;
    private boolean started;

    static void show(FrameLayout parent) {
        SplashOverlay overlay = new SplashOverlay(parent.getContext());
        parent.addView(overlay, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        overlay.postDelayed(overlay.timeout, 2000);
    }

    private SplashOverlay(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
        setContentDescription("Пропустить заставку AA-FreeTUGA");
        setOnClickListener(v -> dismiss());
        video = new TextureView(context);
        video.setOpaque(false);
        video.setSurfaceTextureListener(this);
        addView(video, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
    }

    // Preserve the artwork's aspect ratio. Only black space above/below can be
    // cropped on a wide window. Keep the whole wordmark and cable visible.
    private void fit(int width, int height) {
        if (width <= 0 || height <= 0) return;
        float scale = Math.min(width / 1080f, height / 720f);
        Matrix matrix = new Matrix();
        matrix.setScale(1080f * scale / width, 1920f * scale / height,
                width * .5f, height * .5f);
        video.setTransform(matrix);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
        if (done || player != null) return;
        fit(w, h);
        try (AssetFileDescriptor fd = getResources().openRawResourceFd(R.raw.ft_splash_usb)) {
            if (fd == null) { dismiss(); return; }
            surface = new Surface(texture);
            player = new MediaPlayer();
            player.setSurface(surface);
            player.setVolume(0f, 0f);
            player.setOnErrorListener((mp, what, extra) -> { dismiss(); return true; });
            player.setOnCompletionListener(mp -> dismiss());
            player.setOnPreparedListener(mp -> {
                if (done || player != mp) return;
                try {
                    mp.start();
                    started = true;
                    removeCallbacks(timeout);
                    postDelayed(timeout, Math.max(7000L, mp.getDuration()) + 1000L);
                } catch (RuntimeException unavailable) {
                    dismiss();
                }
            });
            player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            player.prepareAsync();
        } catch (java.io.IOException | RuntimeException unavailable) {
            dismiss();
        }
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
        fit(w, h);
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {}

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
        releasePlayer();
        if (!done) post(timeout);
        return true;
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE && started && !done) post(timeout);
    }

    private void dismiss() {
        if (done) return;
        done = true;
        removeCallbacks(timeout);
        releasePlayer();
        setVisibility(GONE);
        post(() -> {
            if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        });
    }

    private void releasePlayer() {
        if (player != null) {
            player.setOnPreparedListener(null);
            player.setOnErrorListener(null);
            player.setOnCompletionListener(null);
            player.release();
            player = null;
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    @Override protected void onDetachedFromWindow() {
        done = true;
        removeCallbacks(timeout);
        releasePlayer();
        super.onDetachedFromWindow();
    }
}
