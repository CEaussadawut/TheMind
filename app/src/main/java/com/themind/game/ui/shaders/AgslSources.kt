package com.themind.game.ui.shaders

/**
 * AGSL (Android Graphics Shading Language) sources for every RuntimeShader in The Mind.
 *
 * Conventions used by every shader so they compose cleanly over the cosmic table:
 * - Output is always valid premultiplied colour (`mindPremul()` guarantees alpha >= every channel),
 *   so light on the dark AMOLED table reads as luminous glow without relying on additive blending.
 * - Every declared uniform is used (unused uniforms can be stripped by the compiler and then
 *   `setFloatUniform` would throw).
 * - No `pow()` on values that may be negative, explicit float literals everywhere, constant loop bounds.
 * - Time-driven motion uses phases that are periodic over the wrap period of the Kotlin clock, so
 *   nothing ever visibly jumps when the clock wraps.
 */
internal object AgslSources {

    private const val COMMON = """
const float TAU = 6.28318530718;

float hash12(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float2 hash22(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * float3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + float2(1.0, 0.0));
    float c = hash12(i + float2(0.0, 1.0));
    float d = hash12(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(float2 p) {
    float2 q = p;
    float v = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        v += amp * vnoise(q);
        q = float2(q.x * 1.6 + q.y * 1.2, q.y * 1.6 - q.x * 1.2) + float2(1.7, 9.2);
        amp *= 0.5;
    }
    return v;
}

float gauss(float x, float w) {
    float k = x / w;
    return exp(-k * k);
}

half4 mindPremul(float3 rgb, float extraAlpha) {
    float3 c = clamp(rgb, 0.0, 1.0);
    float a = clamp(max(extraAlpha, max(c.r, max(c.g, c.b))), 0.0, 1.0);
    return half4(half3(c), half(a));
}
"""

    /**
     * Flowing astral nebula — domain-warped fbm mist drifting between cyan, violet and magenta.
     * Rendered into a quarter-resolution offscreen layer and upscaled (it is soft by design).
     * Calm in the centre so cards always stay the hero.
     */
    const val NEBULA = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTension;
uniform float iPulse;
""" + COMMON + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float aspect = iResolution.x / iResolution.y;
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);
    float ph = iTime * TAU / 600.0;

    float2 drift = float2(cos(ph * 3.0), sin(ph * 2.0)) * 0.9
                 + float2(sin(ph * 5.0), cos(ph * 4.0)) * 0.25;
    float2 s = p * 2.6;
    float2 q = float2(fbm(s + drift), fbm(s + float2(5.2, 1.3) - drift * 0.7));
    float f = fbm(s + 2.6 * q + float2(sin(ph * 7.0), cos(ph * 6.0)) * 0.35);

    float3 indigo = float3(0.10, 0.12, 0.30);
    float3 violet = float3(0.49, 0.23, 0.93);
    float3 cyan = float3(0.17, 0.91, 0.96);
    float3 magenta = float3(0.91, 0.21, 0.54);

    float3 col = mix(indigo, violet, smoothstep(0.30, 0.78, f));
    col = mix(col, cyan, smoothstep(0.50, 0.95, q.x) * 0.55);
    col = mix(col, magenta, smoothstep(0.52, 0.95, q.y) * 0.50);

    float d = length(p);
    float edge = smoothstep(0.10, 0.58, d);
    float density = smoothstep(0.34, 0.92, f) * (0.22 + 0.78 * edge);
    density *= 0.62 + 0.30 * iPulse + 0.18 * iTension;
    float a = clamp(density, 0.0, 0.72);
    return mindPremul(col * a * 0.85, a * 0.42);
}
"""

