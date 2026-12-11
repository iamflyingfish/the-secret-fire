#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec3 vRayDir;
layout(location = 1) in vec2 vTexCoord;

layout(location = 0) out vec4 fragColor;

float hash13(vec3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 hash33(vec3 p3) {
    p3 = fract(p3 * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yxx) * p3.zyx);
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

float fbm3(vec3 p) {
    float sum = 0.0;
    float amp = 0.52;
    for (int i = 0; i < 4; i++) {
        sum += amp * noise3(p);
        p = p * 2.07 + vec3(13.1, 7.7, 19.3);
        amp *= 0.48;
    }
    return sum;
}

vec3 cubeFaceUv(vec3 d) {
    vec3 ad = abs(d);
    if (ad.x >= ad.y && ad.x >= ad.z) {
        return vec3(d.yz / ad.x, d.x > 0.0 ? 0.0 : 1.0);
    } else if (ad.y >= ad.x && ad.y >= ad.z) {
        return vec3(d.xz / ad.y, d.y > 0.0 ? 2.0 : 3.0);
    } else {
        return vec3(d.xy / ad.z, d.z > 0.0 ? 4.0 : 5.0);
    }
}

vec3 safeNormalize(vec3 v, vec3 fallback) {
    float len = length(v);
    return len > 1e-5 ? (v / len) : fallback;
}

float safePow(float base, float expVal) {
    return pow(max(base, 1e-4), expVal);
}

vec3 starLayer(vec3 dir, float scale, float density, float timeSec) {
    vec3 face = cubeFaceUv(dir);
    vec2 cellCoord = face.xy * scale;
    vec2 id = floor(cellCoord);
    vec2 local = fract(cellCoord) - 0.5;
    vec3 rnd = hash33(vec3(id, face.z * 37.0 + scale));

    if (rnd.x > density) {
        return vec3(0.0);
    }

    vec2 offset = (rnd.yz - 0.5) * 0.68;
    float dist = length(local - offset);
    float radius = mix(0.026, 0.078, rnd.z * rnd.z);
    float core = 1.0 - smoothstep(0.0, radius, dist);
    float halo = (1.0 - smoothstep(0.0, radius * 3.6, dist)) * 0.30;

    float phase = timeSec * (1.8 + rnd.y * 3.4) + rnd.x * 62.8;
    float twinkle = 0.74 + 0.26 * sin(phase);
    float chroma = sin(phase * 1.7 + rnd.z * 12.0) * 0.07 * step(0.85, rnd.y);
    float temp = fract(rnd.x * 19.7 + rnd.z * 7.3);
    // 5-band stellar blackbody color temperature (O/B blue -> A white -> G solar -> K amber -> rare M ruby)
    vec3 tint = temp < 0.22 ? vec3(0.64, 0.80, 1.00)
              : (temp < 0.56 ? vec3(0.95, 0.97, 1.00)
              : (temp < 0.80 ? vec3(1.00, 0.91, 0.74)
              : (temp < 0.94 ? vec3(1.00, 0.76, 0.48)
                             : vec3(1.00, 0.56, 0.38))));
    tint += vec3(chroma, 0.0, -chroma);

    float bright = (core * core + halo) * twinkle * (0.45 + 0.55 * rnd.y);
    return max(tint, vec3(0.0)) * bright;
}

void main() {
    float uTime = TextureMat[0].x;
    float uScene = TextureMat[0].y;
    float uWarp = clamp(TextureMat[0].z, 0.0, 1.0);
    float uIgnition = max(TextureMat[0].w, 0.0);

    float uNebula = clamp(TextureMat[1].x, 0.0, 1.0);
    float uMilkyWay = clamp(TextureMat[1].y, 0.0, 1.0);
    float uReentry = clamp(TextureMat[1].z, 0.0, 1.0);
    float uStarVis = max(TextureMat[1].w, 0.0);

    float uVowType = TextureMat[2].x;
    float uSolarGlow = clamp(TextureMat[2].y, 0.0, 1.0);
    float uVoidDust = clamp(TextureMat[2].z, 0.0, 1.0);
    float uWhiteGoldVeil = clamp(TextureMat[2].w, 0.0, 1.0);

    vec3 rawKey = TextureMat[3].xyz;
    vec3 keyDir = safeNormalize(rawKey, vec3(0.0, 0.0, -1.0));
    float uShockwave = clamp(TextureMat[3].w, 0.0, 1.5);

    vec3 dir = safeNormalize(vRayDir, vec3(0.0, 0.0, -1.0));

    // Subtle deep cosmic sky gradient (#020308 -> #080C1A)
    float elev = dir.y * 0.5 + 0.5;
    vec3 colAbyss = vec3(0.008, 0.012, 0.031);
    vec3 colHorizon = vec3(0.031, 0.047, 0.102);
    vec3 skyCol = mix(colAbyss, colHorizon, safePow(smoothstep(0.05, 0.92, elev), 1.35) * 0.78);
    // Faint cosmic plane band depth
    float bandBase = exp(-abs(dir.y * 0.8 + dir.x * 0.45) * 3.8);
    skyCol += vec3(0.012, 0.022, 0.055) * bandBase * (0.35 + 0.65 * clamp(uScene - 1.0, 0.0, 1.0));

    // Tunnel basis around keyDir (used cleanly for warp, nebulae, Milky Way focus, reentry)
    vec3 upRef = abs(keyDir.y) > 0.92 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0);
    vec3 rightAx = safeNormalize(cross(upRef, keyDir), vec3(1.0, 0.0, 0.0));
    vec3 upAx = cross(keyDir, rightAx);

    float lx = dot(dir, rightAx);
    float ly = dot(dir, upAx);
    float lz = clamp(dot(dir, keyDir), -1.0, 1.0);
    float sinTheta = sqrt(max(1.0 - lz * lz, 1e-6));
    float cosPhi = lx / sinTheta;
    float sinPhi = ly / sinTheta;
    float ang = acos(clamp(lz, -1.0, 1.0));
    float logR = log(ang + 0.045);

    // Scene 1 Void: faint drifting stardust motes
    if (uVoidDust > 0.01) {
        vec3 dustPos = dir * 5.2 + vec3(uTime * 0.035, -uTime * 0.022, uTime * 0.018);
        float dField = safePow(clamp(fbm3(dustPos), 0.0, 1.0), 3.4);
        skyCol += vec3(0.10, 0.14, 0.24) * dField * uVoidDust * 0.55;
        vec3 motes = starLayer(safeNormalize(dir + vec3(uTime * 0.008, -uTime * 0.005, 0.0), dir), 18.0, 0.06, uTime);
        skyCol += motes * vec3(0.85, 0.88, 1.0) * uVoidDust * 0.48;
    }

    // Multi-layer sharp procedural starfield
    if (uStarVis > 0.01) {
        vec3 stars = starLayer(dir, 58.0, 0.24, uTime) * 0.72;
        stars += starLayer(dir, 30.0, 0.14, uTime * 0.8) * 0.92;
        stars += starLayer(dir, 14.0, 0.065, uTime * 0.6) * 1.15;

        // Warp radial speed star streaks (Scenes 2, 3, 5)
        if (uWarp > 0.01) {
            float streakMask = smoothstep(0.05, 0.45, ang) * (1.0 - smoothstep(0.55, 2.4, ang));
            vec3 streakCoord = vec3(cosPhi * 24.0, sinPhi * 24.0, logR * 1.15 - uTime * (1.8 + 2.6 * uWarp));
            float s1 = safePow(clamp(noise3(streakCoord * vec3(1.0, 1.0, 2.2)), 0.0, 1.0), 7.5);
            float s2 = safePow(clamp(noise3(streakCoord * vec3(1.7, 1.7, 1.5) + 11.4), 0.0, 1.0), 8.2);
            vec3 streakTint = mix(vec3(0.62, 0.85, 1.0), vec3(1.0, 0.86, 0.62), s2);
            stars += streakTint * (s1 * 0.95 + s2 * 1.25) * streakMask * uWarp * 0.95;
        }
        skyCol += stars * uStarVis;
    }

    // Scene 2: Rushing Volumetric Layered Nebulae Tunnel with silky domain-warped curl
    if (uNebula > 0.01) {
        float tunnelRing = smoothstep(0.06, 0.52, ang) * (1.0 - smoothstep(0.75, 2.6, ang));
        vec3 flowA = vec3(cosPhi * 2.1, sinPhi * 2.1, logR * 1.65 - uTime * 0.78);
        vec3 flowB = vec3(cosPhi * 3.2, sinPhi * 3.2, logR * 2.35 - uTime * 1.24 + 5.2);

        float curlWarp = fbm3(flowA * 0.68);
        float w1 = fbm3(flowA + vec3(curlWarp * 1.05, -curlWarp * 0.75, curlWarp * 0.55));
        float w2 = fbm3(flowB + vec3(2.1 - curlWarp * 0.8, -1.7 + curlWarp * 0.8, 4.3));

        float ribbonBlue = smoothstep(0.38, 0.82, w1);
        float ribbonAmber = smoothstep(0.46, 0.88, w2) * smoothstep(0.32, 0.75, w1 + 0.16);

        vec3 nCol = mix(vec3(0.04, 0.15, 0.44), vec3(0.20, 0.62, 0.98), ribbonBlue) * ribbonBlue * 0.78;
        nCol += mix(vec3(0.90, 0.38, 0.10), vec3(1.00, 0.82, 0.40), ribbonAmber) * ribbonAmber * 0.75;
        nCol += vec3(0.06, 0.44, 0.56) * safePow(clamp(w1 * w2 * 1.85, 0.0, 1.0), 1.75) * 0.58;

        skyCol += nCol * (0.25 + 0.75 * tunnelRing) * uNebula;
    }

    // Scene 3: Samanyolu Spiral Light River converging into Sun / core
    if (uMilkyWay > 0.01) {
        // Diagonal cosmic tilt aligned along travel vector
        float tiltPlane = ly * 0.86 - lx * 0.50;
        float swirl = sin(logR * 5.2 - uTime * 1.45 + cosPhi * 2.0 + sinPhi * 2.0) * 0.12;
        float planeDist = abs(tiltPlane + swirl * smoothstep(0.15, 0.9, ang));

        vec3 mwCoord = vec3(dir.x * 4.5 + uTime * 0.18, dir.y * 4.5, dir.z * 4.5 - uTime * 0.32);
        float mwCloud = fbm3(mwCoord + fbm3(mwCoord * 1.6) * 0.58);
        float dustRift = smoothstep(0.35, 0.64, fbm3(mwCoord * 2.4 + 7.4));

        float bandGlow = exp(-planeDist * planeDist * 13.5) * smoothstep(-0.35, 0.88, lz);
        float coreBulge = exp(-ang * ang * 6.0);

        vec3 riverBlue = mix(vec3(0.18, 0.38, 0.82), vec3(0.76, 0.89, 1.00), mwCloud);
        vec3 bulgeGold = mix(vec3(0.98, 0.68, 0.30), vec3(1.00, 0.92, 0.68), mwCloud);
        vec3 mwCol = riverBlue * bandGlow * (0.52 + 0.76 * mwCloud);
        // Deep Great Rift dark dust-lane silhouette with warm amber rim scatter
        float riftMask = dustRift * exp(-planeDist * planeDist * 38.0);
        mwCol *= (1.0 - 0.76 * riftMask);
        mwCol += vec3(0.88, 0.48, 0.18) * riftMask * bandGlow * 0.16;
        mwCol += bulgeGold * coreBulge * (0.42 + 0.54 * mwCloud) * 0.62;

        // Embedded micro-stars inside Milky Way river
        float riverStars = safePow(clamp(noise3(vec3(cosPhi * 18.0, sinPhi * 18.0, logR * 12.0 - uTime * 2.2)), 0.0, 1.0), 9.0);
        mwCol += vec3(0.96, 0.94, 1.0) * riverStars * bandGlow * 0.92;

        skyCol += mwCol * uMilkyWay;
    }

    // Scene 1 First Spark & Scene 2 Blue-Orange Ignition Core + Shockwave
    if (uIgnition > 0.001) {
        float corePoint = exp(-ang * ang * mix(1800.0, 145.0, clamp(uIgnition - 0.20, 0.0, 1.0)));
        float innerBlue = exp(-ang * ang * 26.0);
        float outerOrange = exp(-ang * ang * 6.0);

        // 4-point subtle optical diffraction spikes for Scene 1 spark & Scene 2 core
        float crossRays = exp(-abs(lx) * 46.0) * exp(-abs(ly) * 7.0) + exp(-abs(ly) * 46.0) * exp(-abs(lx) * 7.0);
        float sparkFactor = clamp(uIgnition, 0.0, 1.25);

        vec3 whiteCore = vec3(1.00, 0.96, 0.86) * corePoint * (0.68 + 0.12 * sin(uTime * 3.4));
        vec3 blueShell = vec3(0.20, 0.64, 1.00) * innerBlue * smoothstep(0.32, 1.0, uIgnition) * 0.65;
        vec3 orangeCorona = vec3(1.00, 0.48, 0.14) * outerOrange * smoothstep(0.18, 1.0, uIgnition) * 0.56;
        vec3 needles = vec3(1.00, 0.88, 0.62) * crossRays * exp(-ang * 5.0) * 0.28;

        // Crisp slender relativistic ignition ring
        if (uShockwave > 0.01 && uShockwave < 1.35) {
            float ringDist = abs(ang - uShockwave * 0.95);
            float shock = exp(-ringDist * ringDist * 960.0) * (1.0 - smoothstep(0.55, 1.28, uShockwave));
            skyCol += mix(vec3(0.35, 0.78, 1.0), vec3(1.0, 0.62, 0.22), 0.42) * shock * 0.58;
        }

        skyCol += (whiteCore + blueShell + orangeCorona + needles) * sparkFactor;
    }

    // Solar atmospheric scatter when facing Sun in Scene 3/4
    if (uSolarGlow > 0.01) {
        float sHalo = exp(-ang * ang * 5.0) * 0.28 + exp(-ang * 2.4) * 0.08;
        skyCol += vec3(1.0, 0.68, 0.30) * sHalo * uSolarGlow;
    }

    // Subtle vow cosmic resonance aura along horizon if vow chosen
    if (uVowType > 0.5) {
        vec3 vowCol = uVowType < 1.5
            ? vec3(1.00, 0.78, 0.25)
            : (uVowType < 2.5 ? vec3(0.32, 0.72, 1.00) : vec3(0.24, 0.88, 0.68));
        float vowBand = exp(-abs(dir.y + 0.15) * 5.0);
        skyCol += vowCol * vowBand * 0.085;
    }

    // Scene 5: Fiery White-Orange Atmospheric Reentry Plasma Storm
    if (uReentry > 0.01) {
        float coneAngle = smoothstep(0.05, 0.62, ang);
        vec3 pCoord = vec3(cosPhi * 3.8, sinPhi * 3.8, logR * 2.8 - uTime * 5.6);
        float plasma = fbm3(pCoord + vec3(0.0, 0.0, fbm3(pCoord * 1.4)));
        float tendrils = smoothstep(0.38, 0.85, plasma);

        vec3 fireOuter = mix(vec3(0.92, 0.28, 0.06), vec3(1.00, 0.62, 0.18), tendrils);
        vec3 fireWhite = vec3(1.00, 0.95, 0.84);
        float noseShock = exp(-abs(ang - 0.38) * 7.5) * 0.58 + exp(-ang * ang * 3.8) * 0.38;
        vec3 entryCol = mix(fireOuter, fireWhite, clamp(tendrils * 0.72 + noseShock, 0.0, 1.0));

        float veil = smoothstep(0.0, 1.0, uReentry);
        skyCol = mix(skyCol, entryCol * (0.78 + 0.38 * tendrils), veil * (0.35 + 0.65 * coneAngle + 0.40 * noseShock));
    }

    // Filmic shoulder compression preserves dark sky depth while keeping ignition sapphire/gold saturation
    skyCol = clamp(skyCol / (0.95 + 0.68 * skyCol), 0.0, 1.0);

    // Final soft white-gold landing veil at end of Scene 5
    if (uWhiteGoldVeil > 0.001) {
        vec3 landingGold = vec3(1.00, 0.96, 0.86);
        skyCol = mix(skyCol, landingGold, uWhiteGoldVeil);
    }

    fragColor = vec4(skyCol, clamp(ColorModulator.a, 0.0, 1.0));
}
