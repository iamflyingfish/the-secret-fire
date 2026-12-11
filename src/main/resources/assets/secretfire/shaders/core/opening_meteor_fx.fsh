#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;
layout(location = 2) in vec3 vLocalPos;
layout(location = 3) in vec3 vNormalView;
layout(location = 4) in vec3 vPosView;

layout(location = 0) out vec4 fragColor;

const float TWO_PI = 6.28318530718;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm2(vec2 p) {
    float s = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * noise2(p);
        p = p * 2.13 + vec2(11.3, 5.9);
        a *= 0.48;
    }
    return s;
}

float fbmSmoke(vec2 p) {
    float s = 0.52 * noise2(p);
    p = p * 2.17 + vec2(11.3, 5.9);
    s += 0.28 * noise2(p);
    p = p * 2.11 + vec2(7.1, 13.7);
    s += 0.14 * noise2(p);
    return s;
}

float safeAtan2(float y, float x) {
    return atan(y, abs(x) < 1e-5 ? (x < 0.0 ? -1e-5 : 1e-5) : x);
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
    float uMode = TextureMat[0].y;
    float uParamA = TextureMat[0].z;
    float uParamB = TextureMat[0].w;
    vec4 modCol = ColorModulator * vVertexColor;

    // Mode 0: Parabolic Hypersonic Bow-Shock Plasma Veil (tight stagnation cap + trailing plasma wisps)
    // vTexCoord.x = [0..1] azimuth around wake axis, vTexCoord.y = [0..1] from nose tip (0) to trailing rim (1)
    if (uMode < 0.5) {
        float v = clamp(vTexCoord.y, 0.0, 1.0);
        float ang = vTexCoord.x * TWO_PI;
        vec2 circlePos = vec2(cos(ang), sin(ang));

        float turb1 = fbm2(circlePos * 2.8 + vec2(sin(v * 5.2 - uTime * 5.2), v * 4.4 - uTime * 6.8));
        float turb2 = fbm2(circlePos * 5.4 - vec2(cos(v * 8.5 + uTime * 3.9), uTime * 8.2 - v * 6.5));
        float filaments = smoothstep(0.32, 0.88, turb1 * 0.62 + turb2 * 0.38);

        float noseCap = exp(-v * 5.4) * 0.96;
        float arcPlasma = safePow(clamp(0.24 + 0.72 * turb1 + 0.32 * turb2, 0.0, 1.0), 1.45);
        float crescentMask = smoothstep(0.0, 0.07, v) * (1.0 - smoothstep(0.38 + 0.24 * filaments, 0.97, v));

        vec3 nView = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
        vec3 vDir = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
        float ndv = clamp(abs(dot(nView, vDir)), 0.0, 1.0);
        float edgeLimb = safePow(1.0 - ndv, 0.90);
        float centerWindow = mix(0.18, 1.0, edgeLimb);

        float lum = (noseCap * 0.86 + arcPlasma * crescentMask * 0.84) * crescentMask * centerWindow;

        vec3 emberDeep   = vec3(0.84, 0.20, 0.03);
        vec3 fieryAmber  = vec3(1.00, 0.58, 0.12);
        vec3 plasmaWhite = vec3(1.00, 0.96, 0.80);
        vec3 col = mix(emberDeep, fieryAmber, clamp((1.0 - v) * 1.25 + turb1 * 0.35, 0.0, 1.0));
        col = mix(col, plasmaWhite, clamp(noseCap * 0.70 + uParamA * 0.45, 0.0, 1.0)) * modCol.rgb;

        float alpha = clamp(lum * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 1: Distant Pinpoint Star Gleam (uParamB < -0.5), Legacy Vortex (-0.5 <= uParamB < 0.5),
    // Ground Light Pillar (0.5 <= uParamB < 1.5), or Erupting Cosmic Touch Beam (uParamB >= 1.5)
    if (uMode < 1.5) {
        if (uParamB < -0.5) {
            vec2 centered = (vTexCoord - 0.5) * 2.0;
            float r = length(centered);
            if (r > 1.0) {
                discard;
            }
            float ang = safeAtan2(centered.y, centered.x);
            float pinpoint = exp(-r * r * 28.0);
            float halo = exp(-r * r * 7.5) * 0.28;
            float starCross = safePow(abs(cos(ang * 2.0 + uTime * 0.25)), 14.0) * exp(-r * 4.2) * 0.45;
            float edgeFade = 1.0 - smoothstep(0.55, 1.0, r);
            float lum = (pinpoint + halo + starCross) * edgeFade;
            vec3 col = mix(vec3(0.84, 0.88, 1.00), vec3(1.00, 0.98, 0.90), pinpoint) * modCol.rgb;
            float alpha = clamp(lum * modCol.a, 0.0, 1.0);
            if (alpha < 0.004) {
                discard;
            }
            fragColor = vec4(col * alpha, alpha);
            return;
        }

        if (uParamB >= 0.5) {
            // Diffused Atmospheric Ionization & Rising Thermal Column (no razor laser pole)
            float x = abs(vTexCoord.x - 0.5) * 2.0;
            float v = clamp(vTexCoord.y, 0.0, 1.0);
            float heatWave = fbm2(vec2(vTexCoord.x * 4.5, v * 5.8 - uTime * 4.2));
            float xWarped = clamp(x + (heatWave - 0.5) * 0.14 * smoothstep(0.05, 0.65, v), 0.0, 1.0);
            float core = exp(-xWarped * xWarped * 8.5) * 0.56;
            float halo = exp(-xWarped * xWarped * 2.4) * 0.62;
            float wisp = 0.58 + 0.42 * heatWave;
            float vertFade = smoothstep(0.0, 0.06, v) * (1.0 - smoothstep(0.18, 0.96, v));
            float lum = (core + halo) * wisp * vertFade;
            vec3 col = mix(vec3(1.00, 0.66, 0.18), vec3(1.00, 0.97, 0.86), clamp(core * 1.15, 0.0, 1.0)) * modCol.rgb;
            float alpha = clamp(lum * modCol.a, 0.0, 1.0);
            if (alpha < 0.004) {
                discard;
            }
            fragColor = vec4(col * alpha, alpha);
            return;
        }

        // Radial Thermal Scorch / Contact Flash Core
        vec2 centered = (vTexCoord - 0.5) * 2.0;
        float r = length(centered);
        if (r > 1.0) {
            discard;
        }
        float ang = safeAtan2(centered.y, centered.x);
        float twist = ang + (3.6 - 2.2 * uParamA) * (1.0 - r) - uTime * 1.1;
        float swirl = fbm2(vec2(cos(twist), sin(twist)) * 2.8 + vec2(r * 3.6 - uTime * 0.85, r * 1.8));
        float rimFade = 1.0 - smoothstep(0.24, 0.97, r + (swirl - 0.5) * 0.24);
        float coreHot = exp(-r * r * mix(6.5, 4.2, uParamA));
        float tearDelta = (r - 0.38) * 5.2;
        float ringTear = exp(-(tearDelta * tearDelta)) * (0.45 + 0.55 * swirl);
        float rays = safePow(abs(cos(ang * 4.0 + uTime * 0.65)), 8.0) * exp(-r * 2.4) * smoothstep(0.5, 1.0, uParamA) * 0.55;
        float lum = (coreHot + ringTear * (1.0 - uParamA * 0.45) + rays) * rimFade;

        vec3 breachOuter = mix(vec3(0.68, 0.09, 0.05), vec3(1.00, 0.72, 0.22), uParamA);
        vec3 breachCore  = vec3(1.00, 0.98, 0.88);
        vec3 col = mix(breachOuter, breachCore, clamp(coreHot * 1.1 + uParamA * 0.42, 0.0, 1.0)) * modCol.rgb;
        float alpha = clamp(lum * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 2: Directional Turbulent Supersonic Shockwave Compression Shell (Zero Smooth Bubble)
    // uParamA = expansionProgress (0..1), uParamB = coolingTint (0 = hot plasma -> 1 = cool Mach vapor rim)
    if (uMode < 2.5) {
        vec3 Nv = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
        vec3 Vv = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
        float ndotv = clamp(abs(dot(Nv, Vv)), 0.0, 1.0);
        float sharpRim = smoothstep(0.18, 0.98, safePow(1.0 - ndotv, 2.35));

        vec3 n = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float lon = safeAtan2(n.z, n.x);
        float turb = fbm2(vec2(lon * 3.8 + uTime * 0.35, n.y * 5.4 - uTime * 3.2));
        float streaks = fbm2(vec2(lon * 9.6 + turb * 1.6, n.y * 12.2 - uTime * 5.6));
        float shockFilaments = smoothstep(0.26, 0.88, turb * 0.55 + streaks * 0.45);

        vec3 focusDir = length(ModelOffset) > 0.001 ? normalize(ModelOffset) : vec3(0.0, 1.0, 0.0);
        float dirDot = dot(n, focusDir);
        float forwardShell = smoothstep(-0.42, 0.32, dirDot);
        float bowFocus = safePow(clamp(dirDot, 0.0, 1.0), 1.65);

        float coolMix = clamp(uParamB, 0.0, 1.0);
        float shellGlow = (sharpRim * (0.28 + 0.82 * shockFilaments) + bowFocus * streaks * 0.24) * forwardShell;
        vec3 plasmaTint = mix(vec3(1.00, 0.54, 0.14), vec3(1.00, 0.96, 0.84), clamp(sharpRim * 0.65 + bowFocus * 0.55, 0.0, 1.0));
        vec3 vaporRim = mix(vec3(0.82, 0.90, 1.00), vec3(1.00, 0.98, 0.94), clamp(shockFilaments * 0.85, 0.0, 1.0));
        vec3 col = mix(plasmaTint, vaporRim, coolMix * 0.72) * modCol.rgb;

        float alpha = clamp(shellGlow * modCol.a, 0.0, 0.54);
        if (alpha < 0.004) {
            discard;
        }
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 3: Turbulent Supersonic Mach Blast Ring & Ground Shockwave Ring
    if (uMode < 3.5) {
        float r = clamp(vTexCoord.y, 0.0, 1.0);
        float ang = vTexCoord.x * TWO_PI;
        float ringNoise = fbm2(vec2(cos(ang) * 2.8, sin(ang) * 2.8 + uTime * 0.65));

        float rWarp = r + (ringNoise - 0.5) * 0.12;
        float mainDelta = (rWarp - 0.52) * 8.2;
        float echoDelta = (rWarp - 0.80) * 14.5;
        float mainBlade = exp(-(mainDelta * mainDelta));
        float echoBlade = exp(-(echoDelta * echoDelta)) * 0.52;
        float azimuthPulse = 0.45 + 0.55 * fbm2(vec2(cos(ang) * 5.2 + uTime * 1.4, sin(ang) * 5.2 - uTime * 1.1));
        float edgeMask = smoothstep(0.02, 0.18, r) * (1.0 - smoothstep(0.84, 1.0, r));

        float lum = (mainBlade + echoBlade) * azimuthPulse * edgeMask;
        vec3 col = mix(vec3(1.00, 0.68, 0.18), vec3(1.00, 0.99, 0.92), clamp(mainBlade * 0.88, 0.0, 1.0)) * modCol.rgb;
        float alpha = clamp(lum * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 4: Turbulent Fiery-Plasma Ablation Ribbons & Curved Flame-Wind Strands (strictly edge-clamped)
    if (uMode < 4.5) {
        float latFade = smoothstep(0.0, 0.26, vTexCoord.x) * (1.0 - smoothstep(0.74, 1.0, vTexCoord.x));
        float xDist = abs(vTexCoord.x - 0.5) * 2.0;
        float vAlong = clamp(vTexCoord.y, 0.0, 1.0);
        float vGlobal = (uParamB > uParamA + 0.001) ? mix(uParamA, uParamB, vAlong) : vAlong;
        float lonFade = smoothstep(0.0, 0.12, vGlobal) * (1.0 - smoothstep(0.72, 1.0, vGlobal));
        float edgeDamp = latFade * lonFade;

        float turb = fbm2(vec2(vTexCoord.x * 4.5, vGlobal * 6.5 - uTime * 6.2));
        float warpDist = clamp(xDist + (turb - 0.5) * 0.28 * edgeDamp, 0.0, 1.0);
        float ribbon = exp(-warpDist * warpDist * 8.5);
        float coreEdge = exp(-warpDist * warpDist * 24.0);
        float surge = 0.72 + 0.28 * sin(vGlobal * 22.0 - uTime * 11.5);
        float emberKnots = safePow(0.5 + 0.5 * sin(vGlobal * 36.0 - uTime * 18.0), 6.0) * coreEdge * 0.68;

        float lum = ((ribbon * 0.82 + coreEdge * 0.55) * surge + emberKnots) * edgeDamp;
        vec3 col = mix(vec3(1.00, 0.54, 0.12), vec3(1.00, 0.98, 0.88), clamp(coreEdge + ribbon * 0.40 + emberKnots, 0.0, 1.0)) * modCol.rgb;
        float alpha = clamp(lum * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 5 (BlendFunction.TRANSLUCENT):
    // uParamA < -0.5: Atmospheric Wilson Vapor Condensation Collar Ring (white shock-condensation mist)
    // uParamA >= 0.5: Turbulent Fiery-Smoke Ablation Column / Spiraling Vortex (uParamB = fireRatio 0..1)
    // -0.5 <= uParamA < 0.5: Post-Impact 3D Rolling Dust & Ash Shock-Wall Cylinder (uParamB = progress 0..1)
    if (uMode < 5.5) {
        if (uParamA < -0.5) {
            // Crisp Prandtl-Glauert Condensation Cone (sharp leading stern shockwall cutoff + turbulent moisture veil)
            float ang = vTexCoord.x * TWO_PI;
            float v = clamp(vTexCoord.y, 0.0, 1.0);
            vec2 ringPos = vec2(cos(ang), sin(ang));
            float vaporNoise = fbm2(ringPos * 4.4 + vec2(uTime * 0.55, v * 4.2 - uTime * 2.2));
            float fineMist = fbm2(ringPos * 8.8 - vec2(uTime * 0.9, v * 6.5 - uTime * 3.4));
            float shockDist = (v - 0.68) * 6.2;
            float shockWall = exp(-(shockDist * shockDist)) * 0.92 + smoothstep(0.10, 0.66, v) * 0.38;
            float sternCutoff = 1.0 - smoothstep(0.72, 0.92, v + (vaporNoise - 0.5) * 0.10);
            vec3 nView = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
            vec3 vDir = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
            float softLimb = smoothstep(0.06, 0.42, clamp(abs(dot(nView, vDir)), 0.0, 1.0));
            float mist = shockWall * sternCutoff * softLimb * (0.42 + 0.58 * (vaporNoise * 0.6 + fineMist * 0.4));
            float alpha = clamp(mist * modCol.a, 0.0, 0.66);
            if (alpha < 0.004) {
                discard;
            }
            vec3 vaporCol = mix(vec3(0.84, 0.89, 0.97), vec3(1.00, 0.99, 0.97), clamp(shockWall * 0.75 + fineMist * 0.25, 0.0, 1.0)) * modCol.rgb;
            fragColor = vec4(vaporCol, alpha);
            return;
        }
        if (uParamA >= 0.5) {
            float xDist = abs(vTexCoord.x - 0.5) * 2.0;
            float vAlong = clamp(vTexCoord.y, 0.0, 1.0);
            float curl = fbm2(vec2(vTexCoord.x * 3.8 + 1.4, vAlong * 4.5 - uTime * 3.6));
            float billows = fbm2(vec2(vTexCoord.x * 6.2 + curl * 1.4, vAlong * 7.2 - uTime * 5.2));
            float lateralFade = exp(-xDist * xDist * 3.2) * (1.0 - smoothstep(0.58, 1.0, xDist + (curl - 0.5) * 0.25));
            float axialFade = smoothstep(0.0, 0.10, vAlong) * (1.0 - smoothstep(0.24, 0.98, vAlong));
            float density = clamp(lateralFade * axialFade * (0.48 + 0.68 * billows), 0.0, 1.0);
            float alpha = clamp(density * modCol.a, 0.0, 1.0);
            if (alpha < 0.004) {
                discard;
            }
            float fireRatio = uParamB > 0.001 ? clamp(uParamB, 0.0, 1.0) : 0.28;
            float emberRoot = exp(-vAlong * mix(6.0, 1.6, fireRatio)) * (0.55 + 0.45 * billows);
            float fireTongues = smoothstep(0.36, 0.84, billows * 0.72 + curl * 0.38) * (1.0 - vAlong * 0.50) * fireRatio;
            float heat = clamp(emberRoot + fireTongues, 0.0, 1.0);

            vec3 sootCol   = vec3(0.08, 0.07, 0.08);
            vec3 ashWarm   = vec3(0.24, 0.17, 0.14);
            vec3 flameCol  = mix(vec3(0.95, 0.36, 0.06), vec3(1.00, 0.86, 0.36), smoothstep(0.45, 0.95, heat));
            vec3 col = mix(mix(sootCol, ashWarm, curl), flameCol, heat) * modCol.rgb;
            fragColor = vec4(col, alpha);
            return;
        }

        // Mode 5A: Billowing Dark Pyroclastic Ash & Smoke Plume / Ground Shock Rings (no smooth plastic bowl)
        float ang = vTexCoord.x * TWO_PI;
        float v = clamp(vTexCoord.y, 0.0, 1.0);
        vec2 ringPos = vec2(cos(ang), sin(ang));
        float turb = fbm2(ringPos * 4.2 + vec2(uTime * 0.55, v * 3.8 - uTime * 1.75));
        float billowA = fbm2(ringPos * 6.8 + vec2(turb * 1.6, v * 5.4 - uTime * 2.35));
        float billowB = fbm2(vec2(ang * 4.0 + turb * 1.2, v * 7.2 - uTime * 3.10));

        float cauliflower = smoothstep(0.22, 0.78, billowA * 0.65 + turb * 0.45);
        float baseDense = smoothstep(0.0, 0.14, v);
        float topRoll = 1.0 - smoothstep(0.20 + 0.56 * cauliflower, 0.97, v);
        float cloudDensity = clamp((0.28 + 0.88 * cauliflower) * baseDense * topRoll, 0.0, 1.0);
        float alpha = clamp(cloudDensity * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }

        float progress = clamp(uParamB, 0.0, 1.0);
        float rootGlow = exp(-v * 4.2) * (1.0 - progress * 0.82);
        float crestDelta = (v - 0.44) * 3.6;
        float crestCurl = exp(-(crestDelta * crestDelta)) * billowB;
        float cinders = (safePow(billowB, 2.8) * (1.0 - v * 0.55) + crestCurl * 0.30 + rootGlow * 0.65) * (1.0 - progress * 0.85);
        vec3 ashSoot    = vec3(0.055, 0.048, 0.055);
        vec3 ashChar    = vec3(0.210, 0.160, 0.140);
        vec3 cinderGlow = mix(vec3(0.96, 0.36, 0.06), vec3(1.00, 0.82, 0.32), clamp(cinders, 0.0, 1.0));
        vec3 col = mix(ashSoot, ashChar, cauliflower);
        col = mix(col, cinderGlow, clamp(cinders * 1.25, 0.0, 1.0)) * modCol.rgb;
        fragColor = vec4(col, alpha);
        return;
    }

    // Mode 8 (ADDITIVE): Stratospheric Airburst Supernova Flash & Ionized Mach Corona
    // uParamA = blastProgress (0..1), uParamB = plasmaIntensity (0..1)
    if (uMode >= 7.5 && uMode < 9.5) {
        vec2 sp = (vTexCoord - 0.5) * 2.0;
        float r = length(sp);
        if (r > 1.0) {
            discard;
        }
        float prog = clamp(uParamA, 0.0, 1.0);
        float ang = safeAtan2(sp.y, sp.x);
        float turb = fbm2(vec2(cos(ang), sin(ang)) * 2.8 + vec2(r * 3.5 - prog * 4.2, uTime * 0.6));

        float hotCore = exp(-r * r * mix(5.5, 11.5, prog));
        float shockBandDelta = (r - mix(0.20, 0.88, prog)) * 8.5;
        float shockRing = exp(-(shockBandDelta * shockBandDelta)) * (0.55 + 0.45 * turb);
        float echoBandDelta = (r - mix(0.10, 0.64, prog)) * 10.5;
        float shockEcho = exp(-(echoBandDelta * echoBandDelta)) * (1.0 - prog * 0.55) * 0.52;
        float flareRays = safePow(abs(cos(ang * 3.0 + uTime * 0.4)), 10.0) * exp(-r * 3.4) * (1.0 - prog) * 0.56;
        float rimFade = 1.0 - smoothstep(0.62, 1.0, r);

        float lum = (hotCore * (1.0 - prog * 0.62) + shockRing * 0.94 + shockEcho + flareRays) * rimFade * (0.48 + 0.52 * clamp(uParamB, 0.0, 1.0));
        float alpha = clamp(lum * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }
        vec3 ionEdge    = vec3(0.56, 0.82, 1.00);
        vec3 outerShock = mix(vec3(1.00, 0.54, 0.14), vec3(0.96, 0.84, 0.52), prog);
        vec3 ringTint   = mix(outerShock, ionEdge, clamp(shockEcho * 0.75, 0.0, 0.48));
        vec3 coreWhite  = vec3(1.00, 0.99, 0.94);
        vec3 col = mix(ringTint, coreWhite, clamp(hotCore * 1.18 + shockRing * 0.42, 0.0, 1.0)) * modCol.rgb;
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 10 (BlendFunction.TRANSLUCENT): Lightweight 2-Octave Pyroclastic Smoke Puff (optimized for steady FPS)
    if (uMode >= 9.5 && uMode < 10.5) {
        vec2 sp = (vTexCoord - 0.5) * 2.0;
        float r = length(sp);
        if (r > 0.88) {
            discard;
        }
        float heat = clamp(uParamA, 0.0, 1.0);
        float seed = uParamB * 17.31;

        float n1 = noise2(sp * 2.15 + vec2(seed, -uTime * 0.20));
        float n2 = noise2(sp * 4.40 - vec2(uTime * 0.30, seed * 0.63));
        float billows = n1 * 0.65 + n2 * 0.35;

        float edgeR = r + (billows - 0.5) * 0.38;
        float alpha = (1.0 - smoothstep(0.24, 0.84, edgeR)) * (0.58 + 0.42 * billows) * modCol.a;
        alpha = clamp(alpha, 0.0, 0.88);
        if (alpha < 0.008) {
            discard;
        }

        float sunLit = clamp((-sp.y * 0.65 - sp.x * 0.35) * 0.5 + 0.5 + (n2 - 0.5) * 0.35, 0.0, 1.0);
        vec3 deepSoot  = vec3(0.12, 0.115, 0.13);
        vec3 midAsh    = vec3(0.34, 0.325, 0.33);
        vec3 smokeCol  = mix(deepSoot, midAsh, smoothstep(0.18, 0.82, sunLit));

        float thermal = clamp((smoothstep(0.38, 0.86, billows) * 0.70 + exp(-r * r * 3.4) * 0.45) * heat, 0.0, 1.0);
        vec3 fireGlow = mix(vec3(0.92, 0.24, 0.04), vec3(1.00, 0.74, 0.24), thermal);
        vec3 col = mix(smokeCol, fireGlow, thermal) * modCol.rgb;
        fragColor = vec4(col, alpha);
        return;
    }

    discard;
}