    /**
     * Soft table FX, rendered at half resolution: the silence-tension lub-dub heartbeat vignette
     * and the telepathic shockwave ring. Each effect sits behind a uniform branch, so the GPU
     * skips whatever is idle.
     */
    const val SOFT_FX = """
uniform float2 iResolution;
uniform float iTime;
uniform float iTension;
uniform float iBeat;
uniform float iPulse;
uniform float iPulseAmp;
""" + COMMON + """
half4 main(float2 fragCoord) {
    float2 res = iResolution;
    float2 uv = fragCoord / res;
    float minDim = min(res.x, res.y);
    float2 p = (fragCoord - res * 0.5) / minDim;
    float d = length(p);
    float3 light = float3(0.0);
    float dark = 0.0;

    if (iTension > 0.003) {
        // Superellipse distance to the screen perimeter (0 centre .. 1 edge), organically wobbled.
        float2 e = abs(uv - 0.5) * 2.0;
        float e2x = e.x * e.x;
        float e2y = e.y * e.y;
        float edge = sqrt(sqrt(e2x * e2x + e2y * e2y));
        float ph = iTime * TAU / 600.0;
        float wobble = (vnoise(p * 3.2 + float2(cos(ph * 40.0), sin(ph * 40.0)) * 3.0) - 0.5) * 0.16;
        float vig = smoothstep(0.62 - 0.22 * iTension, 1.12, edge + wobble);
        float beat = iTension * (0.38 + 0.62 * iBeat);
        float3 violet = float3(0.49, 0.23, 0.93);
        float3 crimson = float3(1.0, 0.18, 0.33);
        float3 vigCol = mix(violet, crimson, clamp(0.30 + 0.70 * iBeat, 0.0, 1.0));
        light += vigCol * vig * beat * 0.80;
        dark += vig * iTension * 0.50;
    }

    if (iPulseAmp > 0.001) {
        float maxR = length(res * 0.5) / minDim;
        float pr = clamp(iPulse, 0.0, 1.0);
        float inv = 1.0 - pr;
        float eased = 1.0 - inv * inv * inv;
        float r = eased * maxR * 1.08;
        float fade = inv * sqrt(inv) * iPulseAmp;
        float w = 0.010 + 0.045 * pr;
        float ring = gauss(d - r, w);
        float ringOut = gauss(d - r - w * 0.55, w * 0.7);
        float ringIn = gauss(d - r + w * 0.55, w * 0.7);
        float echo = gauss(d - r * 0.80, w * 1.6) * 0.45 + gauss(d - r * 0.60, w * 2.4) * 0.22;
        float wash = (1.0 - smoothstep(0.0, r + 0.001, d)) * 0.07;
        float3 cyan = float3(0.17, 0.91, 0.96);
        float3 pulseCol = float3(0.80, 0.98, 1.0) * ring
                        + float3(0.91, 0.35, 0.80) * ringOut * 0.40
                        + float3(0.20, 0.55, 1.0) * ringIn * 0.50
                        + cyan * (echo + wash);
        light += pulseCol * fade;
    }

    return mindPremul(light, clamp(dark, 0.0, 0.80));
}
"""

