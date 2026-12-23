package by.belgeeby.linkbridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;

/** Floating navigation for the phone activity only. */
final class GlassNavigation extends LinearLayout {
    interface Destination { void open(String id); }
    private final ScrollView scroll;
    private final View source;
    private final TextView[] labels = new TextView[2];
    private final Glyph[] glyphs = new Glyph[2];
    private final float density;
    private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF outer = new RectF(), lens = new RectF();
    private final Path clip = new Path();
    private LinearGradient surface, rim, fill, shine;
    private android.graphics.RadialGradient reflection;
    private final android.graphics.Matrix reflectionMatrix = new android.graphics.Matrix();
    private Bitmap sample;
    private Canvas sampler;
    private int[] pixels, temp;
    private boolean dirty = true, canSample = true;
    private int selected = -1;
    private float position, stretch, surge, recoil;
    private final Path water = new Path();
    private ValueAnimator move;
    private static final int LIGHT = 0xffc7cfda, WARM = 0xffffffff;

    GlassNavigation(Context context, ScrollView scroll, View source, String status,
                    String settings, Destination destination) {
        super(context);
        this.scroll = scroll;
        this.source = source;
        density = getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(5), dp(5), dp(5), dp(5));
        setWillNotDraw(false);
        setElevation(dp(8));
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), view.getHeight() / 2f);
                outline.setAlpha(.60f);
            }
        });
        addTab(0, status, "M2 12H6L9 4L14 20L17 12H22", v -> destination.open("status"));
        addTab(1, settings,
                "M10 2H14L14.6 4.5L16.3 5.2L18.6 4L21 6.5L19.8 8.7L20.5 10.4L23 11V14L20.5 14.6L19.8 16.3L21 18.4L18.5 21L16.3 19.8L14.6 20.5L14 23H10L9.4 20.5L7.7 19.8L5.5 21L3 18.4L4.2 16.3L3.5 14.6L1 14V11L3.5 10.4L4.2 8.7L3 6.5L5.4 4L7.7 5.2L9.4 4.5Z M15.5 12.5A3.5 3.5 0 1 1 8.5 12.5A3.5 3.5 0 1 1 15.5 12.5Z",
                v -> destination.open("settings"));
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY) -> refreshGlass());
        source.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> refreshGlass());
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            int reserve = b - t + dp(18);
            if (scroll.getPaddingBottom() != reserve) scroll.setPadding(0, 0, 0, reserve);
            refreshGlass();
        });
    }

    private int dp(int value) { return Math.round(value * density); }

    private void addTab(int index, String title, String path, OnClickListener action) {
        LinearLayout tab = new LinearLayout(getContext());
        tab.setOrientation(VERTICAL);
        tab.setGravity(Gravity.CENTER);
        tab.setMinimumHeight(dp(52));
        tab.setPadding(dp(4), dp(4), dp(4), dp(4));
        tab.setFocusable(true);
        tab.setContentDescription(title);
        tab.setOnClickListener(action);
        Glyph icon = new Glyph(getContext(), path);
        glyphs[index] = icon;
        tab.addView(icon, dp(22), dp(22));
        TextView label = new TextView(getContext());
        labels[index] = label;
        label.setText(title);
        label.setTextSize(12);
        label.setTextColor(LIGHT);
        label.setGravity(Gravity.CENTER);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setIncludeFontPadding(false);
        label.setPadding(0, dp(2), 0, 0);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.addView(label, -2, -2);
        addView(tab, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    void select(String id) {
        int next = "status".equals(id) ? 0 : "settings".equals(id) ? 1 : -1;
        refreshGlass();
        if (next == selected) return;
        boolean animate = selected >= 0 && next >= 0 && isLaidOut();
        if (move != null) move.cancel();
        selected = next;
        for (int i=0; i<2; i++) getChildAt(i).setSelected(i == next);
        if (!animate) {
            surge = recoil = 0f;
            update(Math.max(0, next), 0f);
            return;
        }
        // Save both edges, including any unfinished wave when the user reverses.
        final float left0 = position - stretch * .5f;
        final float right0 = position + stretch * .5f;
        final float priorSurge = surge, priorRecoil = recoil;
        final float travel = next - position;
        move = ValueAnimator.ofFloat(0f, 1f);
        move.setDuration(510);
        move.setInterpolator(new LinearInterpolator());
        move.addUpdateListener(a -> {
            float t = (Float)a.getAnimatedValue();
            if (t >= 1f) {
                surge = recoil = 0f;
                update(next, 0f);
                return;
            }
            if (t <= 0f) return;
            float lead = smooth(t / .56f);
            float trail = smooth((t - .16f) / .64f);
            float l = left0 + (next - left0) * (next == 1 ? trail : lead);
            float r = right0 + (next - right0) * (next == 1 ? lead : trail);
            float carry = 1f - smooth(t / .28f);
            surge = priorSurge * carry + travel * (lead - trail) * (1f - carry);
            float settle = Math.max(0f, (t - .55f) / .45f);
            recoil = priorRecoil * carry + Math.abs(travel) * (float)
                    (Math.sin(settle * 2.5 * Math.PI) * (1f - settle) * (1f - settle));
            update(Math.max(0f, Math.min(1f, (l+r)*.5f)), Math.max(0f, r-l));
        });
        move.start();
    }

    private static float smooth(float u) {
        float x = Math.max(0f, Math.min(1f, u));
        return x*x*(3f-2f*x);
    }

    private void update(float x, float deformation) {
        position = x;
        stretch = deformation;
        for (int i=0; i<2; i++) {
            float weight = selected < 0 ? 0f : 1f - Math.abs(x-i);
            int tint = ColorUtils.blendARGB(LIGHT, WARM, weight);
            labels[i].setTextColor(tint);
            glyphs[i].tint(tint);
        }
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        if (move != null) move.cancel();
        super.onDetachedFromWindow();
    }

    void refreshGlass() { dirty = true; invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        if (w < 1 || h < 1) return;
        float edge = density * .6f;
        outer.set(edge, edge, w-edge, h-edge);
        clip.reset();
        clip.addRoundRect(outer, h/2f, h/2f, Path.Direction.CW);
        surface = new LinearGradient(0,0,0,h,new int[]{0xdb3c4350,0xd41b202b,0xd6282e39},
                new float[]{0f,.65f,1f}, Shader.TileMode.CLAMP);
        rim = new LinearGradient(0,0,w,h,new int[]{0xbbeaf6ff,0x24ffffff,0x50c5dfff,0x18ffffff,0x8bddedff},
                null, Shader.TileMode.CLAMP);
        fill = new LinearGradient(0,0,0,h,new int[]{0x68ffffff,0x32ffffff,0x48ffffff},
                null, Shader.TileMode.CLAMP);
        shine = new LinearGradient(0,0,0,h,new int[]{0xf5ffffff,0x55ffffff,0xa0ffffff},
                new float[]{0f,.55f,1f}, Shader.TileMode.CLAMP);
        reflection = new android.graphics.RadialGradient(0,0,Math.max(1,w*.26f),
                0x83ffffff,0x00ffffff,Shader.TileMode.CLAMP);
        int sw = Math.max(1, w / dp(5)), sh = Math.max(1, h / dp(5));
        sample = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        sampler = new Canvas(sample);
        pixels = new int[sw*sh];
        temp = new int[sw*sh];
        dirty = true;
        invalidateOutline();
    }

    // Only the small strip underneath the bar is sampled, never the bar itself.
    private void sampleContent() {
        dirty = false;
        int w = sample.getWidth(), h = sample.getHeight();
        sample.eraseColor(BelgeeMainActivity.BG);
        if (scroll.getTop()+source.getBottom()-scroll.getScrollY() <= getTop()) return;
        int saved = sampler.save();
        try {
            sampler.scale((float) w/getWidth(), (float) h/getHeight());
            sampler.translate(scroll.getLeft()+source.getLeft()-scroll.getScrollX()-getLeft(),
                    scroll.getTop()+source.getTop()-scroll.getScrollY()-getTop());
            source.draw(sampler);
        } catch (RuntimeException unsupported) {
            // Some hardware-only drawables cannot render into a software bitmap.
            canSample = false;
            return;
        } finally {
            sampler.restoreToCount(saved);
        }
        sample.getPixels(pixels,0,w,0,0,w,h);
        for (int i=0;i<2;i++) {
            soften(pixels,temp,w,h,1,w);
            soften(temp,pixels,h,w,w,1);
        }
        sample.setPixels(pixels,0,w,0,0,w,h);
    }

    private static void soften(int[] src, int[] dst, int length, int lines, int step, int stride) {
        for (int y=0;y<lines;y++) for (int x=0;x<length;x++) {
            int red=0,green=0,blue=0;
            for (int k=-2;k<=2;k++) {
                int c=src[y*stride+Math.min(length-1,Math.max(0,x+k))*step];
                red+=(c>>16)&255;
                green+=(c>>8)&255;
                blue+=c&255;
            }
            dst[y*stride+x*step]=Color.rgb(red/5,green/5,blue/5);
        }
    }

    private void coat(Canvas c, RectF shape, Shader shader, float stroke) {
        glass.setShader(shader);
        glass.setStyle(stroke == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
        glass.setStrokeWidth(stroke);
        c.drawRoundRect(shape,shape.height()/2f,shape.height()/2f,glass);
        glass.setShader(null);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (sample == null) return;
        if (dirty && canSample) sampleContent();
        c.save();
        c.clipPath(clip);
        if (canSample) c.drawBitmap(sample,null,outer,glass);
        coat(c,outer,surface,0f);
        c.restore();
        coat(c,outer,rim,density);
        if (selected < 0) return;
        float inset = getPaddingLeft();
        float half = (getWidth()-2*inset)*.5f;
        float x = inset + half*position;
        float extension = half*.5f*stretch;
        float squeeze = recoil * half * .075f;
        float y = inset - Math.min(inset*.65f, density*4f) * recoil;
        lens.set(Math.max(inset, x-extension+squeeze), y,
                Math.min(getWidth()-inset, x+half+extension-squeeze),getHeight()-y);
        float radius = Math.min(lens.height()*.5f, lens.width()*.5f);
        if (radius <= 0f) return;
        water.rewind();
        if (stretch < .001f) {
            water.addRoundRect(lens, radius, radius, Path.Direction.CW);
        } else {
            // Two rounded ends joined by a moving waist. Both sides meet with a
            // horizontal tangent, and the leading end is slightly more inflated.
            float cy = lens.centerY();
            float leftRadius = radius * (1f - .17f * Math.max(0f, surge));
            float rightRadius = radius * (1f + .17f * Math.min(0f, surge));
            float left = lens.left + leftRadius, right = lens.right - rightRadius;
            float span = right - left;
            float waist = left + span * (.5f - .15f*surge);
            float thin = radius * (1f - Math.min(.60f, .98f * stretch));
            float a = (waist-left)*.45f, b = (right-waist)*.45f;
            water.moveTo(left,cy-leftRadius);
            water.cubicTo(left+a,cy-leftRadius,waist-a,cy-thin,waist,cy-thin);
            water.cubicTo(waist+b,cy-thin,right-b,cy-rightRadius,right,cy-rightRadius);
            water.arcTo(right-rightRadius,cy-rightRadius,lens.right,cy+rightRadius,-90f,180f,false);
            water.cubicTo(right-b,cy+rightRadius,waist+b,cy+thin,waist,cy+thin);
            water.cubicTo(waist-a,cy+thin,left+a,cy+leftRadius,left,cy+leftRadius);
            water.arcTo(lens.left,cy-leftRadius,left+leftRadius,cy+leftRadius,90f,180f,false);
            water.close();
        }
        drawWater(c,fill,0f);
        reflectionMatrix.setScale(1f + .45f*stretch, .22f + .33f*stretch);
        reflectionMatrix.postTranslate(lens.centerX() + (position-.5f)*half*.85f + surge*half*.9f,
                lens.top - density*2f + radius*stretch*.6f);
        reflection.setLocalMatrix(reflectionMatrix);
        drawWater(c,reflection,0f);
        drawWater(c,shine,density*(1f + stretch*.65f));
    }

    private void drawWater(Canvas canvas, Shader shader, float stroke) {
        glass.setStyle(stroke == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
        glass.setStrokeWidth(stroke);
        glass.setShader(shader);
        canvas.drawPath(water, glass);
        glass.setShader(null);
    }

    private static final class Glyph extends View {
        final Path path;
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(Context context, String data) {
            super(context);
            path = PathParser.createPathFromPathData(data);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.9f);
            pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setColor(LIGHT);
        }
        void tint(int color) { pen.setColor(color); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            c.save();
            c.scale(getWidth()/24f,getHeight()/24f);
            c.drawPath(path,pen);
            c.restore();
        }
    }
}
