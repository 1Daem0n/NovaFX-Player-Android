package com.novafx.player.gl

/**
 * Multi-pass OpenGL ES 3.0 shader suite:
 *  - Pass 0: Unwraps samplerExternalOES (with SurfaceTexture transform matrix) into clean GL_RGBA8 FBO_SRC.
 *  - Pass 1: Spatial upscaling into FBO_UP (supports supersampling 1.0x..2.0x):
 *      0 = Bilinear copy
 *      1 = Catmull-Rom Bicubic (16-tap unrolled)
 *      2 = Lanczos-2 with anti-ringing neighborhood clamp
 *      3 = AMD FidelityFX Super Resolution 1.0 EASU (12-tap directional edge-adaptive kernel)
 *      4 = AnimeFX line-art enhancer (Sobel luminance edge darkening + crisp interpolation)
 *  - Pass 2: Display / SSAA downsample / RCAS / CAS / A-B split comparison.
 *      0 = None (+ optional RGSS SSAA downsample)
 *      1 = RCAS (Robust Contrast Adaptive Sharpening, FSR 1.0 Pass 2)
 *      2 = CAS (Contrast Adaptive Sharpening)
 *      3 = AnimeFX final edge polish & subtle contrast lift
 */
object GlShaders {

    const val PASS0_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uSTMatrix;
out vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = (uSTMatrix * vec4(aUv, 0.0, 1.0)).xy;
}
"""

    const val PASS0_FRAGMENT = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
in vec2 vUv;
out vec4 fragColor;
uniform samplerExternalOES uExtTex;
void main() {
    fragColor = vec4(texture(uExtTex, vUv).rgb, 1.0);
}
"""

    const val FULLSCREEN_VERTEX = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = aUv;
}
"""

    const val PASS1_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uSrcTex;
uniform vec2 uSrcSize;
uniform int uPass1Mode;
uniform float uSharpness;

float luma(vec3 c) {
    return 0.5 * c.r + c.g + 0.5 * c.b;
}

vec3 sampleClamped(vec2 uv, vec2 minUV, vec2 maxUV) {
    return texture(uSrcTex, clamp(uv, minUV, maxUV)).rgb;
}

vec4 catmullWeights(float t) {
    float t2 = t * t;
    float t3 = t2 * t;
    return vec4(
        -0.5 * t3 + t2 - 0.5 * t,
         1.5 * t3 - 2.5 * t2 + 1.0,
        -1.5 * t3 + 2.0 * t2 + 0.5 * t,
         0.5 * t3 - 0.5 * t2
    );
}

vec3 filterBicubic(vec2 uv) {
    vec2 texel = 1.0 / max(uSrcSize, vec2(1.0));
    vec2 minUV = 0.5 * texel;
    vec2 maxUV = 1.0 - minUV;

    vec2 pos = uv * uSrcSize - 0.5;
    vec2 f = fract(pos);
    vec2 base = (floor(pos) + 0.5) * texel;

    vec4 wx = catmullWeights(f.x);
    vec4 wy = catmullWeights(f.y);

    vec3 r0 = sampleClamped(base + vec2(-1.0, -1.0) * texel, minUV, maxUV) * wx.x
            + sampleClamped(base + vec2( 0.0, -1.0) * texel, minUV, maxUV) * wx.y
            + sampleClamped(base + vec2( 1.0, -1.0) * texel, minUV, maxUV) * wx.z
            + sampleClamped(base + vec2( 2.0, -1.0) * texel, minUV, maxUV) * wx.w;

    vec3 r1 = sampleClamped(base + vec2(-1.0,  0.0) * texel, minUV, maxUV) * wx.x
            + sampleClamped(base + vec2( 0.0,  0.0) * texel, minUV, maxUV) * wx.y
            + sampleClamped(base + vec2( 1.0,  0.0) * texel, minUV, maxUV) * wx.z
            + sampleClamped(base + vec2( 2.0,  0.0) * texel, minUV, maxUV) * wx.w;

    vec3 r2 = sampleClamped(base + vec2(-1.0,  1.0) * texel, minUV, maxUV) * wx.x
            + sampleClamped(base + vec2( 0.0,  1.0) * texel, minUV, maxUV) * wx.y
            + sampleClamped(base + vec2( 1.0,  1.0) * texel, minUV, maxUV) * wx.z
            + sampleClamped(base + vec2( 2.0,  1.0) * texel, minUV, maxUV) * wx.w;

    vec3 r3 = sampleClamped(base + vec2(-1.0,  2.0) * texel, minUV, maxUV) * wx.x
            + sampleClamped(base + vec2( 0.0,  2.0) * texel, minUV, maxUV) * wx.y
            + sampleClamped(base + vec2( 1.0,  2.0) * texel, minUV, maxUV) * wx.z
            + sampleClamped(base + vec2( 2.0,  2.0) * texel, minUV, maxUV) * wx.w;

    return clamp(r0 * wy.x + r1 * wy.y + r2 * wy.z + r3 * wy.w, 0.0, 1.0);
}

float lanczos2Weight(float x) {
    float ax = abs(x);
    if (ax < 1e-4) return 1.0;
    if (ax >= 2.0) return 0.0;
    float pix = 3.14159265 * ax;
    return (sin(pix) / pix) * (sin(0.5 * pix) / (0.5 * pix));
}

vec4 lanczos2Weights(float f) {
    vec4 w = vec4(
        lanczos2Weight(f + 1.0),
        lanczos2Weight(f),
        lanczos2Weight(1.0 - f),
        lanczos2Weight(2.0 - f)
    );
    float s = w.x + w.y + w.z + w.w;
    return w / max(s, 1e-5);
}

vec3 filterLanczos2AR(vec2 uv) {
    vec2 texel = 1.0 / max(uSrcSize, vec2(1.0));
    vec2 minUV = 0.5 * texel;
    vec2 maxUV = 1.0 - minUV;

    vec2 pos = uv * uSrcSize - 0.5;
    vec2 f = fract(pos);
    vec2 base = (floor(pos) + 0.5) * texel;

    vec4 wx = lanczos2Weights(f.x);
    vec4 wy = lanczos2Weights(f.y);

    vec3 c11 = sampleClamped(base + vec2(0.0, 0.0) * texel, minUV, maxUV);
    vec3 c21 = sampleClamped(base + vec2(1.0, 0.0) * texel, minUV, maxUV);
    vec3 c12 = sampleClamped(base + vec2(0.0, 1.0) * texel, minUV, maxUV);
    vec3 c22 = sampleClamped(base + vec2(1.0, 1.0) * texel, minUV, maxUV);

    vec3 r0 = sampleClamped(base + vec2(-1.0, -1.0) * texel, minUV, maxUV) * wx.x
            + sampleClamped(base + vec2( 0.0, -1.0) * texel, minUV, maxUV) * wx.y
            + sampleClamped(base + vec2( 1.0, -1.0) * texel, minUV, maxUV) * wx.z
            + sampleClamped(base + vec2( 2.0, -1.0) * texel, minUV, maxUV) * wx.w;

    vec3 r1 = sampleClamped(base + vec2(-1.0,  0.0) * texel, minUV, maxUV) * wx.x
            + c11 * wx.y
            + c21 * wx.z
            + sampleClamped(base + vec2( 2.0,  0.0) * texel, minUV, maxUV) * wx.w;

    vec3 r2 = sampleClamped(base + vec2(-1.0,  1.0) * texel, minUV, maxUV) * wx.x
            + c12 * wx.y
            + c22 * wx.z
            + sampleClamped(base + vec2( 2.0,  1.0) * texel, minUV, maxUV) * wx.w;

    vec3 r3 = sampleClamped(base + vec2(-1.0,  2.0) * texel, minUV, maxUV) * wx.x
            + sampleClamped(base + vec2( 0.0,  2.0) * texel, minUV, maxUV) * wx.y
            + sampleClamped(base + vec2( 1.0,  2.0) * texel, minUV, maxUV) * wx.z
            + sampleClamped(base + vec2( 2.0,  2.0) * texel, minUV, maxUV) * wx.w;

    vec3 col = r0 * wy.x + r1 * wy.y + r2 * wy.z + r3 * wy.w;
    vec3 min4 = min(min(c11, c21), min(c12, c22));
    vec3 max4 = max(max(c11, c21), max(c12, c22));
    // Soft anti-ringing blend toward central 2x2 bounds
    vec3 clamped = clamp(col, min4, max4);
    return clamp(mix(col, clamped, 0.85), 0.0, 1.0);
}

void easuDirSet(
    inout vec2 dir, inout float len,
    float w,
    float lA, float lB, float lC, float lD, float lE
) {
    float dc = max(abs(lD - lC), abs(lB - lC));
    float dirX = lD - lB;
    dir.x += dirX * w;
    float lenX = clamp(abs(dirX) / max(dc, 1e-5), 0.0, 1.0);
    len += (lenX * lenX) * w;

    float ec = max(abs(lE - lC), abs(lA - lC));
    float dirY = lE - lA;
    dir.y += dirY * w;
    float lenY = clamp(abs(dirY) / max(ec, 1e-5), 0.0, 1.0);
    len += (lenY * lenY) * w;
}

void easuTap(
    inout vec3 aC, inout float aW,
    vec2 off, vec2 dir, vec2 len2, float lob, float clp,
    vec3 c
) {
    vec2 v = vec2(
        off.x * dir.x + off.y * dir.y,
        off.x * (-dir.y) + off.y * dir.x
    );
    v *= len2;
    float d2 = min(dot(v, v), clp);
    float wB = 0.4 * d2 - 1.0;
    float wA = lob * d2 - 1.0;
    wB = 1.5625 * (wB * wB) - 0.5625;
    wA = wA * wA;
    float w = wB * wA;
    aC += c * w;
    aW += w;
}

vec3 filterFSR1_EASU(vec2 uv) {
    vec2 texel = 1.0 / max(uSrcSize, vec2(1.0));
    vec2 minUV = 0.5 * texel;
    vec2 maxUV = 1.0 - minUV;

    vec2 pp = uv * uSrcSize - 0.5;
    vec2 fp = floor(pp);
    vec2 f = pp - fp;
    vec2 p0 = (fp + 0.5) * texel;

    // 12-tap FSR 1.0 diamond footprint
    vec3 cB = sampleClamped(p0 + vec2( 0.0, -1.0) * texel, minUV, maxUV);
    vec3 cC = sampleClamped(p0 + vec2( 1.0, -1.0) * texel, minUV, maxUV);
    vec3 cE = sampleClamped(p0 + vec2(-1.0,  0.0) * texel, minUV, maxUV);
    vec3 cF = sampleClamped(p0 + vec2( 0.0,  0.0) * texel, minUV, maxUV);
    vec3 cG = sampleClamped(p0 + vec2( 1.0,  0.0) * texel, minUV, maxUV);
    vec3 cH = sampleClamped(p0 + vec2( 2.0,  0.0) * texel, minUV, maxUV);
    vec3 cI = sampleClamped(p0 + vec2(-1.0,  1.0) * texel, minUV, maxUV);
    vec3 cJ = sampleClamped(p0 + vec2( 0.0,  1.0) * texel, minUV, maxUV);
    vec3 cK = sampleClamped(p0 + vec2( 1.0,  1.0) * texel, minUV, maxUV);
    vec3 cL = sampleClamped(p0 + vec2( 2.0,  1.0) * texel, minUV, maxUV);
    vec3 cN = sampleClamped(p0 + vec2( 0.0,  2.0) * texel, minUV, maxUV);
    vec3 cO = sampleClamped(p0 + vec2( 1.0,  2.0) * texel, minUV, maxUV);

    float lB = luma(cB), lC = luma(cC);
    float lE = luma(cE), lF = luma(cF), lG = luma(cG), lH = luma(cH);
    float lI = luma(cI), lJ = luma(cJ), lK = luma(cK), lL = luma(cL);
    float lN = luma(cN), lO = luma(cO);

    vec2 dir = vec2(0.0);
    float len = 0.0;
    easuDirSet(dir, len, (1.0 - f.x) * (1.0 - f.y), lB, lE, lF, lG, lJ);
    easuDirSet(dir, len,        f.x  * (1.0 - f.y), lC, lF, lG, lH, lK);
    easuDirSet(dir, len, (1.0 - f.x) *        f.y , lF, lI, lJ, lK, lN);
    easuDirSet(dir, len,        f.x  *        f.y , lG, lJ, lK, lL, lO);

    float dir2 = dot(dir, dir);
    if (dir2 < 1e-6) {
        dir = vec2(1.0, 0.0);
    } else {
        dir *= inversesqrt(dir2);
    }

    len = clamp(len * 0.5, 0.0, 1.0);
    len = len * len;

    float maxAxis = max(abs(dir.x), abs(dir.y));
    float stretch = 1.0 / max(maxAxis, 1e-4);
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    // Keep lob strictly in [0.25, 0.5] so clp = 1/lob stays in [2.0, 4.0] (single negative lobe)
    float lob = mix(0.5, 0.25, len);
    float clp = 1.0 / lob;

    vec3 aC = vec3(0.0);
    float aW = 0.0;
    easuTap(aC, aW, vec2( 0.0, -1.0) - f, dir, len2, lob, clp, cB);
    easuTap(aC, aW, vec2( 1.0, -1.0) - f, dir, len2, lob, clp, cC);
    easuTap(aC, aW, vec2(-1.0,  0.0) - f, dir, len2, lob, clp, cE);
    easuTap(aC, aW, vec2( 0.0,  0.0) - f, dir, len2, lob, clp, cF);
    easuTap(aC, aW, vec2( 1.0,  0.0) - f, dir, len2, lob, clp, cG);
    easuTap(aC, aW, vec2( 2.0,  0.0) - f, dir, len2, lob, clp, cH);
    easuTap(aC, aW, vec2(-1.0,  1.0) - f, dir, len2, lob, clp, cI);
    easuTap(aC, aW, vec2( 0.0,  1.0) - f, dir, len2, lob, clp, cJ);
    easuTap(aC, aW, vec2( 1.0,  1.0) - f, dir, len2, lob, clp, cK);
    easuTap(aC, aW, vec2( 2.0,  1.0) - f, dir, len2, lob, clp, cL);
    easuTap(aC, aW, vec2( 0.0,  2.0) - f, dir, len2, lob, clp, cN);
    easuTap(aC, aW, vec2( 1.0,  2.0) - f, dir, len2, lob, clp, cO);

    vec3 min4 = min(min(cF, cG), min(cJ, cK));
    vec3 max4 = max(max(cF, cG), max(cJ, cK));
    return clamp(aC / max(aW, 1e-5), min4, max4);
}

vec3 filterAnimeFX(vec2 uv) {
    vec2 t = 1.0 / max(uSrcSize, vec2(1.0));
    vec2 minUV = 0.5 * t;
    vec2 maxUV = 1.0 - minUV;

    vec3 base = filterLanczos2AR(uv);

    // Sobel edge gradient on luminance
    float tl = luma(sampleClamped(uv + vec2(-t.x, -t.y), minUV, maxUV));
    float tc = luma(sampleClamped(uv + vec2( 0.0, -t.y), minUV, maxUV));
    float tr = luma(sampleClamped(uv + vec2( t.x, -t.y), minUV, maxUV));
    float ml = luma(sampleClamped(uv + vec2(-t.x,  0.0), minUV, maxUV));
    float mr = luma(sampleClamped(uv + vec2( t.x,  0.0), minUV, maxUV));
    float bl = luma(sampleClamped(uv + vec2(-t.x,  t.y), minUV, maxUV));
    float bc = luma(sampleClamped(uv + vec2( 0.0,  t.y), minUV, maxUV));
    float br = luma(sampleClamped(uv + vec2( t.x,  t.y), minUV, maxUV));

    float gx = -tl - 2.0 * ml - bl + tr + 2.0 * mr + br;
    float gy = -tl - 2.0 * tc - tr + bl + 2.0 * bc + br;
    float edge = clamp(sqrt(gx * gx + gy * gy) * 0.75, 0.0, 1.0);

    // Subtle thin-line darkening characteristic of Anime4K Restore/DarkenLines
    float darken = 1.0 - smoothstep(0.18, 0.65, edge) * mix(0.06, 0.22, clamp(uSharpness, 0.0, 1.0));
    return clamp(base * darken, 0.0, 1.0);
}

void main() {
    vec3 color;
    if (uPass1Mode == 1) {
        color = filterBicubic(vUv);
    } else if (uPass1Mode == 2) {
        color = filterLanczos2AR(vUv);
    } else if (uPass1Mode == 3) {
        color = filterFSR1_EASU(vUv);
    } else if (uPass1Mode == 4) {
        color = filterAnimeFX(vUv);
    } else {
        color = texture(uSrcTex, vUv).rgb;
    }
    fragColor = vec4(color, 1.0);
}
"""

    const val PASS2_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uSrcTex;
