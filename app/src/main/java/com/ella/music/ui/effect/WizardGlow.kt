package com.ella.music.ui.effect

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.material.RuntimeShader
import top.yukonga.miuix.kmp.material.asBrush
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported

/**
 * The MIUI OOBE "流光" glow, ported from com.android.provision's renderengine (GlowPainter +
 * GlowController + RenderViewLayout, glow.glsl verbatim):
 *
 * - RenderViewLayout lays the shader view out at 0.2 of the window and scales it back up 5x —
 *   the shader rasterizes at one fifth resolution; the same trick renders into a
 *   `fillMaxSize(0.2)` spacer upscaled by graphicsLayer.
 * - GlowController feeds uTime on a 16ms ticker and ping-pongs it 0 → 120 → 2 → 120 so the
 *   expanding ring plays once on entry while the simplex-noise aurora flows forever.
 * - needAdmission maps to [showCircle]: true plays the expanding ring (the system's
 *   first-boot path); uCircleYOffset is derived from the title's center like
 *   setCircleYOffsetWithView does with the OOBE logo.
 *
 * The shader is a dark-scene effect (screen blends over near-black). For light theme,
 * [dark] = false applies the melox trick: the layer draws at 0.9 alpha with a 15% white
 * wash over the aurora, lifting it onto a light canvas.
 */
@Composable
fun WizardGlow(
    modifier: Modifier = Modifier,
    dark: Boolean = true,
    showCircle: Boolean = true,
    circleCenterY: () -> Float? = { null },
    // Provision reveals the aurora out of black — right for a boot wizard whose
    // page IS black. Entered from a lit settings page, though, the pixels still
    // outside the expanding ring show as black corners; uMaskBase mixes them
    // toward the page canvas instead, so the wave sweeps over flat page color.
    maskBase: Color = Color.Black,
    onRingFinished: () -> Unit = {},
) {
    if (!isRuntimeShaderSupported()) return
    val shader = remember { runCatching { RuntimeShader(WizardGlowShader) }.getOrNull() } ?: return
    val brush = remember(shader) { shader.asBrush() }

    // GlowPainter's static uniforms, verbatim defaults.
    remember(shader) {
        shader.setFloatUniform("uScale2", 0.82f)
        shader.setFloatUniform("uSpeed2", 0.49f)
        shader.setFloatUniform("uColorInMin", 0.3f)
        shader.setFloatUniform("uColorInMax", 1.0f)
        shader.setFloatUniform("uColorOutMin", 0.3f)
        shader.setFloatUniform("uColorOutMax", 0.86f)
        shader.setFloatUniform("uColorMidPoint", 0.47f)
        shader.setFloatUniform("uUseOklab", 1.0f)
        // OS4 (HyperOS 2.x) Provision recolored the glow — its IntelliLightPainter
        // pins the wizard ("setting state") to palette 0: #998FEF violet with
        // #98AAFA light-blue accents over a #F2F5FB canvas. Mapped onto this
        // shader's three gradient stops with a deeper violet at the far end.
        shader.setFloatUniform("uColorBlack", 0.600f, 0.561f, 0.937f)
        shader.setFloatUniform("uColorMid", 0.596f, 0.667f, 0.980f)
        shader.setFloatUniform("uColorWhite", 0.486f, 0.435f, 0.910f)
        shader.setFloatUniform("uScale", 1.3f)
        shader.setFloatUniform("uSpeed", 0.4f)
        shader.setFloatUniform("uBrightnessInMin", 0.25f)
        shader.setFloatUniform("uBrightnessInMax", 1.0f)
        shader.setFloatUniform("uBrightnessOutMin", 0.25f)
        shader.setFloatUniform("uBrightnessOutMax", 1.0f)
        shader.setFloatUniform("uCircleThickness", 0.4f)
        shader.setFloatUniform("uCircleFinalRadius", 1.0f)
        shader.setFloatUniform("uCircleSpeed", 0.9f)
        shader.setFloatUniform("uCircleColorFreq", 1.0f)
        shader.setFloatUniform("uCircleColorSpeed", 0.0f)
        shader.setFloatUniform("uCircleEasing", 1.4f)
        shader.setFloatUniform("uCircleAnimationOffset", 0.0f)
        shader.setFloatUniform("uMaskDelay", 0.3f)
        shader.setFloatUniform("uMaskThickness", 0.3f)
        shader.setFloatUniform("uCircleScreenBlend", 1.0f)
        shader.setFloatUniform("uCircleAddBlend", 0.04f)
        shader.setFloatUniform("uCircleColorOffset", 0.25f)
        shader.setFloatUniform("uCircleUVDistort", 0.0f)
        shader.setFloatUniform("uColorToDistortWidthRatio", 0.6f)
        shader.setFloatUniform("uDistortStartTime", 0.2f)
        shader.setFloatUniform("uDistortEndTime", 0.3f)
        shader.setFloatUniform("uDistortStart", 0.0f)
        shader.setFloatUniform("uDistortEnd", 1.0f)
        shader.setFloatUniform("uStripeFrequency", 0.0f)
        shader.setFloatUniform("uStripeStrengthX", 0.0f)
        shader.setFloatUniform("uStripeStrengthY", 0.0f)
        shader.setFloatUniform("uStripeUVDistort", 0.0f)
        true
    }

    // GlowController.tickPingPong: uTime runs 0 -> 120 -> 2 -> 120 ... forever.
    var time by remember { mutableFloatStateOf(0f) }
    var direction by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        var notified = false
        while (isActive) {
            withFrameNanos { now ->
                var t = time + (now - last) / 1e9f * direction
                last = now
                if (direction > 0f && t >= 120f) {
                    direction = -1f
                    t = 120f
                } else if (direction < 0f && t <= 2f) {
                    direction = 1f
                    t = 2f
                }
                if (!notified && t >= 2f) {
                    notified = true
                    onRingFinished()
                }
                time = t
            }
        }
    }

    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        if (width <= 0f || height <= 0f) return@BoxWithConstraints

        // RenderViewLayout's mChildScale = 0.2: rasterize the soft field at one fifth of
        // each dimension, then zoom it back over the container.
        Spacer(
            Modifier.align(Alignment.Center).fillMaxSize(0.2f).graphicsLayer {
                scaleX = width / size.width.coerceAtLeast(1f)
                scaleY = height / size.height.coerceAtLeast(1f)
                alpha = if (dark) 1f else 0.9f
                compositingStrategy = CompositingStrategy.Offscreen
            }.drawWithCache {
                shader.setFloatUniform("uResolution", size.width, size.height)
                // setCircleYOffsetWithView: (parentHeight/2 - logoCenterY) / parentHeight
                shader.setFloatUniform("uCircleYOffset", circleCenterY()?.let { (height / 2f - it) / height } ?: 0f)
                onDrawBehind {
                    shader.setFloatUniform("uTime", time)
                    // Provision only runs the expanding ring on first boot (needAdmission);
                    // afterwards start(false) keeps uShowCircle=0 so the radial mask that
                    // darkens everything outside the reveal circle is fully bypassed —
                    // without this the far corners sit at the mask edge and can flicker.
                    shader.setFloatUniform("uShowCircle", if (showCircle && time <= 2f) 1f else 0f)
                    shader.setFloatUniform("uMaskBase", maskBase.red, maskBase.green, maskBase.blue)
                    drawRect(brush)
                    // melox's light-mode wash: lifts the dark-scene aurora onto a light canvas.
                    if (!dark) drawRect(Color.White, alpha = 0.15f)
                }
            },
        )
    }
}

