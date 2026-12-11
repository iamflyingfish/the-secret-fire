#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;
layout(location = 2) in vec3 vLocalPos;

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

float fbm3(vec3 p) {
    float s = 0.0;
    float a = 0.54;
    for (int i = 0; i < 3; i++) {
        s += a * noise3(p);
        p = p * 2.12 + vec3(11.3, 7.1, 17.7);
        a *= 0.48;
    }
    return s;
}

float fbm3Fast(vec3 p) {
    return 0.64 * noise3(p) + 0.36 * noise3(p * 2.15 + vec3(11.3, 7.1, 17.7));
}

vec3 safeNormalize(vec3 v, vec3 fallback) {
    float len = length(v);
    return len > 1e-5 ? (v / len) : fallback;
}

float bayer4x4(ivec2 p) {
    int x = p.x & 3;
    int y = p.y & 3;
    int v = ((x ^ y) & 1) * 8 + (y & 1) * 4 + (((x >> 1) ^ (y >> 1)) & 1) * 2 + ((y >> 1) & 1);
    return (float(v) + 0.5) / 16.0;
}

vec3 rotateAroundAxis(vec3 v, vec3 axis, float angle) {
    float c = cos(angle);
    float s = sin(angle);
    return v * c + cross(axis, v) * s + axis * dot(axis, v) * (1.0 - c);
}

vec4 sampleTriplanarNebula(vec3 n, vec3 warpOffset) {
    vec3 w = pow(max(abs(n), vec3(1e-4)), vec3(4.0));
    w /= max(w.x + w.y + w.z, 1e-4);
    vec4 sx = texture(Sampler0, fract(n.yz * 0.5 + 0.5 + warpOffset.yz));
    vec4 sy = texture(Sampler0, fract(n.xz * 0.5 + 0.5 + warpOffset.xz));
    vec4 sz = texture(Sampler0, fract(n.xy * 0.5 + 0.5 + warpOffset.xy));
    return sx * w.x + sy * w.y + sz * w.z;
}

// Shared Planet 9 layered H2-He atmospheric column & high-altitude cloud field:
// x = total optical opacity, y = upper-deck billowing cloud density, z = lower pressurized horizon stratum
vec3 samplePlanet9Gas(vec3 d, float uTime, float fogWave) {
    float elev = clamp(d.y, -0.35, 1.0);
    float lowStratum = d.y < 0.0
            ? 1.0
            : exp(-max(0.0, elev + 0.02) * 4.5);

    vec3 jetP = rotateAroundAxis(d, vec3(0.0, 1.0, 0.0), uTime * 0.0036 + elev * 0.72);
    float macroBand = fbm3(vec3(jetP.x * 2.25, elev * 5.2 + 0.85, jetP.z * 2.25));
    float fineCurl = fbm3Fast(vec3(
            jetP.x * 4.6 - uTime * 0.0052,
            elev * 10.4,
            jetP.z * 4.6 + uTime * 0.0038
    ) + vec3(macroBand * 0.65));

    float billow = clamp(macroBand * 0.56 + fineCurl * 0.54 - 0.14, 0.0, 1.0);
    float veilFloor = 0.12 + 0.20 * smoothstep(0.14, 0.88, macroBand);
    // The overhead column thins out so the star field, the 500 AU sun and the aurora belts read
    // cleanly at the zenith, while the horizon keeps its dense pressurized floor.
    float zenithOpen = 1.0 - smoothstep(0.12, 0.65, elev) * 0.45;
    float lowDrift = smoothstep(0.24, 0.82, fineCurl) * 0.24 * exp(-max(0.0, elev) * 2.8);
    float totalOpacity = clamp(
            max(lowStratum * 0.90, (veilFloor + 0.44 * billow) * zenithOpen + lowDrift) + fogWave * 0.48,
            0.0,
            0.96
    );
    return vec3(totalOpacity, billow, clamp(lowStratum + lowDrift, 0.0, 1.0));
}