uniform sampler2D uUpscaleTex;
uniform vec2 uUpTexSize;
uniform vec2 uViewSize;
uniform int uHasUpscalePass;
uniform int uPass2Mode;
uniform float uSharpness;
uniform float uSsFactor;
uniform int uSplitEnabled;
uniform float uSplitPos;

float luma(vec3 c) {
    return 0.5 * c.r + c.g + 0.5 * c.b;
}

vec3 sampleUp(vec2 uv) {
    vec2 t = 1.0 / max(uUpTexSize, vec2(1.0));
    vec2 minUV = 0.5 * t;
    vec2 maxUV = 1.0 - minUV;

    if (uSsFactor > 1.05) {
        // 4-tap Rotated-Grid Supersampling (RGSS) downsample
        float spread = clamp(uSsFactor * 0.35, 0.35, 0.9);
        vec2 o1 = vec2( 0.125,  0.375) * spread * t;
        vec2 o2 = vec2( 0.375, -0.125) * spread * t;
        vec2 o3 = vec2(-0.125, -0.375) * spread * t;
        vec2 o4 = vec2(-0.375,  0.125) * spread * t;
        return 0.25 * (
            texture(uUpscaleTex, clamp(uv + o1, minUV, maxUV)).rgb +
            texture(uUpscaleTex, clamp(uv + o2, minUV, maxUV)).rgb +
            texture(uUpscaleTex, clamp(uv + o3, minUV, maxUV)).rgb +
            texture(uUpscaleTex, clamp(uv + o4, minUV, maxUV)).rgb
        );
    }
    return texture(uUpscaleTex, clamp(uv, minUV, maxUV)).rgb;
}

