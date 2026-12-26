package com.custom.rainbowwavekeyboard

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import kotlin.math.cos
import kotlin.math.exp

/**
 * Pure-Kotlin Apple iOS 26 Liquid Glass optical physics + Android 13+ AGSL RuntimeShader.
 * Zero allocations per frame on pre-API-33 fallback or inside drawKey hot loops.
 */
object LiquidGlassPhysics {

    /**
     * Fast underdamped spring squish-and-rebound for liquid droplet jelly wobble on tap (~240ms).
     * Returns (scaleX, scaleY). Master Animation OFF / Wobble OFF always returns (1f, 1f).
     */
    fun jellyScale(ageSec: Float, enabled: Boolean, strength: Float): Pair<Float, Float> {
        if (!enabled || strength <= 0.01f || ageSec < 0f || ageSec >= 0.28f) return 1f to 1f
        val env = exp(-9.5 * ageSec).toFloat()
        val osc = cos(24.0 * ageSec).toFloat()
        val amp = 0.085f * strength.coerceIn(0f, 1.4f)
        val sx = (1f + amp * env * osc).coerceIn(0.88f, 1.12f)
        val sy = (1f - amp * 0.90f * env * osc).coerceIn(0.88f, 1.12f)
        return sx to sy
    }

    /** Normalized expanding water-ripple wave envelope [0..1] radiating from tap center. */
    fun rippleRadiusFrac(ageSec: Float, speed: Float): Float {
        if (ageSec < 0f) return 0f
        val dur = (0.58f / speed.coerceIn(0.35f, 2.0f))
        return (ageSec / dur).coerceIn(0f, 1f)
    }

    /**
     * Lightweight AGSL optical shader simulating iOS 26 Liquid Glass:
     * - Ultra-clear optical lens interior (no muddy dark/grey fill)
     * - Rounded-rect SDF Fresnel edge thickness
     * - Prismatic chromatic dispersion rim (cyan / white / magenta / prism glint)
     * - Subtle caustic inner bottom bounce light
     * - Animated radial refractive water-ripple wave from exact tap (uTapPos)
     */
    const val KEYCAP_AGSL = """
        uniform float2 uOrigin;
        uniform float2 uSize;
        uniform float uRadius;
        uniform float uGlassAlpha;
        uniform float uGloss;
        uniform float uIsAction;
        uniform float2 uTapPos;
        uniform float uWaveAge;
        uniform float uWaveAmp;

        float roundedRectSDF(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - halfSize + float2(r);
            return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 fragCoord) {
            float2 local = fragCoord - uOrigin;
            float2 halfSz = max(uSize * 0.5, float2(1.0));
            float2 p = local - halfSz;
            float r = min(uRadius, min(halfSz.x, halfSz.y));
            float dist = roundedRectSDF(p, halfSz, r);

            // Soft optical edge anti-aliasing mask
            float mask = 1.0 - smoothstep(-0.7, 0.9, dist);
            if (mask <= 0.001) return half4(0.0);

            // Normalized inner coordinates [-1..1]
            float2 uv = p / halfSz;
            float rimWidth = max(min(uSize.x, uSize.y) * 0.22, 4.5);
            float fresnel = pow(clamp(1.0 + dist / rimWidth, 0.0, 1.0), 2.15);

            // Prismatic chromatic dispersion shifting along rounded curvature angle (guard (0,0) for Mali GPUs)
            float angle = (dot(uv, uv) > 0.0001) ? atan(uv.y, uv.x) : 0.0;
            float prismR = 0.5 + 0.5 * sin(angle * 2.0 + 0.35);
            float prismG = 0.5 + 0.5 * sin(angle * 2.0 + 2.45);
            float prismB = 0.5 + 0.5 * sin(angle * 2.0 + 4.55);
            float3 prism = float3(
                mix(0.75, 1.0, prismR),
                mix(0.84, 1.0, prismG),
                mix(0.86, 1.0, prismB)
            );

            // Curved top-left specular highlight + soft bottom caustic bounce
            float topSpec = smoothstep(0.08, -0.95, uv.y) * (0.48 + 0.52 * smoothstep(0.8, -0.8, uv.x));
            float bottomCaustic = smoothstep(0.28, 0.98, uv.y) * fresnel;

            // Water-ripple radial wave from exact tap coordinates
            float waveGlow = 0.0;
            if (uWaveAmp > 0.005 && uWaveAge > 0.0 && uWaveAge < 1.0) {
                float dTap = length(local - uTapPos);
                float maxR = length(uSize) * 1.15;
                float front = maxR * (1.0 - pow(1.0 - uWaveAge, 2.2));
                float band = max(min(uSize.x, uSize.y) * 0.28, 8.0);
                float ring = max(0.0, 1.0 - abs(dTap - front) / band);
                waveGlow = sin(ring * 3.14159) * (1.0 - uWaveAge) * uWaveAmp;
            }

            // Ultra-clear optical base (very subtle tint for Enter action key!)
            float3 baseTint = uIsAction > 0.5
                ? float3(0.18, 0.62, 1.0)
                : float3(0.95, 0.97, 1.0);
            float baseAlpha = uIsAction > 0.5
                ? clamp(0.32 + uGlassAlpha * 0.24, 0.24, 0.58)
                : clamp(0.055 + uGlassAlpha * 0.085, 0.04, 0.17);

            // Chromatic rim + specular + caustic + water-ripple combine cleanly
            float edgeStroke = smoothstep(-2.4, -0.2, dist) * (0.68 + 0.32 * uGloss);
            float3 color = baseTint * 0.35
                + prism * fresnel * (0.34 + 0.30 * uGloss)
                + float3(1.0) * (topSpec * 0.28 * uGloss + edgeStroke * 0.58 + bottomCaustic * 0.44 * uGloss + waveGlow * 0.72);

            float outA = clamp(
                baseAlpha + fresnel * (0.28 + 0.20 * uGloss) + topSpec * 0.15 * uGloss + edgeStroke * 0.42 + waveGlow * 0.48,
                0.0,
                0.96
            ) * mask;

            return half4(clamp(color, 0.0, 1.0) * outA, outA);
        }
    """
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class LiquidGlassShaderHolder {
    private var shader: RuntimeShader? = runCatching { RuntimeShader(LiquidGlassPhysics.KEYCAP_AGSL) }.getOrNull()

    fun configureKeycap(
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        radius: Float,
        glassAlpha: Float,
        gloss: Float,
        isAction: Boolean,
        tapLocalX: Float,
        tapLocalY: Float,
        waveAge: Float,
        waveAmp: Float
    ): RuntimeShader? {
        val sh = shader ?: return null
        sh.setFloatUniform("uOrigin", left, top)
        sh.setFloatUniform("uSize", width, height)
        sh.setFloatUniform("uRadius", radius)
        sh.setFloatUniform("uGlassAlpha", glassAlpha)
        sh.setFloatUniform("uGloss", gloss)
        sh.setFloatUniform("uIsAction", if (isAction) 1f else 0f)
        sh.setFloatUniform("uTapPos", tapLocalX, tapLocalY)
        sh.setFloatUniform("uWaveAge", waveAge)
        sh.setFloatUniform("uWaveAmp", waveAmp)
        return sh
    }
}