vec4 evalAuroraField(vec3 d, float uTime, float auroraPhase) {
    float safeDx = abs(d.x) < 1e-5 ? (d.x < 0.0 ? -1e-5 : 1e-5) : d.x;
    float az = atan(d.z, safeDx);
    float tSlow = uTime * 0.045;
    float driftWarp = fbm3Fast(vec3(cos(az) * 1.9 + tSlow, sin(az) * 1.9 - tSlow * 0.65, d.y * 0.85));
    float ribbonA = sin(az * 3.0 + driftWarp * 5.2 + uTime * 0.16) * 0.5 + 0.5;
    float ribbonB = sin(az * 5.0 - driftWarp * 4.4 - uTime * 0.11 + 1.4) * 0.5 + 0.5;
    float curtainMask = smoothstep(0.22, 0.90, ribbonA * 0.62 + ribbonB * 0.38);

    float rays = fbm3Fast(vec3(cos(az) * 8.5 + uTime * 0.09, sin(az) * 8.5 - uTime * 0.07, d.y * 0.40));
    float raySheen = smoothstep(0.26, 0.82, rays) * (0.68 + 0.32 * sin(az * 20.0 + driftWarp * 7.5 + uTime * 0.85));
    float beltBand = smoothstep(0.05, 0.22, d.y + (driftWarp - 0.5) * 0.10) * exp(-max(0.0, d.y - 0.20) * 3.0);

    vec3 emeraldIon = vec3(0.08, 0.90, 0.58);
    vec3 cyanArc = vec3(0.16, 0.70, 0.96);
    vec3 violetCorona = vec3(0.60, 0.26, 0.94);
    float heightFrac = smoothstep(0.12, 0.54, d.y + (driftWarp - 0.5) * 0.08);
    vec3 baseCol = mix(emeraldIon, cyanArc, smoothstep(-1.0, 1.0, sin(auroraPhase * 6.28318 + ribbonB * 2.0)));
    vec3 auroraCol = mix(baseCol, violetCorona, heightFrac);
    // Brighten the lowest curtain edge: ionisation is strongest where the belt meets the horizon.
    float lowRim = exp(-max(0.0, d.y - 0.16) * 5.5) * 0.55;
    auroraCol += vec3(0.10, 0.42, 0.30) * lowRim;
    float strength = clamp((curtainMask * raySheen * 0.58 + beltBand * curtainMask * 0.42) * (1.0 + lowRim * 0.6), 0.0, 1.0);
    return vec4(auroraCol, strength);
}

vec3 evalLightningScatter(vec3 d, float uTime, float uLightning, float uBoltSeed, vec3 uBoltDir, vec3 gas) {
    if (uLightning <= 0.004) {
        return vec3(0.0);
    }
    float cosB = clamp(dot(d, uBoltDir), -1.0, 1.0);
    float angB = max(0.0, 1.0 - cosB);
    float boltStep = floor(uTime * 5.0);
    float fracture = smoothstep(0.26, 0.80, fbm3Fast(d * 4.8 + vec3(uBoltSeed * 13.7 + boltStep * 1.3, 0.0, -uBoltSeed * 9.1)));

    float coreCell = exp(-angB * 18.0) * (0.40 + 0.60 * fracture);
    float wideScatter = exp(-angB * 2.85) * (0.28 + 0.72 * gas.y);
    float horizBounce = exp(-abs(d.y - 0.04) * 5.2) * smoothstep(-0.10, 0.08, d.y) * 0.22;

    vec3 coreTint = vec3(1.00, 0.76, 0.44);
    vec3 cloudTint = vec3(0.86, 0.30, 0.11);
    return (coreTint * coreCell * 0.92 + cloudTint * (wideScatter * 0.72 + horizBounce)) * uLightning;
}

vec3 evalMeteorScatter(vec3 d, vec3 uMeteorDir, float uMeteorGlow, float uBolideFlash, vec3 gas) {
    if (uMeteorGlow <= 0.004 && uBolideFlash <= 0.004) {
        return vec3(0.0);
    }
    float cosM = clamp(dot(d, uMeteorDir), -1.0, 1.0);
    float angM = max(0.0, 1.0 - cosM);

    vec3 outLight = vec3(0.0);
    if (uMeteorGlow > 0.004) {
        float mieCore = exp(-angM * 28.0);
        float mieWide = exp(-angM * 5.2) * (0.34 + 0.66 * gas.y);
        vec3 hotPlasma = vec3(1.00, 0.76, 0.42);
        vec3 cryoAureole = vec3(0.42, 0.82, 1.00);
        vec3 warmMie = vec3(0.92, 0.46, 0.18);
        outLight += (hotPlasma * mieCore * 0.65 + mix(warmMie, cryoAureole, 0.38) * mieWide * 0.46) * uMeteorGlow;
    }
    if (uBolideFlash > 0.004) {
        float flashDome = (0.22 + 0.78 * exp(-angM * 2.2)) * (0.42 + 0.58 * max(gas.y, gas.z));
        vec3 flashCol = mix(vec3(0.95, 0.68, 0.38), vec3(0.72, 0.84, 1.00), 0.56);
        outLight += flashCol * flashDome * uBolideFlash * 0.82;
    }
    return outLight;
}