vec3 applyRCAS(vec2 uv, vec3 c) {
    vec2 t = 1.0 / max(uUpTexSize, vec2(1.0));
    vec2 minUV = 0.5 * t;
    vec2 maxUV = 1.0 - minUV;

    vec3 n = texture(uUpscaleTex, clamp(uv + vec2(0.0, -t.y), minUV, maxUV)).rgb;
    vec3 s = texture(uUpscaleTex, clamp(uv + vec2(0.0,  t.y), minUV, maxUV)).rgb;
    vec3 w = texture(uUpscaleTex, clamp(uv + vec2(-t.x, 0.0), minUV, maxUV)).rgb;
    vec3 e = texture(uUpscaleTex, clamp(uv + vec2( t.x, 0.0), minUV, maxUV)).rgb;

    float bL = luma(n);
    float dL = luma(w);
    float eL = luma(c);
    float fL = luma(e);
    float hL = luma(s);

    float maxL = max(max(max(bL, dL), max(eL, fL)), hL);
    float minL = min(min(min(bL, dL), min(eL, fL)), hL);
    float nz = 0.25 * (bL + dL + fL + hL) - eL;
    nz = clamp(abs(nz) / max(maxL - minL, 1e-5), 0.0, 1.0);
    nz = 1.0 - 0.5 * nz;

    vec3 mn4 = min(min(n, w), min(e, s));
    vec3 mx4 = max(max(n, w), max(e, s));

    vec3 limLo = -mn4 / max(4.0 * mx4, vec3(1e-5));
    vec3 limHi = -(vec3(1.0) - mx4) / max(4.0 * (vec3(1.0) - mn4), vec3(1e-5));
    vec3 lobeVec = max(limLo, limHi);
    float lobeR = max(max(lobeVec.r, lobeVec.g), lobeVec.b);
    float sharpLimit = mix(-0.04, -0.1875, clamp(uSharpness, 0.0, 1.0));
    float lobe = max(sharpLimit, min(lobeR, 0.0)) * nz;

    return clamp((c + lobe * (n + s + w + e)) / max(1.0 + 4.0 * lobe, 1e-5), 0.0, 1.0);
}