// res/raw/glow.glsl from com.android.provision, verbatim (commented-out uniforms removed).
private const val WizardGlowShader = """
uniform float uTime;
uniform vec2 uResolution;

uniform float uScale2;
uniform float uSpeed2;
uniform float uColorInMin;
uniform float uColorInMax;
uniform float uColorOutMin;
uniform float uColorOutMax;
uniform float uColorMidPoint;
uniform float uUseOklab;
uniform vec3 uColorBlack;
uniform vec3 uColorMid;
uniform vec3 uColorWhite;

uniform float uScale;
uniform float uSpeed;
uniform float uBrightnessInMin;
uniform float uBrightnessInMax;
uniform float uBrightnessOutMin;
uniform float uBrightnessOutMax;

uniform float uShowCircle;
uniform vec3 uMaskBase;
uniform float uCircleThickness;
uniform float uCircleFinalRadius;
uniform float uCircleYOffset;
uniform float uCircleSpeed;
uniform float uCircleColorFreq;
uniform float uCircleColorSpeed;
uniform float uCircleEasing;
uniform float uCircleAnimationOffset;
uniform float uMaskDelay;
uniform float uMaskThickness;
uniform float uCircleScreenBlend;
uniform float uCircleAddBlend;
uniform float uCircleColorOffset;
uniform float uCircleUVDistort;
uniform float uColorToDistortWidthRatio;
uniform float uDistortStartTime;
uniform float uDistortEndTime;
uniform float uDistortStart;
uniform float uDistortEnd;

uniform float uStripeFrequency;
uniform float uStripeStrengthX;
uniform float uStripeStrengthY;
uniform float uStripeUVDistort;

float PI = 3.14159265359;
float TWO_PI = 6.28318530718;

vec3 oklab_mix(vec3 colA, vec3 colB, float h)
{
    const mat3 kCONEtoLMS = mat3(
    0.4121656120, 0.2118591070, 0.0883097947,
    0.5362752080, 0.6807189584, 0.2818474174,
    0.0514575653, 0.1074065790, 0.6302613616);
    const mat3 kLMStoCONE = mat3(
    4.0767245293, -1.2681437731, -0.0041119885,
    -3.3072168827, 2.6093323231, -0.7034763098,
    0.2307590544, -0.3411344290, 1.7068625689);
    vec3 lmsA = pow(kCONEtoLMS*colA, vec3(1.0/3.0));
    vec3 lmsB = pow(kCONEtoLMS*colB, vec3(1.0/3.0));
    vec3 lms = mix(lmsA, lmsB, h);
    lms *= 1.0+0.2*h*(1.0-h);
    return kLMStoCONE*(lms*lms*lms);
}

vec3 pal(in float t, in vec3 a, in vec3 b, in vec3 c, in vec3 d)
{
    return a + b*cos(6.28318*(c*t+d));
}

vec3 screenBlend(vec3 base, vec3 blend) {
    return 1.0 - (1.0 - base) * (1.0 - blend);
}

vec3 getColor (float p){
    return pal(p, vec3(0.5, 0.5, 0.5), vec3(0.5, 0.5, 0.5), vec3(1.0, 1.0, 1.0), vec3(0.0, 0.1, 0.2));
}

float map(float value, float min1, float max1, float min2, float max2) {
    float val = min2 + (value - min1) * (max2 - min2) / (max1 - min1);
    return min(max(val, min(min2, max2)), max(min2, max2));
}

vec2 map(vec2 value, vec2 min1, vec2 max1, vec2 min2, vec2 max2) {
    vec2 val = min2 + (value - min1) * (max2 - min2) / (max1 - min1);
    return vec2(
    min(max(val.x, min(min2.x, max2.x)), max(min2.x, max2.x)),
    min(max(val.y, min(min2.y, max2.y)), max(min2.y, max2.y))
    );
}

vec3 hash33(vec3 p) {
    p = fract(p * vec3(0.1031, 0.11369, 0.13787));
    p += dot(p, p.yxz + 19.19);
    return -1.0 + 2.0 * fract(vec3(
    (p.x + p.y) * p.z,
    (p.x + p.z) * p.y,
    (p.y + p.z) * p.x
    ));
}

float simplex(vec3 p) {
    const float K1 = 1.0/3.0, K2 = 1.0/6.0;
    vec3 i = floor(p + dot(p, vec3(K1)));
    vec3 d0 = p - (i - dot(i, vec3(K2)));

    vec3 e = step(vec3(0.0), d0 - d0.yzx);
    vec3 i1 = e * (1.0 - e.zxy);
    vec3 i2 = 1.0 - e.zxy * (1.0 - e);

    vec3 d1 = d0 - i1 + K2;
    vec3 d2 = d0 - i2 + 2.0*K2;
    vec3 d3 = d0 - 1.0 + 3.0*K2;

    vec4 h = max(0.6 - vec4(dot(d0, d0), dot(d1, d1), dot(d2, d2), dot(d3, d3)), 0.0);
    vec4 w = h * h * h * h;
    vec4 n = w * vec4(
    dot(d0, hash33(i)),
    dot(d1, hash33(i + i1)),
    dot(d2, hash33(i + i2)),
    dot(d3, hash33(i + 1.0))
    );
    return dot(n, vec4(31.316));
}

float getCircleGradient(vec2 uv, vec2 center, float outerRadius, float innerRadius, vec2 screenAspect) {
    float dist = length((uv - center)*screenAspect);
    return map(dist, outerRadius, innerRadius, 0.0, 1.0);
}

float easeOutQuad(float x) {
    return 1 - (1 - x) * (1 - x);
}

float parabola(float x, float k)
{
    return pow(4.0*x*(1.0-x), k);
}

vec4 main(vec2 fragCoord) {
    vec2 uv = fragCoord / uResolution;
    vec2 screenAspect = uResolution.x > uResolution.y ? vec2(1.0, uResolution.y / uResolution.x) : vec2(uResolution.x/ uResolution.y, 1.0);
    vec2 center = vec2(0.5, 0.5 - uCircleYOffset);

    float animatedTime = uTime * uCircleSpeed;
    vec3 circleColor = vec3(0.0);
    bool circleEnd = false;
    float circleMask = 0.0;
    if (animatedTime <= 1.0) {
        float k = clamp(uCircleEasing, 0.0001, 10000.0);
        animatedTime = clamp(animatedTime/(k - animatedTime * (k - 1.0)) + uCircleAnimationOffset, 0.0, 1.0);
        float distortStrength = map(animatedTime, uDistortStartTime, uDistortEndTime, uDistortStart, uDistortEnd);

        float outerRadius = map(animatedTime, 0.0, 1.0, 0.0, uCircleFinalRadius);
        float innerRadius = outerRadius - uCircleThickness;

        float stripesUVx = uv.x*TWO_PI*uStripeFrequency;
        vec2 uvDistort = vec2(sin(stripesUVx)*uStripeStrengthX, cos(stripesUVx)*uStripeStrengthY);

        float stripeDistortStrength = uStripeUVDistort;
        float circleDistortStrength = uCircleUVDistort;
        if (uShowCircle < 0.5) {
            uvDistort = vec2(0.0);
            stripeDistortStrength = 0.0;
            circleDistortStrength = 0.0;
        }

        float circleGradient = getCircleGradient(uv+uvDistort*stripeDistortStrength*distortStrength, center, outerRadius, innerRadius, screenAspect);
        float circleGradientDistort = getCircleGradient(uv+uvDistort, center, outerRadius, innerRadius, screenAspect);
        circleMask = smoothstep(0.0, 1.0, clamp(circleGradient * 2.0, 0.0, 1.0));

        circleColor = getColor(circleGradientDistort*uCircleColorFreq+uTime*uCircleColorSpeed+uCircleColorOffset)
        *parabola(circleGradientDistort, 3.0);
        float circleGradientRemap = map(circleGradient, 0.0+0.5*(1.0-uColorToDistortWidthRatio), 1.0-0.5*(1.0-uColorToDistortWidthRatio), -1.0, 1.0);
        uv += normalize(uv-center)*sign(circleGradientRemap)*parabola(abs(circleGradientRemap), 3.0)*circleDistortStrength*distortStrength;
    } else {
        circleEnd = true;
    }

    float dist = length((uv - center) * screenAspect);
    float radius = uTime * 0.9 - uMaskDelay;
    radius = easeOutQuad(min(radius, 1.0));
    float mask = 1.0 - smoothstep(radius - uMaskThickness, radius + uMaskThickness, dist);

    vec3 pos = vec3(uv * screenAspect, uTime * uSpeed);
    vec3 pos2 = vec3(uv * screenAspect, uTime * uSpeed2);
    float f1 = simplex(pos * uScale);
    float f2 = simplex(pos2 * uScale2);

    float v1 = clamp(map(f1 * 0.5 + 0.5, uBrightnessInMin, uBrightnessInMax, uBrightnessOutMin, uBrightnessOutMax), 0.0, 1.0);
    float v2 = clamp(map(f2 * 0.5 + 0.5, uColorInMin, uColorInMax, uColorOutMin, uColorOutMax), 0.0, 1.0);

    vec3 col2;
    if (v2 < uColorMidPoint) {
        float mixFactor = map(v2, 0.0, uColorMidPoint, 0.0, 1.0);
        col2 = uUseOklab > 0.5 ? oklab_mix(uColorBlack, uColorMid, mixFactor) : mix(uColorBlack, uColorMid, mixFactor);
    } else {
        float mixFactor = map(v2, uColorMidPoint, 1.0, 0.0, 1.0);
        col2 = uUseOklab > 0.5 ? oklab_mix(uColorMid, uColorWhite, mixFactor) : mix(uColorMid, uColorWhite, mixFactor);
    }

    vec3 finalColor = screenBlend(col2, vec3(v1));

    if (!circleEnd) {
        if (uShowCircle > 0.5) {
            finalColor = screenBlend(finalColor, circleColor * uCircleScreenBlend);
            finalColor += circleColor * uCircleAddBlend;
        }
    }

    if (uShowCircle > 0.5) {
        finalColor = mix(uMaskBase, finalColor, mask);
    }

    return vec4(finalColor, 1.0);
}
"""
