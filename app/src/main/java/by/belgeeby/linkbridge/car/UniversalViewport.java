package by.belgeeby.linkbridge.car;

/** One transform shared by the USB menu and its inverse touch mapping. */
public final class UniversalViewport {
    public final int width, height, logicalWidth, logicalHeight;
    public final float scale, left, top;
    private final float inputX, inputY;

    public UniversalViewport(int w, int h, int sourceWidth, int sourceHeight) {
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("Invalid viewport");
        width = w;
        height = h;
        inputX = sourceWidth > 0 ? (float) w / sourceWidth : 1f;
        inputY = sourceHeight > 0 ? (float) h / sourceHeight : 1f;
        // The dashboard uses 720 design units vertically. Reflow by width within
        // 5:3 ... 3:1. Beyond this range center the canvas without distorting it.
        logicalHeight = 720;
        logicalWidth = Math.max(1200, Math.min(2160, Math.round(720f * w / h)));
        scale = Math.min((float) w / logicalWidth, (float) h / logicalHeight);
        left = Math.max(0f, (w - logicalWidth * scale) * .5f);
        top = Math.max(0f, (h - logicalHeight * scale) * .5f);
    }

    public float surfaceX(float x) { return x * inputX; }
    public float surfaceY(float y) { return y * inputY; }
    public float menuX(float x) { return (x - left) / scale; }
    public float menuY(float y) { return (y - top) / scale; }
    public boolean inside(float x, float y) {
        return x >= 0 && y >= 0 && x < logicalWidth && y < logicalHeight;
    }
}