    /**
     * Sharp table FX, only rendered while a shuriken slash or mistake fracture is live:
     * a razor-thin chromatic katana slash and a crimson log-polar Voronoi glass fracture.
     */
    const val SHARP_FX = """
uniform float2 iResolution;
uniform float iSlash;
uniform float iSlashAmp;
uniform float iFracture;
uniform float iFractureAmp;
""" + COMMON + """
half4 main(float2 fragCoord) {
    float2 res = iResolution;
    float2 uv = fragCoord / res;
    float minDim = min(res.x, res.y);
    float2 p = (fragCoord - res * 0.5) / minDim;
    float d = length(p);
    float maxR = length(res * 0.5) / minDim;
    float3 light = float3(0.0);
    float dark = 0.0;
    float3 cyan = float3(0.17, 0.91, 0.96);
    float3 crimson = float3(1.0, 0.18, 0.33);

    if (iSlashAmp > 0.001) {
        float s = clamp(iSlash, 0.0, 1.0);
        float2 dir = normalize(float2(1.0, -1.35));
        float2 nrm = float2(-dir.y, dir.x);
        float2 rel = p - float2(0.0, 0.05);
        float along = dot(rel, dir);
        float across = dot(rel, nrm);
        float L = maxR * 1.1;
        float hs = clamp(s / 0.30, 0.0, 1.0);
        float hInv = 1.0 - hs;
        float headT = 1.0 - hInv * hInv * hInv;
        float tailT = clamp((s - 0.12) / 0.62, 0.0, 1.0);
        tailT = tailT * tailT;
        float head = mix(-L, L, headT);
        float tail = mix(-L, L, tailT);
        float seg = smoothstep(tail - 0.02, tail + 0.08, along) * (1.0 - smoothstep(head - 0.01, head + 0.004, along));
        float sFade = (1.0 - smoothstep(0.55, 1.0, s)) * iSlashAmp;
        float aa = abs(across);
        float core = exp(-aa / 0.0032);
        float glow = exp(-aa / 0.028);
        float wide = exp(-aa / 0.11) * 0.22;
        float fringeR = exp(-abs(across - 0.007) / 0.006);
        float fringeB = exp(-abs(across + 0.007) / 0.006);
        float sparkle = step(0.93, hash12(floor(float2(along * 240.0, across * 36.0)))) * glow;
        float3 slashCol = float3(0.92, 1.0, 1.0) * core * 1.3
                        + cyan * glow * 0.85
                        + float3(0.22, 0.74, 0.97) * wide
                        + float3(1.0, 0.30, 0.62) * fringeR * 0.32
                        + float3(0.30, 0.42, 1.0) * fringeB * 0.48
                        + float3(0.85, 1.0, 1.0) * sparkle * 0.55;
        float flare = exp(-length(float2(along - head, across)) / 0.035) * (1.0 - smoothstep(0.28, 0.45, s));
        light += (slashCol * seg + float3(0.85, 1.0, 1.0) * flare) * sFade;
        light += cyan * 0.05 * exp(-s * 7.0) * iSlashAmp;
    }

    if (iFractureAmp > 0.001) {
        float fr = clamp(iFracture, 0.0, 1.0);
        float a = atan(p.y, p.x + 0.00001);
        float N = 9.0;
        float2 g = float2((a / TAU + 0.5) * N, log(d + 0.03) * 2.4);
        float2 gi = floor(g);
        float2 gf = fract(g);
        float f1 = 8.0;
        float f2 = 8.0;
        float2 cellId = float2(0.0);
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                float2 o = float2(float(i), float(j));
                float2 id = gi + o;
                id.x = mod(id.x, N);
                float2 h = hash22(id + 17.0);
                float2 pt = o + 0.15 + 0.70 * h - gf;
                float dd = dot(pt, pt);
                if (dd < f1) {
                    f2 = f1;
                    f1 = dd;
                    cellId = id;
                } else if (dd < f2) {
                    f2 = dd;
                }
            }
        }
        float edgeDist = sqrt(f2) - sqrt(f1);
        float lineW = 0.0075 / (d + 0.06);
        float crack = 1.0 - smoothstep(0.0, lineW, edgeDist);
        float rayCoord = fract(a / TAU * 7.0 + 0.10 * vnoise(float2(d * 9.0, 3.7)) + 0.5);
        float rayDist = abs(rayCoord - 0.5) * (TAU / 7.0) * d;
        float ray = exp(-rayDist / 0.0028) * smoothstep(0.02, 0.10, d);
        float rs = clamp(fr / 0.30, 0.0, 1.0);
        float rInv = 1.0 - rs;
        float reveal = (1.0 - rInv * rInv * rInv) * maxR * 1.05;
        float inside = 1.0 - smoothstep(reveal - 0.02, reveal + 0.01, d);
        float front = gauss(d - reveal, 0.018) * (1.0 - rs * 0.6);
        float fFade = (1.0 - smoothstep(0.42, 1.0, fr)) * iFractureAmp;
        float facet = hash12(cellId + 3.1) * 0.10;
        float3 crackCol = mix(crimson, float3(1.0, 0.92, 0.95), 0.55);
        float3 shardLight = crackCol * (crack * 0.85 + ray * 1.1) * inside + crimson * (facet * inside + front * 0.7);
        float2 e = abs(uv - 0.5) * 2.0;
        float e2x = e.x * e.x;
        float e2y = e.y * e.y;
        float edge = sqrt(sqrt(e2x * e2x + e2y * e2y));
        float shockVig = smoothstep(0.30, 1.10, edge);
        float shock = exp(-fr * 3.2);
        float flash = exp(-d / 0.22) * exp(-fr * 9.0) * 0.55;
        light += (shardLight + crimson * shockVig * shock * 0.95 + float3(1.0, 0.85, 0.9) * flash) * fFade;
        dark += shockVig * shock * 0.30 * iFractureAmp;
    }

    return mindPremul(light, clamp(dark, 0.0, 0.80));
}
"""

