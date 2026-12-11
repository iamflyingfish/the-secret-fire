#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec3 vLocalPos;
layout(location = 1) in vec3 vNormalView;
layout(location = 2) in vec3 vPosView;
layout(location = 3) in vec2 vFaceUv;
layout(location = 4) in float vCraterHeat;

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
        p = p * 2.13 + vec3(7.3, 13.7, 5.1);
        a *= 0.48;
    }
    return s;
}

float ridgedFbm3(vec3 p) {
    float sum = 0.0;
    float amp = 0.55;
    for (int i = 0; i < 3; i++) {
        float n = 1.0 - abs(noise3(p) * 2.0 - 1.0);
        sum += amp * n * n;
        p = p * 2.21 + vec3(11.1, 4.7, 17.3);
        amp *= 0.48;
    }
    return sum;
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
    float uShrink = clamp(TextureMat[0].y, 0.0, 1.0);
    float uHeatGlow = clamp(TextureMat[0].z, 0.0, 1.5);
    float uAtmoIgnite = clamp(TextureMat[0].w, 0.0, 1.0);

    vec3 Vv = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
    vec3 Nv = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
    float ndotv = clamp(dot(Nv, Vv), 0.0, 1.0);

    vec3 p = vLocalPos;
    float craterHeat = clamp(vCraterHeat, 0.0, 1.0);

    // Continuous 3D multi-scale iron-silicate basalt, vesicular pits, and obsidian cleavage ridges
    float warp = fbm4(p * 2.4);
    float rockMacro = fbm4(p * 3.1 + vec3(warp * 1.1));
    float rockMicro = noise3(p * 14.0 + vec3(rockMacro * 1.6));
    float pits = ridgedFbm3(p * 6.8 + vec3(2.7, -1.3, 4.9));
    float metallicFlecks = smoothstep(0.68, 0.90, noise3(p * 22.0 + vec3(5.1, 8.3, 2.9)));

    // Razor-sharp tectonic molten magma fissures cutting through dark obsidian crust
    float faultA = abs(fbm4(p * 2.7 + vec3(warp * 0.75, uTime * 0.012, 0.0)) - 0.49);
    float faultB = abs(fbm4(p * 5.8 + vec3(rockMacro * 0.5, -uTime * 0.015, uTime * 0.010)) - 0.485);
    float crackMain = 1.0 - smoothstep(0.004, 0.024 + 0.020 * uShrink, faultA);
    float crackHair = 1.0 - smoothstep(0.002, 0.014 + 0.012 * uShrink, faultB);
    float troughGlow = smoothstep(0.58, 0.97, craterHeat) * (0.45 + 0.55 * pits);

    // Directional key lighting + cool cosmic rim light + metallic iron-nickel specular glints
    vec3 keySunDir = safeNormalize(vec3(-0.38, 0.80, 0.46), vec3(0.0, 1.0, 0.0));
    float diff = clamp(dot(Nv, keySunDir), 0.0, 1.0);
    float skyFill = clamp(Nv.y * 0.5 + 0.5, 0.0, 1.0);
    vec3 halfVec = safeNormalize(keySunDir + Vv, Nv);
    float ironSpec = safePow(clamp(dot(Nv, halfVec), 0.0, 1.0), 42.0) * (1.0 - craterHeat * 0.65) * (0.18 + 0.34 * metallicFlecks);

    // Rich dark volcanic obsidian, slate basalt & gunmetal iron-nickel ridges (sharp light/dark contrast)
    vec3 colCharred   = vec3(0.028, 0.026, 0.036); // deep obsidian fusion crust
    vec3 colSilicate  = vec3(0.095, 0.088, 0.105); // dark basaltic stone
    vec3 colIronRidge = vec3(0.220, 0.215, 0.245); // cool nickel-iron ridge sheen

    float surfaceMix = clamp(rockMacro * 0.56 + pits * 0.28 + rockMicro * 0.16, 0.0, 1.0);
    vec3 rockCol = mix(colCharred, colSilicate, smoothstep(0.24, 0.66, surfaceMix));
    rockCol = mix(rockCol, colIronRidge, smoothstep(0.60, 0.94, surfaceMix + metallicFlecks * 0.24) * 0.90);
    rockCol *= mix(0.55, 1.15, 1.0 - craterHeat * 0.48);

    // Windward atmospheric ablation heating vs leeward dark crust (ModelOffset = view-space travel dir)
    vec3 travelView = length(ModelOffset) > 0.001 ? normalize(ModelOffset) : vec3(0.0, -1.0, 0.0);
    float noseDot = clamp(dot(Nv, travelView), -1.0, 1.0);
    float igniteActive = clamp(mix(0.24, 1.0, uAtmoIgnite), 0.0, 1.0);
    float leewardSoot = (1.0 - smoothstep(-0.65, 0.25, noseDot)) * igniteActive * 0.35;
    rockCol = rockCol * (0.28 + 0.88 * diff + 0.14 * skyFill) * (1.0 - leewardSoot)
            + vec3(0.52, 0.50, 0.58) * ironSpec;

    float noseHeat = safePow(smoothstep(0.18, 0.96, noseDot), 2.15) * igniteActive * (1.0 - 0.55 * uShrink);
    float ablationStreak = noseHeat * smoothstep(0.32, 0.88, pits * 0.58 + rockMicro * 0.42);

    // Incandescent magma veins & white-hot cosmic compression glow
    vec3 magmaDark   = vec3(0.520, 0.065, 0.012);
    vec3 magmaRed    = vec3(0.950, 0.220, 0.025);
    vec3 magmaOrange = vec3(1.000, 0.620, 0.100);
    vec3 magmaGold   = vec3(1.000, 0.960, 0.720);

    float fissurePulse = 0.88 + 0.12 * sin(uTime * 5.2 + rockMacro * 6.28318);
    float fissureIntensity = clamp(((crackMain * 1.18 + crackHair * 0.78 + troughGlow * 0.92 + ablationStreak * 0.68) * igniteActive + uHeatGlow * 0.36) * fissurePulse, 0.0, 1.32);

    vec3 lavaCol = mix(magmaDark, magmaRed, clamp(fissureIntensity * 1.15, 0.0, 1.0));
    lavaCol = mix(lavaCol, magmaOrange, clamp(smoothstep(0.28, 0.82, fissureIntensity), 0.0, 1.0));
    lavaCol = mix(lavaCol, magmaGold, clamp(smoothstep(0.62, 1.10, fissureIntensity) + uShrink * 0.50, 0.0, 1.0));

    float rim = safePow(1.0 - ndotv, 2.75);
    vec3 entryRim = vec3(1.00, 0.46, 0.10) * rim * igniteActive * (0.20 + 0.68 * noseHeat);
    vec3 spaceBacklight = vec3(0.46, 0.56, 0.78) * (0.35 + 0.65 * rim) * (1.0 - uAtmoIgnite) * 0.72;
    vec3 noseScorch = mix(magmaRed, magmaGold, noseHeat * 0.80) * noseHeat * (0.48 + 0.38 * pits);
    vec3 shrinkEdge = magmaGold * safePow(1.0 - ndotv, 2.45) * uShrink * 0.62;

    vec3 surf = mix(rockCol, lavaCol * (1.04 + 0.28 * uShrink + 0.22 * uHeatGlow), clamp(fissureIntensity * 0.92, 0.0, 1.0));
    float rockAlpha = clamp(ColorModulator.a, 0.0, 1.0);
    vec3 hazeCore = mix(vec3(0.84, 0.90, 1.00), vec3(1.00, 0.72, 0.34), uAtmoIgnite);
    vec3 emergedSurf = mix(hazeCore, surf + noseScorch + entryRim + spaceBacklight + shrinkEdge, smoothstep(0.18, 0.88, rockAlpha));
    vec3 finalCol = clamp(emergedSurf * ColorModulator.rgb, 0.0, 1.0);
    if (rockAlpha < 0.008) {
        discard;
    }
    fragColor = vec4(finalCol, rockAlpha);
}