void main() {
    float uTime = TextureMat[0].x;
    float uMode = TextureMat[0].y; // 0:OuterAmberDome, 1:InnerGoldDome, 2:DustMotes, 3:AtmoDome, 4:NebulaBand, 5:Starfield, 6:PlanetScattering
    float uSilence = clamp(TextureMat[0].w, 0.0, 1.0);

    vec4 modCol = ColorModulator * vVertexColor;

    // Dead Earth Layer 1 (uMode == 3): Thick pressurized H2-He atmospheric column;
    // blends smoothly into biome horizon haze, hazy sun, and deep light bounce.
    if (uMode > 2.5 && uMode < 3.5) {
        float uSkyVis = clamp(length(ModelOffset), 0.0, 1.0);
        if (uSkyVis <= 0.01) {
            discard;
        }
        vec3 d = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float uLightning = clamp(TextureMat[0].z, 0.0, 1.0);
        float uFogWave = clamp(TextureMat[0].w, 0.0, 1.0);
        float uAurora = clamp(TextureMat[1].x, 0.0, 1.0);
        float uAuroraPhase = TextureMat[1].y;
        float uBolideFlash = clamp(TextureMat[1].z, 0.0, 1.0);
        float sunVis = clamp(TextureMat[1].w, 0.0, 1.0);
        vec3 uMeteorDir = safeNormalize(TextureMat[2].xyz, vec3(0.0, 0.35, -0.94));
        float uMeteorGlow = clamp(TextureMat[2].w, 0.0, 1.35);
        vec3 uHorizonTint = max(TextureMat[3].rgb, vec3(0.024, 0.028, 0.044));
        float uBoltSeed = TextureMat[3].w;
        vec3 uBoltDir = safeNormalize(ModelOffset, vec3(0.68, 0.18, -0.71));

        vec3 stormHorizon = vec3(0.050, 0.046, 0.036);
        vec3 horizonCol = mix(uHorizonTint * 1.12, stormHorizon, uFogWave * 0.85);
        // Fast lower-hemisphere exit: terrain and dense H2-He ground fog completely cover deep nadir angles
        if (d.y < -0.24) {
            fragColor = vec4(horizonCol * ColorModulator.rgb, ColorModulator.a);
            return;
        }

        vec3 gas = samplePlanet9Gas(d, uTime, uFogWave);
        float elev = clamp(d.y, 0.0, 1.0);
        vec3 midCol = mix(horizonCol * 0.72, vec3(0.034, 0.044, 0.078), 0.58);
        vec3 zenithCol = mix(vec3(0.014, 0.019, 0.036), horizonCol * 0.42, 0.18 + 0.32 * uFogWave);

        vec3 skyCol = mix(horizonCol, midCol, smoothstep(0.0, 0.28, elev));
        skyCol = mix(skyCol, zenithCol, smoothstep(0.22, 0.92, elev));
        // Heavy horizon turbidity wrap + subtle high-pressure stratosphere depth modulation
        skyCol = mix(skyCol, horizonCol * (0.94 + 0.18 * gas.y), gas.z * 0.72);

        // 500 AU distant sun: a pinprick white-gold core inside an ice-crystal aureole. It shares the
        // sun direction used by the ringed planet pass so the lit limb always matches.
        vec3 distantSunDir = normalize(vec3(0.58, 0.24, -0.78));
        float sunAng = max(0.0, 1.0 - dot(d, distantSunDir));
        float sunCore = exp(-sunAng * 2600.0);
        float sunAureole = exp(-sunAng * 46.0) * 0.16 + exp(-sunAng * 420.0) * 0.10;
        float sunClear = clamp(1.0 - gas.y * 0.52 - uFogWave * 0.82, 0.10, 1.0);
        skyCol += vec3(1.00, 0.95, 0.84) * (sunCore * 1.25 + sunAureole) * sunClear * smoothstep(-0.01, 0.08, d.y);

        // Refracted dim Sun attenuated and halo-scattered through thick H2-He atmosphere
        vec3 sunDir = normalize(vec3(0.58, 0.34, -0.74));
        float sunCos = clamp(dot(d, sunDir), -1.0, 1.0);
        if (sunCos > 0.92 && d.y > -0.02 && sunVis > 0.01) {
            float angDist = acos(sunCos);
            float cloudOcc = clamp(1.0 - gas.y * 0.72 - uFogWave * 0.88, 0.04, 1.0);
            float softDisc = 1.0 - smoothstep(0.004, 0.018, angDist);
            float innerAureole = exp(-angDist * 30.0) * 0.19;
            float wideMie = exp(-angDist * 9.5) * 0.095;
            vec3 sunTint = mix(vec3(0.68, 0.78, 0.92), vec3(0.86, 0.88, 0.95), cloudOcc);
            skyCol += sunTint * (softDisc * 0.48 + innerAureole + wideMie) * cloudOcc * sunVis * smoothstep(-0.02, 0.10, d.y);
        }

        // Deep background scattering across the atmospheric column
        if (uAurora > 0.004) {
            vec4 aur = evalAuroraField(d, uTime, uAuroraPhase);
            float aurBandPos = (d.y - 0.26) * 2.6;
            float aurAmbient = exp(-(aurBandPos * aurBandPos)) * (0.14 + 0.24 * aur.w);
            skyCol += aur.rgb * aurAmbient * uAurora;
        }
        skyCol += evalLightningScatter(d, uTime, uLightning, uBoltSeed, uBoltDir, gas) * 0.55;
        skyCol += evalMeteorScatter(d, uMeteorDir, uMeteorGlow, uBolideFlash, gas) * 0.60;

        // Subtle Bayer/hash anti-banding dither on deep dark gradients
        float dither = (bayer4x4(ivec2(gl_FragCoord.xy)) - 0.5) / 180.0;
        skyCol = max(vec3(0.0), skyCol + vec3(dither));

        fragColor = vec4(skyCol * ColorModulator.rgb, ColorModulator.a);
        return;
    }

    // Dead Earth Layer 2 (uMode == 4): Faint cosmic dust band veiled behind dense gas (additive),
    // attenuated by horizon airmass and upper-deck cloud thickness.
    if (uMode >= 3.5 && uMode < 4.5) {
        vec3 d = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float uFogWave = clamp(TextureMat[0].w, 0.0, 1.0);
        float uStarVis = clamp(TextureMat[1].w, 0.0, 1.0);
        if (d.y <= 0.02 || uStarVis <= 0.01) {
            discard;
        }

        vec3 galNormal = normalize(vec3(0.52, 0.46, -0.72));
        float planeDist = dot(d, galNormal);
        float bandEnv = exp(-planeDist * planeDist * 13.0);
        float airmass = 1.0 / (max(d.y, 0.0) + 0.16);
        float atmoTrans = exp(-airmass * 0.26) * smoothstep(0.02, 0.34, d.y);
        if (bandEnv * atmoTrans * uStarVis < 0.02) {
            discard;
        }

        vec3 gas = samplePlanet9Gas(d, uTime, uFogWave);
        float gasClear = clamp(1.0 - gas.x * 0.92, 0.04, 1.0);
        float coreEnv = exp(-planeDist * planeDist * 38.0);

        vec3 flowPos = d * 4.2 + vec3(uTime * 0.0022, -uTime * 0.0014, uTime * 0.0018);
        float warp = fbm3Fast(flowPos);
        float cloud = fbm3Fast(flowPos * 1.65 + vec3(warp * 1.25, -warp * 0.95, warp * 0.70));
        float rift = 1.0 - 0.45 * smoothstep(0.42, 0.68, noise3(d * 7.8 + vec3(warp * 0.6)));

        float density = clamp((0.35 + 0.65 * cloud) * bandEnv * rift, 0.0, 1.0);
        float alpha = clamp(0.052 * smoothstep(0.04, 0.74, density) * atmoTrans * gasClear * uStarVis, 0.0, 0.14);
        if (alpha < 0.002) {
            discard;
        }
        vec3 deepSpaceSlate = vec3(0.16, 0.19, 0.30);
        vec3 paleDust = vec3(0.30, 0.27, 0.32);
        vec3 nebCol = mix(deepSpaceSlate, paleDust, clamp(coreEnv * 0.65 + cloud * 0.35 - 0.15, 0.0, 1.0));

        fragColor = vec4(nebCol * ColorModulator.rgb, alpha * ColorModulator.a);
        return;
    }

    // Dead Earth Layer 3 (uMode == 5): Veiled 3D starfield behind high-altitude gas (additive)
    // with softened PSF and fast analytical atmospheric extinction.
    if (uMode >= 4.5 && uMode < 5.5) {
        vec2 c = vTexCoord * 2.0 - 1.0;
        float r2 = dot(c, c);
        if (r2 > 1.0) {
            discard;
        }
        vec3 d = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float uFogWave = clamp(TextureMat[0].w, 0.0, 1.0);
        float uStarVis = clamp(TextureMat[1].w, 0.0, 1.0);
        if (d.y <= 0.01 || uStarVis <= 0.01) {
            discard;
        }
        float elev = clamp(d.y, 0.0, 1.0);
        float cloudWisp = noise3(vec3(d.x * 3.1 - uTime * 0.004, elev * 6.5, d.z * 3.1 + uTime * 0.003));
        // Thin the overhead gas so the star dome is legible at altitude, keep the horizon floor dense
        float starZenithOpen = 1.0 - smoothstep(0.10, 0.62, elev) * 0.34;
        float fastGasX = clamp((0.20 + 0.38 * cloudWisp + exp(-elev * 4.5) * 0.40) * starZenithOpen + uFogWave * 0.48, 0.0, 0.96);

        float airmass = 1.0 / (max(d.y, 0.0) + 0.14);
        float atmoTrans = exp(-airmass * (0.26 + uFogWave * 1.15)) * smoothstep(0.02, 0.28, d.y);
        float gasClear = clamp(1.0 - fastGasX * 0.94, 0.06, 1.0);

        float starSeed = vVertexColor.a;
        float twinkleSpeed = 0.9 + fract(starSeed * 17.3) * 1.8;
        float scintillation = 0.60 + 0.40 * sin(uTime * twinkleSpeed + starSeed * 62.83185 + cloudWisp * 4.0);

        // Broader atmospheric seeing PSF instead of stark vacuum needle points
        float starSharpness = mix(1.75, 4.10, fract(starSeed * 13.7));
        float starBright = mix(0.32, 0.72, fract(starSeed * 29.1));
        float core = exp(-r2 * starSharpness) * starBright;
        float halo = (1.0 - smoothstep(0.06, 1.0, r2)) * 0.30 * starBright;

        float alpha = clamp((core + halo) * scintillation * atmoTrans * gasClear * uStarVis * ColorModulator.a, 0.0, 1.0);
        if (alpha < 0.003) {
            discard;
        }
        vec3 hazyTint = mix(vec3(0.42, 0.50, 0.64), vVertexColor.rgb, 0.45 + 0.55 * gasClear);
        fragColor = vec4(hazyTint * ColorModulator.rgb, alpha);
        return;
    }

    // Dead Earth Magnetosphere Aurora (uMode == 7): Diffused ionospheric curtains (additive),
    // scattered and partially veiled behind high-altitude dark gas clouds.
    if (uMode >= 6.5 && uMode < 7.5) {
        vec3 d = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float uFogWave = clamp(TextureMat[0].w, 0.0, 1.0);
        float uAurora = clamp(TextureMat[1].x, 0.0, 1.0);
        float uAuroraPhase = TextureMat[1].y;
        if (d.y < 0.03 || uAurora <= 0.004) {
            discard;
        }
        vec3 gas = samplePlanet9Gas(d, uTime, uFogWave);
        float horizonRamp = smoothstep(0.04, 0.18, d.y) * (1.0 - smoothstep(0.54, 0.84, d.y));
        vec4 aur = evalAuroraField(d, uTime, uAuroraPhase);

        float broadPos = (d.y - 0.27) * 3.0;
        float broadIonHalo = exp(-(broadPos * broadPos)) * (0.24 + 0.36 * aur.w);
        float gasAtten = mix(0.32, 0.90, 1.0 - gas.y);
        float alpha = clamp((aur.w * 0.58 + broadIonHalo * 0.40) * horizonRamp * gasAtten * uAurora, 0.0, 0.78);
        if (alpha < 0.003) {
            discard;
        }

        fragColor = vec4(aur.rgb * ColorModulator.rgb, alpha * ColorModulator.a);
        return;
    }

    // Dead Earth Foreground Stratospheric Gas & Cloud Deck (uMode == 8): Translucent occlusion
    // and scattering drawn over space, stars, and aurora.
    if (uMode >= 7.5) {
        float uSkyVis = clamp(length(ModelOffset), 0.0, 1.0);
        if (uSkyVis <= 0.01) {
            discard;
        }
        vec3 d = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        if (d.y < -0.28) {
            discard;
        }
        float uLightning = clamp(TextureMat[0].z, 0.0, 1.0);
        float uFogWave = clamp(TextureMat[0].w, 0.0, 1.0);
        float uAurora = clamp(TextureMat[1].x, 0.0, 1.0);
        float uAuroraPhase = TextureMat[1].y;
        float uBolideFlash = clamp(TextureMat[1].z, 0.0, 1.0);
        vec3 uMeteorDir = safeNormalize(TextureMat[2].xyz, vec3(0.0, 0.35, -0.94));
        float uMeteorGlow = clamp(TextureMat[2].w, 0.0, 1.35);
        vec3 uHorizonTint = max(TextureMat[3].rgb, vec3(0.024, 0.028, 0.044));
        float uBoltSeed = TextureMat[3].w;
        vec3 uBoltDir = safeNormalize(ModelOffset, vec3(0.68, 0.18, -0.71));

        vec3 gas = samplePlanet9Gas(d, uTime, uFogWave);
        float billowContrast = smoothstep(0.14, 0.86, gas.y);
        float baseAlpha = clamp(0.08 + billowContrast * 0.44 + gas.z * 0.46 + uFogWave * 0.42, 0.0, 0.94);

        vec3 stormHorizon = vec3(0.046, 0.042, 0.034);
        vec3 horizShadow = mix(uHorizonTint * 0.92, stormHorizon, uFogWave * 0.85);
        // Dark churning cloud underside shadows framed by subtle pale stratospheric haze along billow edges
        vec3 darkCloudCore = mix(vec3(0.026, 0.034, 0.060), vec3(0.008, 0.011, 0.020), billowContrast);
        float ridgeSheen = smoothstep(0.24, 0.68, gas.y) * (1.0 - smoothstep(0.68, 0.96, gas.y));
        darkCloudCore += vec3(0.014, 0.019, 0.034) * ridgeSheen;
        vec3 baseCloud = mix(darkCloudCore, horizShadow, gas.z * 0.86);

        // Gather scattered atmospheric illumination from aurora, lightning, and meteors/bolides
        vec3 scatterLight = vec3(0.0);
        if (uAurora > 0.004) {
            vec4 aur = evalAuroraField(d, uTime, uAuroraPhase);
            float aurSpreadPos = (d.y - 0.28) * 2.5;
            float aurSpread = exp(-(aurSpreadPos * aurSpreadPos)) * (0.20 + 0.80 * gas.y) * (0.35 + 0.65 * aur.w);
            scatterLight += aur.rgb * aurSpread * uAurora * 0.68;
        }
        scatterLight += evalLightningScatter(d, uTime, uLightning, uBoltSeed, uBoltDir, gas) * 0.92;
        scatterLight += evalMeteorScatter(d, uMeteorDir, uMeteorGlow, uBolideFlash, gas) * 0.90;

        float scatterLuma = max(scatterLight.r, max(scatterLight.g, scatterLight.b));
        float finalAlpha = clamp(baseAlpha + scatterLuma * 0.16, 0.04, 0.96);
        vec3 outCloud = baseCloud + scatterLight / max(finalAlpha, 0.22);

        float dither = (bayer4x4(ivec2(gl_FragCoord.xy)) - 0.5) / 180.0;
        outCloud = clamp(outCloud + vec3(dither), vec3(0.0), vec3(1.35));

        fragColor = vec4(outCloud * ColorModulator.rgb, finalAlpha * ColorModulator.a);
        return;
    }

    // Dead Earth Planet Pass (uMode == 6): Enlarged horizon-proximate ringed planet with rim scattering.
    if (uMode >= 5.5 && uMode < 6.5) {
        vec3 d = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float rekindled = uSilence;
        vec3 pCenter = normalize(vec3(-0.58, 0.21, -0.78));
        if (dot(d, pCenter) <= 0.65) {
            discard;
        }
        vec3 sunDir = normalize(vec3(0.58, 0.24, -0.78));

        vec3 pRight = normalize(cross(vec3(0.0, 1.0, 0.0), pCenter));
        vec3 pUp = normalize(cross(pCenter, pRight));

        float pRad = 0.105; // ~6 deg angular radius, prominent near horizon
        vec2 p2 = vec2(dot(d, pRight), dot(d, pUp)) / pRad;
        float rNorm = length(p2);

        // Local background atmosphere tint for realistic aerial perspective integration
        vec3 atmoBg = mix(vec3(0.165, 0.067, 0.043), vec3(0.067, 0.051, 0.086), smoothstep(0.0, 0.34, clamp(d.y, 0.0, 1.0)));
        atmoBg += vec3(0.18, 0.06, 0.03) * exp(-abs(d.y) * 9.5);
        float horizonExtinction = smoothstep(-0.04, 0.14, d.y);

        // Ring plane intersection relative to planet center
        vec3 ringNormal = normalize(vec3(0.24, 0.90, 0.35));
        float denom = dot(d, ringNormal);
        float tRing = abs(denom) > 1e-4 ? (dot(pCenter, ringNormal) / denom) : -1.0;
        vec3 ringHit = d * tRing - pCenter;
        float ringR = length(ringHit) / pRad;
        bool ringPlaneHit = tRing > 0.0 && ringR >= 1.32 && ringR <= 2.38;

        float ringAlpha = 0.0;
        vec3 ringCol = vec3(0.0);
        if (ringPlaneHit) {
            float bandPattern = 0.65 + 0.35 * sin(ringR * 28.0);
            float cassiniOff = (ringR - 1.86) * 20.0;
            float cassiniGap = 1.0 - 0.85 * exp(-(cassiniOff * cassiniOff));
            float ringEnv = smoothstep(1.32, 1.44, ringR) * (1.0 - smoothstep(2.15, 2.38, ringR));
            ringAlpha = clamp(ringEnv * cassiniGap * (0.42 + 0.32 * bandPattern), 0.0, 0.72) * horizonExtinction;
            ringCol = mix(vec3(0.44, 0.32, 0.34), vec3(0.84, 0.62, 0.44), bandPattern * 0.7 + rekindled * 0.2);
            ringCol = mix(atmoBg, ringCol, 0.74);
        }

        // Check sphere intersection
        if (rNorm < 1.0) {
            float zFront = sqrt(max(0.0, 1.0 - rNorm * rNorm));
            vec3 pNorm = safeNormalize(pRight * p2.x + pUp * p2.y - pCenter * zFront, pCenter);

            float ndl = smoothstep(-0.18, 0.68, dot(pNorm, sunDir));
            float latBand = 0.5 + 0.5 * sin(pNorm.y * 14.0 + fbm3Fast(pNorm * 4.5) * 3.2);
            float detail = fbm3Fast(pNorm * 8.5 + vec3(uTime * 0.002, 0.0, 0.0));

            vec3 darkSide = atmoBg * 0.94 + vec3(0.025, 0.018, 0.032);
            vec3 litIce = mix(vec3(0.42, 0.48, 0.60), vec3(0.84, 0.68, 0.56), latBand * 0.65 + detail * 0.35);
            vec3 planetCol = mix(darkSide, litIce, ndl * 0.88);

            // Fresnel atmospheric rim glow matching volcanic horizon tint
            float fresnel = pow(max(1.0 - clamp(zFront, 0.0, 1.0), 1e-4), 2.8);
            vec3 rimColor = mix(vec3(0.55, 0.24, 0.26), vec3(0.95, 0.52, 0.24), 0.30 + 0.70 * ndl);
            planetCol += rimColor * fresnel * 0.95;

            // Blend front ring arc over sphere only if ring intersection lies closer than sphere surface
            float sphereDepth = dot(d, pCenter) - zFront * pRad;
            vec3 outCol = planetCol;
            if (ringPlaneHit && tRing < sphereDepth && ringAlpha > 0.01) {
                outCol = mix(planetCol, ringCol, ringAlpha);
            }

            // Soft atmospheric aerial perspective blend into sky around limb edge
            float limbAlpha = (1.0 - smoothstep(0.965, 1.0, rNorm)) * horizonExtinction;
            outCol = mix(atmoBg, outCol, 0.86);
            fragColor = vec4(outCol, limbAlpha);
            return;
        }

        // Outside disc: soft outer atmospheric scattering halo + unobstructed rings
        float outerHalo = exp(-max(0.0, rNorm - 0.95) * 3.8) * 0.28 * horizonExtinction;
        vec3 haloCol = mix(vec3(0.46, 0.20, 0.22), vec3(0.88, 0.48, 0.24), 0.45);
        vec3 finalCol = mix(haloCol, ringCol, clamp(ringAlpha / max(ringAlpha + outerHalo, 1e-4), 0.0, 1.0));
        float finalAlpha = clamp(outerHalo + ringAlpha * (1.0 - outerHalo * 0.4), 0.0, 1.0);
        if (finalAlpha < 0.004) {
            discard;
        }
        fragColor = vec4(finalCol, finalAlpha);
        return;
    }

    // Mode 2: Voxel ember sparks during active Overworld trance / silence eclipse
    if (uMode > 1.5) {
        vec4 tex = texture(Sampler0, vTexCoord);
        float alpha = clamp(tex.a * modCol.a, 0.0, 1.0);
        if (alpha < 0.02) {
            discard;
        }
        vec3 warmMote = tex.rgb * modCol.rgb;
        vec3 coldMote = mix(vec3(0.48, 0.56, 0.68), vec3(0.84, 0.90, 0.96), tex.r);
        vec3 moteCol = mix(warmMote, coldMote, uSilence);
        fragColor = vec4(moteCol, alpha);
        return;
    }

    // Modes 0..1: Seamless 360-degree 3D Volumetric Bronze/Amber/Gold Nebula Storm (zero UV seam/pole pinch)
    vec3 n = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
    float speed = uMode < 0.5 ? 0.025 : -0.038;
    vec3 flow = n * (uMode < 0.5 ? 2.6 : 3.8) + vec3(uTime * speed, -uTime * speed * 0.6, uTime * speed * 0.8);
    float warp = fbm3(flow);
    float cloud = fbm3(flow * 1.48 + vec3(warp * 1.65, -warp * 1.25, warp * 0.92));
    float rift = smoothstep(0.35, 0.68, fbm3Fast(n * 4.5 + vec3(0.0, uTime * 0.02, 0.0)));

    vec4 triTex = sampleTriplanarNebula(n, vec3(warp * 0.08));
    float bandDensity = smoothstep(0.24, 0.78, cloud * 0.72 + triTex.a * 0.36);
    bandDensity *= (1.0 - 0.42 * rift);

    // Subtle warm-gold micro-stars glimmering inside deep nebula rifts (outer dome only)
    float deepStars = uMode < 0.5 ? pow(max(noise3(n * 38.0 + vec3(uTime * 0.01)), 1e-4), 11.0) * (0.45 + 0.55 * rift) : 0.0;

    // Rich bronze/amber/antique-gold depth layered over dark cosmic void,
    // cooling quietly to silver-slate frost when the Great Cold ("Büyük Soğuk") spreads
    vec3 colDeepUmber = mix(vec3(0.16, 0.08, 0.035), vec3(0.05, 0.07, 0.11), uSilence);
    vec3 colBronze    = mix(vec3(0.56, 0.34, 0.14), vec3(0.16, 0.21, 0.29), uSilence);
    vec3 colAmber     = mix(vec3(0.86, 0.56, 0.17), vec3(0.32, 0.39, 0.49), uSilence);
    vec3 colGoldCrest = mix(vec3(1.00, 0.86, 0.45), vec3(0.62, 0.70, 0.80), uSilence);

    vec3 nebulaCol = mix(colDeepUmber, colBronze, smoothstep(0.18, 0.54, cloud));
    nebulaCol = mix(nebulaCol, colAmber, smoothstep(0.44, 0.78, warp));
    nebulaCol = mix(nebulaCol, colGoldCrest, smoothstep(0.65, 0.92, cloud * 0.65 + warp * 0.35) * (uMode > 0.5 ? 0.96 : 0.48));
    vec3 starTint = mix(vec3(1.00, 0.92, 0.68), vec3(0.76, 0.84, 0.95), uSilence);
    nebulaCol += starTint * deepStars * 1.35;

    float alpha = clamp((bandDensity + deepStars * 0.65) * modCol.a, 0.0, 1.0);
    if (alpha < 0.004) {
        discard;
    }
    fragColor = vec4(nebulaCol * modCol.rgb, alpha);
}