    /**
     * Soft multi-ring telepathic halo around a rounded rectangle (cards, pods, avatars).
     * Drawn behind the element into an expanded rect; the element's interior is left untouched.
     */
    const val AURA = """
uniform float2 iSize;
uniform float2 iOrigin;
uniform float iRadius;
uniform float iIntensity;
uniform float iPhase;
uniform float iSpread;
uniform float iRings;
uniform float4 iColor;
""" + COMMON + """
float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fragCoord) {
    float2 lp = fragCoord - iOrigin - iSize * 0.5;
    float r = min(iRadius, min(iSize.x, iSize.y) * 0.5);
    float d = sdRoundBox(lp, iSize * 0.5, r);
    float outside = smoothstep(-1.5, 0.5, d);
    float dn = max(d, 0.0) / max(iSpread, 1.0);
    float t = clamp(iIntensity, 0.0, 1.5);

    float breath = 0.82 + 0.18 * sin(iPhase * TAU);
    float glow = exp(-dn * (4.2 - 1.6 * min(t, 1.0))) * (0.20 + 0.62 * t) * breath;

    float rings = 0.0;
    for (int k = 0; k < 3; k++) {
        float rp = fract(iPhase + float(k) / 3.0);
        float rr = rp * 0.85;
        float fadeRing = (1.0 - rp) * (1.0 - rp);
        rings += gauss(dn - rr, 0.035 + 0.06 * rp) * fadeRing;
    }
    rings *= iRings * (0.15 + 0.85 * min(t, 1.0));

    float tail = 1.0 - smoothstep(0.82, 1.0, dn);
    float3 col = iColor.rgb * (glow + rings * 0.75) + float3(1.0) * rings * 0.10 * t;
    return mindPremul(col * tail * outside * iColor.a, 0.0);
}
"""

    /** Iridescent metallic foil sweep + sparkle glints for playable / highlighted cards. */
    const val FOIL = """
uniform float2 iSize;
uniform float iTime;
uniform float iIntensity;
uniform float4 iTint;
""" + COMMON + """
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iSize;
    float diag = uv.x * 0.8 + (1.0 - uv.y) * 0.6;
    float sweep = fract(iTime * 0.25) * 2.8 - 0.7;
    float band = gauss(diag - sweep, 0.12);
    float fine = gauss(diag - sweep - 0.17, 0.035) * 0.55;

    float h = diag * 2.1 + uv.y * 0.7 + iTime * 0.12;
    float3 irid = 0.5 + 0.5 * cos(TAU * (h + float3(0.0, 0.33, 0.67)));
    float3 col = mix(float3(1.0), irid, 0.55) * (band * 0.50 + fine) + iTint.rgb * band * 0.18;

    float2 cell = floor(fragCoord / 7.0);
    float rnd = hash12(cell);
    float tw = max(0.0, sin(iTime * 3.0 + rnd * 40.0));
    tw = tw * tw * tw * tw;
    tw = tw * tw * tw * tw;
    col += float3(1.0) * tw * step(0.90, rnd) * 0.45 * (0.25 + band);

    float edgeX = min(uv.x, 1.0 - uv.x);
    float edgeY = min(uv.y, 1.0 - uv.y);
    float rim = exp(-min(edgeX, edgeY) / 0.035) * 0.22;
    col += iTint.rgb * rim;

    return mindPremul(col * iIntensity * 0.85, 0.0);
}
"""

    /** Swirling telepathic plasma inside the Concentration Orb; brightens as minds sync. */
    const val ORB_PLASMA = """
uniform float2 iSize;
uniform float iSpin;
uniform float iPhase;
uniform float iProgress;
uniform float iTouch;
uniform float4 iColorA;
uniform float4 iColorB;
""" + COMMON + """
half4 main(float2 fragCoord) {
    float2 p = (fragCoord - iSize * 0.5) / (min(iSize.x, iSize.y) * 0.5);
    float r = length(p);
    float cs = cos(iSpin);
    float sn = sin(iSpin);
    float2 q = float2(p.x * cs - p.y * sn, p.x * sn + p.y * cs);

    float n = fbm(q * 2.3 + float2(cos(iPhase), sin(iPhase)) * 0.7);
    float n2 = fbm(q * 4.2 - float2(sin(iPhase * 2.0), cos(iPhase)) * 0.5 + n * 1.4);

    float energy = 0.30 + 0.70 * clamp(iProgress, 0.0, 1.0);
    float core = exp(-r * (3.4 - 1.4 * iTouch)) * (0.30 + 0.70 * energy);
    float fil = smoothstep(0.46, 0.86, n2) * (1.0 - smoothstep(0.50, 1.0, r)) * (0.30 + 0.70 * energy);
    float rim = exp(-abs(r - 0.93) / 0.05) * 0.28 * (0.45 + 0.55 * iTouch);

    float3 col = mix(iColorA.rgb, iColorB.rgb, clamp(n * 1.25 - 0.15 + iProgress * 0.35, 0.0, 1.0));
    float3 rgb = col * (fil * 0.95 + rim) + mix(col, float3(1.0), 0.55) * core * 0.65;
    float mask = 1.0 - smoothstep(0.93, 1.0, r);
    return mindPremul(rgb * mask * iColorA.a, 0.0);
}
"""
}
