#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec3 vLocalPos;
layout(location = 1) in vec3 vNormalView;
layout(location = 2) in vec3 vPosView;

layout(location = 0) out vec4 fragColor;

float hash13(vec3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

float noise3(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);

    return mix(
        mix(mix(hash13(i + vec3(0.0, 0.0, 0.0)), hash13(i + vec3(1.0, 0.0, 0.0)), f.x),
            mix(hash13(i + vec3(0.0, 1.0, 0.0)), hash13(i + vec3(1.0, 1.0, 0.0)), f.x), f.y),
        mix(mix(hash13(i + vec3(0.0, 0.0, 1.0)), hash13(i + vec3(1.0, 0.0, 1.0)), f.x),
            mix(hash13(i + vec3(0.0, 1.0, 1.0)), hash13(i + vec3(1.0, 1.0, 1.0)), f.x), f.y),
        f.z
    );
}

float fbm4(vec3 p) {
    float s = 0.0;
    float a = 0.52;
    for (int i = 0; i < 4; i++) {
        s += a * noise3(p);
        p = p * 2.12 + vec3(9.7, 5.3, 14.1);
        a *= 0.48;
    }
    return s;
}

vec3 safeNormalize(vec3 v, vec3 fallback) {
    float len = length(v);
    return len > 1e-5 ? (v / len) : fallback;
}

float safePow(float base, float expVal) {
    return pow(max(base, 1e-4), expVal);
}

void main() {
    float uTime = TextureMat[0].x;
    vec3 n = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));

    vec3 p1 = n * 4.8 + vec3(uTime * 0.12, -uTime * 0.07, uTime * 0.09);
    float warp = fbm4(p1);
    float plasma = fbm4(n * 7.5 + vec3(warp * 2.1, -warp * 1.8, uTime * 0.16));

    // Multi-band convective supergranulation + cellular photosphere ridges
    float cellRaw = 1.0 - abs(noise3(n * 18.0 + vec3(warp * 1.8, uTime * 0.19, -warp * 1.4)) * 2.0 - 1.0);
    float superGranules = cellRaw * cellRaw;
    float fineGranules = noise3(n * 34.0 - vec3(uTime * 0.28, -warp * 2.6, uTime * 0.18));
    float flareFilaments = fbm4(n * 14.5 - vec3(uTime * 0.24, warp * 2.6, -uTime * 0.15));

    // Distinct umbra / penumbra magnetic sunspots vs hot white plasma crests
    float umbraMask = smoothstep(0.16, 0.28, plasma);
    float penumbraMask = smoothstep(0.28, 0.50, plasma + (superGranules - 0.5) * 0.12);
    float hotRibbons = smoothstep(0.56, 0.86, flareFilaments + (plasma - 0.5) * 0.36 + (superGranules - 0.5) * 0.22);

    vec3 umbraCol    = vec3(0.20, 0.03, 0.005);
    vec3 penumbraCol = vec3(0.68, 0.16, 0.015);
    vec3 midOrange   = vec3(0.95, 0.45, 0.06);
    vec3 hotGold     = vec3(1.00, 0.80, 0.30);
    vec3 whiteCore   = vec3(1.00, 0.94, 0.72);

    vec3 surface = mix(umbraCol, penumbraCol, umbraMask);
    surface = mix(surface, midOrange, penumbraMask);
    surface = mix(surface, hotGold, smoothstep(0.40, 0.78, plasma * 0.72 + superGranules * 0.18 + fineGranules * 0.10));
    surface = mix(surface, whiteCore, hotRibbons * 0.68);

    vec3 Nv = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
    vec3 Vv = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
    float ndotv = clamp(dot(Nv, Vv), 0.0, 1.0);

    // Physical solar limb darkening + subtle chromospheric spicule rim (calibrated to avoid white blowout)
    float limb = clamp(1.0 - ndotv, 0.0, 1.0);
    float limbDark = mix(0.42, 1.0, safePow(ndotv, 0.58));
    float limbSpicules = smoothstep(0.35, 0.88, flareFilaments * 0.72 + fineGranules * 0.28);
    float chromoRim = safePow(limb, 3.1) * (0.72 + 0.48 * limbSpicules);

    vec3 finalCol = surface * limbDark * 0.88;
    finalCol += mix(vec3(0.96, 0.46, 0.10), vec3(1.00, 0.84, 0.46), limbSpicules) * chromoRim * 0.56;
    finalCol = clamp(finalCol * ColorModulator.rgb, 0.0, 1.02);

    fragColor = vec4(finalCol, ColorModulator.a);
}