vec3 applyCAS(vec2 uv, vec3 c) {
    vec2 t = 1.0 / max(uUpTexSize, vec2(1.0));
    vec2 minUV = 0.5 * t;
    vec2 maxUV = 1.0 - minUV;

    vec3 n = texture(uUpscaleTex, clamp(uv + vec2(0.0, -t.y), minUV, maxUV)).rgb;
    vec3 s = texture(uUpscaleTex, clamp(uv + vec2(0.0,  t.y), minUV, maxUV)).rgb;
    vec3 w = texture(uUpscaleTex, clamp(uv + vec2(-t.x, 0.0), minUV, maxUV)).rgb;
    vec3 e = texture(uUpscaleTex, clamp(uv + vec2( t.x, 0.0), minUV, maxUV)).rgb;

    vec3 minC = min(min(min(n, s), min(w, e)), c);
    vec3 maxC = max(max(max(n, s), max(w, e)), c);
    vec3 amp = sqrt(clamp(min(minC, 1.0 - maxC) / max(maxC, vec3(1e-4)), 0.0, 1.0));
    float peak = -1.0 / mix(16.0, 5.5, clamp(uSharpness, 0.0, 1.0));
    vec3 weight = amp * peak;

    return clamp((c + (n + s + w + e) * weight) / max(vec3(1.0) + 4.0 * weight, vec3(1e-4)), 0.0, 1.0);
}

