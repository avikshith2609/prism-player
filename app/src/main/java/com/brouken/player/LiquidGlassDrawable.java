package com.brouken.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * Liquid Glass over the video, as Apple does it: the picture behind (see {@link GlassBackdrop}) seen
 * through the glass, blurred a little and made more vivid, bent at the edges into a compressed ring
 * like a thick lens, with a colour fringe where the light splits, a thin bright rim on the side facing
 * the light and on the opposite inner wall, and a glow from within when pressed.
 * <p>
 * The lens shader is adapted from Liquid Glass Android by pandadog (github.com/QWEA0/liquid-glass-android,
 * MIT licence): the rounded box SDF, the inverse-power refraction profile, the per-channel dispersion,
 * the vibrancy curve and the two-lobe rim light. On Android 12 and older, or until the first video
 * frame is copied, it's drawn as {@link GlassDrawable}.
 */
public class LiquidGlassDrawable extends Drawable {

    /** Adapted from GlassLensRenderer.LENS_AGSL (Liquid Glass Android, MIT): one shape, no touch bump. */
    public static final String LENS_AGSL = ""
            + "uniform shader content;\n"
            + "uniform float  margin;\n"
            + "uniform float2 viewSize;\n"
            + "uniform float  radius;\n"
            + "uniform float  bevel;\n"
            + "uniform float  refractPx;\n"
            + "uniform float  falloff;\n"
            + "uniform float2 sampleHi;\n"
            + "uniform float  dispersion;\n"
            + "uniform float2 lightDir;\n"
            + "uniform float  specStrength;\n"
            + "uniform float  rimBandMax;\n"
            + "uniform float4 tintColor;\n"
            + "uniform float  dimAmount;\n"
            + "uniform float  satFactor;\n"
            + "uniform float  press;\n"
            + "\n"
            + "float sdRoundedBox(float2 p, float2 b, float r) {\n"
            + "    float2 q = abs(p) - b + r;\n"
            + "    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "float lensSDF(float2 p) {\n"
            + "    return sdRoundedBox(p - viewSize * 0.5, viewSize * 0.5, radius);\n"
            + "}\n"
            + "\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 p = coord - float2(margin, margin);\n"
            + "    if (p.x < 0.0 || p.y < 0.0 || p.x > viewSize.x || p.y > viewSize.y) {\n"
            + "        return half4(0.0);\n"
            + "    }\n"
            + "    float d = lensSDF(p);\n"
            + "    float cov = clamp(0.5 - d / 1.5, 0.0, 1.0);\n"
            + "    if (cov <= 0.004) {\n"
            + "        return half4(0.0);\n"
            + "    }\n"
            + "    float2 n = float2(lensSDF(p + float2(1.0, 0.0)) - lensSDF(p - float2(1.0, 0.0)),\n"
            + "                      lensSDF(p + float2(0.0, 1.0)) - lensSDF(p - float2(0.0, 1.0)));\n"
            + "    float nLen = length(n);\n"
            + "    if (nLen > 0.0001) { n = n / nLen; } else { n = float2(0.0, -1.0); }\n"
            // thickness profile: flat inside, a bevel band at the edge; inverse-power falloff
            + "    float t = clamp(-d / max(bevel, 1.0), 0.0, 1.0);\n"
            + "    float gB = pow(5.0, -falloff);\n"
            + "    float slope = (pow(1.0 + 4.0 * t, -falloff) - gB) / (1.0 - gB);\n"
            // refraction: sample inwards along the normal, a compressed mirror of the inside at the edge
            + "    float refr = refractPx * (1.0 + 0.6 * press);\n"
            + "    float2 offset = n * (-slope * refr);\n"
            + "    float2 lo = float2(0.5, 0.5);\n"
            + "    float2 cR = clamp(coord + offset * (1.0 - dispersion * slope), lo, sampleHi);\n"
            + "    float2 cG = clamp(coord + offset, lo, sampleHi);\n"
            + "    float2 cB = clamp(coord + offset * (1.0 + dispersion * slope), lo, sampleHi);\n"
            + "    float3 col = float3(content.eval(cR).r, content.eval(cG).g, content.eval(cB).b);\n"
            // vibrancy: more saturation for muted colours, less for strong ones, highlights protected
            + "    float lum = dot(col, float3(0.2126, 0.7152, 0.0722));\n"
            + "    float satNow = max(col.r, max(col.g, col.b)) - min(col.r, min(col.g, col.b));\n"
            + "    float room = 1.0 - smoothstep(0.2, 0.85, satNow);\n"
            + "    float hl = 1.0 - smoothstep(0.75, 0.98, lum);\n"
            + "    float amount = 1.0 + (satFactor - 1.0) * mix(0.3, 1.0, room * hl);\n"
            + "    col = clamp(mix(float3(lum), col, amount), float3(0.0), float3(1.0));\n"
            + "    col = mix(col, tintColor.rgb, tintColor.a);\n"
            + "    col = col * (1.0 - dimAmount);\n"
            // light: two symmetric lobes of the rim (facing the light, and the inner wall opposite)
            + "    float facing = dot(n, -lightDir);\n"
            + "    float lobeF = pow(max(facing, 0.0), 4.5);\n"
            + "    float lobeB = pow(max(-facing, 0.0), 4.5);\n"
            + "    float bandW = clamp(bevel * 0.3, 2.0, rimBandMax);\n"
            + "    float glowIn = clamp((-d - 1.0) / 2.0, 0.0, 1.0);\n"
            + "    float glow = glowIn * pow(clamp(1.0 - (-d - 3.0) / bandW, 0.0, 1.0), 1.5) * cov;\n"
            + "    float hair = clamp(1.0 - abs(d + 1.0) / 2.0, 0.0, 1.0) * cov;\n"
            + "    float spec = (hair * 0.70 * (lobeF + lobeB) + glow * 0.10 * lobeF) * specStrength * (1.0 - 0.35 * press);\n"
            + "    col += float3(spec);\n"
            // pressed: lit from within
            + "    col += float3(0.07 * press);\n"
            + "    col = clamp(col, float3(0.0), float3(1.0));\n"
            + "    return half4(half3(col * cov), half(cov));\n"
            + "}\n";

    private static boolean shaderBroken;
    /** The "Liquid Glass" setting: off draws {@link GlassDrawable} (lighter on slow TV boxes). */
    private static boolean enabled = true;

    public static void setEnabled(boolean on) {
        enabled = on;
    }

    private final GlassDrawable fallback;
    private final int shape;
    private final float density;
    private final float radiusPx;
    private final float blurPx;
    private final float dim;
    private final int tint;
    private final float saturation;
    private final float spec;

    @Nullable
    private Object node;     // RenderNode (API 29+)
    @Nullable
    private Object shader;   // RuntimeShader (API 33+)
    private final Matrix matrix = new Matrix();
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final int[] location = new int[2];
    private final Runnable onFrame = this::invalidateSelf;
    private int effectWidth = -1;
    private int effectHeight = -1;
    private float effectPress = -1f;
    private boolean pressed;
    private boolean focused;
    private int alpha = 255;
    /** Drawn over black with no video behind (the start page): the lens, rims and body, never the drawn glass. */
    private boolean alwaysOverBlack;

    private LiquidGlassDrawable(Context context, GlassDrawable fallback, int shape, float radiusDp, float blurDp,
                                float dim, int tint, float saturation, float spec) {
        this.fallback = fallback;
        this.shape = shape;
        this.density = context.getResources().getDisplayMetrics().density;
        this.radiusPx = radiusDp * density;
        this.blurPx = blurDp * density;
        this.dim = dim;
        this.tint = tint;
        this.saturation = saturation;
        this.spec = spec;
    }

    /** Controls over the video, little text: clear glass (light blur, a little dimmed). */
    public static LiquidGlassDrawable clear(Context context, int shape, float radiusDp) {
        return new LiquidGlassDrawable(context, GlassDrawable.clear(context, shape, radiusDp), shape, radiusDp,
                2.5f, 0.18f, 0x00000000, 1.4f, 1.2f);
    }

    /**
     * The dock: clear glass, but darker (as the dimming under Apple's player controls), so the white time
     * bar and time stay readable over bright scenes.
     */
    public static LiquidGlassDrawable dock(Context context, float radiusDp) {
        return new LiquidGlassDrawable(context, GlassDrawable.clear(context, GlassDrawable.SHAPE_ROUND_RECT, radiusDp),
                GlassDrawable.SHAPE_ROUND_RECT, radiusDp, 4f, 0.36f, 0x1A000000, 1.35f, 1.2f);
    }

    /** Pills and cards with text over the video: more blur and a dark tint, for legibility. */
    public static LiquidGlassDrawable regular(Context context, int shape, float radiusDp) {
        return new LiquidGlassDrawable(context, GlassDrawable.regular(context, shape, radiusDp), shape, radiusDp,
                9f, 0.05f, 0x6B101012, 1.45f, 1.0f);
    }

    /** Panels: frosted (much blur, darker tint). */
    public static LiquidGlassDrawable frosted(Context context, int shape, float radiusDp) {
        return new LiquidGlassDrawable(context, GlassDrawable.frosted(context, shape, radiusDp, false), shape, radiusDp,
                20f, 0.0f, 0x8C141416, 1.5f, 1.0f);
    }

    /**
     * The start page, on pure black: nothing behind to bend, so the glass shows as Apple's does on a
     * black screen, by its light: the bright rim on the side facing the light and on the opposite inner
     * wall, and a faint body.
     */
    public static LiquidGlassDrawable onBlack(Context context, int shape, float radiusDp) {
        final LiquidGlassDrawable glass = new LiquidGlassDrawable(context, GlassDrawable.regular(context, shape, radiusDp),
                shape, radiusDp, 0f, 0f, 0x24FFFFFF, 1f, 1.7f);
        glass.alwaysOverBlack = true;
        return glass;
    }

    /** A panel over the black start page: as {@link #onBlack}, a little lighter. */
    public static LiquidGlassDrawable panelOnBlack(Context context, float radiusDp) {
        final LiquidGlassDrawable glass = new LiquidGlassDrawable(context,
                GlassDrawable.frosted(context, GlassDrawable.SHAPE_ROUND_RECT, radiusDp, false),
                GlassDrawable.SHAPE_ROUND_RECT, radiusDp, 0f, 0f, 0x30FFFFFF, 1f, 1.5f);
        glass.alwaysOverBlack = true;
        return glass;
    }

    /** Whether the real glass can be drawn here (Android 13+). */
    public static boolean supported() {
        return enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !shaderBroken;
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        fallback.setBounds(bounds);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        // (on the start page, a player left open in the background is not behind this glass)
        final GlassBackdrop backdrop = alwaysOverBlack ? null : GlassBackdrop.current();
        final Bitmap frame = backdrop != null ? backdrop.frame() : null;
        final View host = getCallback() instanceof View ? (View) getCallback() : null;
        if (backdrop != null && supported()) {
            backdrop.addListener(onFrame);
            backdrop.request();
        }
        // No picture yet (the video hasn't started, or it's coming back): the glass over black, as the
        // screen is, rather than the drawn glass (which looked like another design for a moment)
        final boolean overBlack = frame == null && (alwaysOverBlack || (backdrop != null && backdrop.hasSurface()));
        if (!supported() || (frame == null && !overBlack) || host == null || !canvas.isHardwareAccelerated()
                || getBounds().width() <= 0 || getBounds().height() <= 0
                || (frame != null && backdrop.surfaceWidth() <= 0)) {
            fallback.draw(canvas);
            return;
        }
        try {
            drawGlass(canvas, backdrop, frame, host);
        } catch (RuntimeException e) {
            // A driver that can't compile or run the shader: the drawn glass from now on
            shaderBroken = true;
            fallback.draw(canvas);
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private void drawGlass(Canvas canvas, GlassBackdrop backdrop, @Nullable Bitmap frame, View host) {
        final Rect bounds = getBounds();
        final int width = bounds.width();
        final int height = bounds.height();
        final int margin = (int) Math.ceil(blurPx * 2f) + 2;

        if (node == null) {
            node = new RenderNode("NcpLiquidGlass");
        }
        final RenderNode renderNode = (RenderNode) node;
        if (shader == null) {
            shader = new RuntimeShader(LENS_AGSL);
        }
        final RuntimeShader lens = (RuntimeShader) shader;

        // The picture behind this piece of glass (with a margin for the blur), in its own coordinates
        host.getLocationOnScreen(location);
        final float left = location[0] + bounds.left;
        final float top = location[1] + bounds.top;
        renderNode.setPosition(0, 0, width + 2 * margin, height + 2 * margin);
        final RecordingCanvas recording = renderNode.beginRecording();
        recording.drawColor(Color.BLACK);
        if (frame != null) {
            matrix.setScale(backdrop.surfaceWidth() / (float) frame.getWidth(), backdrop.surfaceHeight() / (float) frame.getHeight());
            matrix.postTranslate(backdrop.surfaceLeft() - left + margin, backdrop.surfaceTop() - top + margin);
            recording.drawBitmap(frame, matrix, bitmapPaint);
        }
        renderNode.endRecording();

        // Pressed: the full liquid press; focused (TV remote): lit, less bent
        final float press = pressed ? 1f : focused ? 0.6f : 0f;
        if (width != effectWidth || height != effectHeight || press != effectPress) {
            effectWidth = width;
            effectHeight = height;
            effectPress = press;
            final float minDim = Math.min(width, height);
            final float radius = shape == GlassDrawable.SHAPE_ROUND_RECT ? Math.min(radiusPx, minDim / 2f) : minDim / 2f;
            // Lens sized to the piece: smaller controls bend less (as Liquid Glass Android's adaptive scale)
            final float bevel = Math.max(2f, Math.min(16f * density, minDim * 0.3f));
            final float refract = Math.min(48f * density, 0.7f * minDim * Math.min(1f, minDim / (110f * density)));
            final float rimBand = Math.max(2f, Math.min(2.5f * density, minDim * 0.05f));
            lens.setFloatUniform("margin", margin);
            lens.setFloatUniform("viewSize", width, height);
            lens.setFloatUniform("radius", radius);
            lens.setFloatUniform("bevel", bevel);
            lens.setFloatUniform("refractPx", refract);
            lens.setFloatUniform("falloff", 2f);
            lens.setFloatUniform("sampleHi", width + 2 * margin - 0.5f, height + 2 * margin - 0.5f);
            lens.setFloatUniform("dispersion", 0.12f);
            lens.setFloatUniform("lightDir", 0.866f, 0.5f);
            lens.setFloatUniform("specStrength", spec);
            lens.setFloatUniform("rimBandMax", rimBand);
            lens.setFloatUniform("tintColor", Color.red(tint) / 255f, Color.green(tint) / 255f,
                    Color.blue(tint) / 255f, Color.alpha(tint) / 255f);
            lens.setFloatUniform("dimAmount", dim);
            lens.setFloatUniform("satFactor", saturation);
            lens.setFloatUniform("press", press);
            RenderEffect effect = RenderEffect.createRuntimeShaderEffect(lens, "content");
            if (blurPx > 0.5f) {
                effect = RenderEffect.createChainEffect(effect,
                        RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP));
            }
            renderNode.setRenderEffect(effect);
        }
        renderNode.setAlpha(alpha / 255f);

        final int save = canvas.save();
        canvas.translate(bounds.left - margin, bounds.top - margin);
        canvas.drawRenderNode(renderNode);
        canvas.restoreToCount(save);
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        fallback.setState(state);
        boolean nowPressed = false;
        boolean nowFocused = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) {
                nowPressed = true;
            } else if (s == android.R.attr.state_focused) {
                nowFocused = true;
            }
        }
        if (nowPressed != pressed || nowFocused != focused) {
            pressed = nowPressed;
            focused = nowFocused;
            invalidateSelf();
            return true;
        }
        return false;
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        fallback.getOutline(outline);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        fallback.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        fallback.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