vec3 applyAnimePolish(vec2 uv, vec3 c) {
    vec3 sharp = applyCAS(uv, c);
    // Subtle vibrance lift typical for anime playback
    float l = dot(sharp, vec3(0.2126, 0.7152, 0.0722));
    float sat = mix(1.0, 1.12, clamp(uSharpness, 0.0, 1.0));
    return clamp(mix(vec3(l), sharp, sat), 0.0, 1.0);
}

void main() {
    if (uSplitEnabled == 1) {
        float distPx = abs(vUv.x - uSplitPos) * max(uViewSize.x, 1.0);
        if (distPx < 1.75) {
            fragColor = vec4(1.0, 0.55, 0.10, 1.0);
            return;
        }
        if (vUv.x < uSplitPos) {
            fragColor = vec4(texture(uSrcTex, vUv).rgb, 1.0);
            return;
        }
    }

    if (uHasUpscalePass == 0) {
        fragColor = vec4(texture(uSrcTex, vUv).rgb, 1.0);
        return;
    }

    vec3 color = sampleUp(vUv);
    if (uPass2Mode == 1) {
        color = applyRCAS(vUv, color);
    } else if (uPass2Mode == 2) {
        color = applyCAS(vUv, color);
    } else if (uPass2Mode == 3) {
        color = applyAnimePolish(vUv, color);
    }
    fragColor = vec4(color, 1.0);
}
"""
}
