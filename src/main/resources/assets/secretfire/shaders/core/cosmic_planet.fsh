#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec3 vLocalPos;
layout(location = 1) in vec3 vNormalView;
layout(location = 2) in vec3 vPosView;
layout(location = 3) in vec2 vTexCoord;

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
    float a = 0.52;
    for (int i = 0; i < 3; i++) {
        s += a * noise3(p);
        p = p * 2.09 + vec3(7.3, 13.7, 5.1);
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
    float uMode = TextureMat[0].y;
    float uPlanetKind = TextureMat[0].z; // 0:Venus, 1:Mars, 2:Moon/Mercury, 3:Earth, 4:Giants, 5:Planet9 (Dead Earth)
    float uGlowStrength = TextureMat[0].w;
    vec3 atmosCol = TextureMat[1].xyz;
    bool isNinthPlanet = (uPlanetKind > 4.5);

    vec3 sunDir = safeNormalize(ModelOffset, safeNormalize(vec3(0.4, 0.25, 0.85), vec3(0.0, 0.0, 1.0)));
    vec3 Nv = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
    vec3 Vv = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
    float ndotv = clamp(dot(Nv, Vv), 0.0, 1.0);
    float ndotl = dot(Nv, sunDir);

    vec2 safeUv = vec2(fract(vTexCoord.x), clamp(vTexCoord.y, 0.002, 0.998));

    // Analytical planet-on-ring shadow: ModelViewMat is centered on the planet and scaled by the ring radius,
    // so the ring's own view-space position gives us the real sun line without any extra uniforms.
    vec3 planetCenterView = ModelViewMat[3].xyz;
    float ringWorldRadius = length(ModelViewMat[0].xyz);
    vec3 ringRel = vPosView - planetCenterView;
    float ringAlongSun = dot(ringRel, sunDir);
    float ringPerpDist = length(ringRel - sunDir * ringAlongSun);

    // Mode 3: 3D Planetary Concentric Ice/Dust Rings (Saturn, Uranus) OR Shattered Rock Belt (Planet 9)
    if (uMode > 2.5) {
        vec2 centered = (vTexCoord - 0.5) * 2.0;
        float rad = length(centered);
        if (rad < 0.44 || rad > 0.99) {
            discard;
        }
        // Real geometry: rings behind the planet (along the sun line) sit inside the planet's shadow cone.
        float planetR = ringWorldRadius / (isNinthPlanet ? 2.15 : 2.35);
        float ringLit = 1.0;
        if (ringAlongSun < 0.0 && ringWorldRadius > 1e-4) {
            ringLit = mix(0.05, 1.0, smoothstep(planetR * 0.94, planetR * 1.05, ringPerpDist));
        }
        if (isNinthPlanet) {
            // Subtle high-albedo cryo ice crystals & dark basalt dust ringlets (zero giant black squares)
            float radialU = clamp((rad - 0.44) / 0.55, 0.01, 0.99);
            float ang = atan(centered.y, abs(centered.x) < 1e-4 ? 1e-4 : centered.x);
            vec4 ringSample = texture(Sampler0, vec2(radialU, 0.5));
            float dustBands = 0.72 + 0.28 * sin(rad * 120.0 + sin(ang * 3.0) * 1.4);
            float azimSpark = 0.70 + 0.30 * noise3(vec3(cos(ang) * 7.5, sin(ang) * 7.5, rad * 18.0));
            float edgeFade = smoothstep(0.45, 0.51, rad) * (1.0 - smoothstep(0.92, 0.99, rad));
            float alpha = clamp(ringSample.a * edgeFade * dustBands * azimSpark * ColorModulator.a, 0.0, 0.76);
            if (alpha < 0.008) {
                discard;
            }
            float iceLit = (0.34 + 0.66 * smoothstep(-0.25, 0.65, dot(Nv, sunDir))) * ringLit;
            float forwardScatter = safePow(max(dot(-Vv, sunDir), 0.0), 3.2) * 0.35 * ringLit;
            vec3 beltCol = mix(ringSample.rgb, vec3(0.42, 0.66, 0.98), forwardScatter * 0.55) * (iceLit + forwardScatter);
            fragColor = vec4(beltCol * ColorModulator.rgb, alpha);
            return;
        }
        float radialU = clamp((rad - 0.44) / 0.55, 0.01, 0.99);
        vec4 ringSample = texture(Sampler0, vec2(radialU, 0.5));
        float fineRinglets = 0.84 + 0.16 * sin(rad * 155.0) * (0.80 + 0.20 * cos(rad * 360.0));
        float cassiniD = (radialU - 0.60) * 26.0;
        float cassiniEdge = 1.0 + 0.14 * exp(-(cassiniD * cassiniD));
        float edgeSoft = smoothstep(0.44, 0.48, rad) * (1.0 - smoothstep(0.94, 0.99, rad));
        float alpha = clamp(ringSample.a * edgeSoft * fineRinglets * ColorModulator.a, 0.0, 1.0);
        if (alpha < 0.01) {
            discard;
        }
        // Mie forward-scattering ice crystal sheen + opposition surge, dimmed inside the planet shadow
        float phase = (safePow(max(dot(-Vv, sunDir), 0.0), 3.6) * 0.28 + safePow(max(dot(Vv, sunDir), 0.0), 6.0) * 0.12) * ringLit;
        float ringSun = ((0.72 + 0.28 * abs(dot(Nv, sunDir))) * ringLit + phase) * cassiniEdge;
        fragColor = vec4(ringSample.rgb * ringSun * ColorModulator.rgb, alpha);
        return;
    }

    // Mode 2: 3D Volumetric Outer Atmosphere Halo Shell
    if (uMode > 1.5) {
        float limbPeak = safePow(smoothstep(0.02, 0.48, ndotv), 1.40) * (1.0 - smoothstep(0.34, 0.93, ndotv));
        float sunTerm = smoothstep(-0.42, 0.58, ndotl);
        float forwardMie = safePow(max(dot(-Vv, sunDir), 0.0), 2.8) * 0.38;
        float edgeGlow = limbPeak * (0.15 + 0.85 * sunTerm + forwardMie) * uGlowStrength * ColorModulator.a;
        vec3 rimTint = mix(atmosCol * 0.62, mix(atmosCol * 1.16, vec3(0.86, 0.94, 1.00), 0.22), clamp(sunTerm + forwardMie * 0.5, 0.0, 1.0));
        fragColor = vec4(rimTint * edgeGlow, clamp(edgeGlow, 0.0, 1.0));
        return;
    }

    // Mode 1: Rotating Volumetric Shell (Earth cumulus / Planet 9 cryogenic methane cirrus)
    if (uMode > 0.5) {
        vec4 cloudTex = texture(Sampler0, safeUv);
        vec3 lpCloud = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        float dayWrap = smoothstep(-0.22, 0.58, ndotl);
        float twCloud = (ndotl + 0.06) * 5.2;
        float twilight = exp(-(twCloud * twCloud));
        float wisp = fbm3(lpCloud * 10.5 + vec3(uTime * 0.02, 0.0, -uTime * 0.015));
        if (isNinthPlanet) {
            // Thin polar-swept cryo haze: no thick white cumulus, just a cold indigo veil.
            float polarSweep = 0.6 + 0.4 * smoothstep(0.15, 0.85, abs(lpCloud.y));
            float density = clamp(cloudTex.a * polarSweep * smoothstep(0.30, 0.80, wisp * 0.55 + cloudTex.a * 0.60), 0.0, 1.0) * 0.72;
            if (density < 0.012) {
                discard;
            }
            vec3 coldHaze = mix(vec3(0.03, 0.06, 0.14), vec3(0.24, 0.48, 0.86), dayWrap);
            coldHaze += vec3(0.18, 0.42, 0.78) * twilight * 0.30;
            fragColor = vec4(coldHaze * ColorModulator.rgb, density * ColorModulator.a);
            return;
        }
        float density = clamp(cloudTex.a * smoothstep(0.24, 0.78, wisp * 0.65 + cloudTex.a * 0.55), 0.0, 1.0);
        if (density < 0.015) {
            discard;
        }
        vec3 litCloud = mix(vec3(0.06, 0.11, 0.22), vec3(0.98, 0.99, 1.00), dayWrap);
        litCloud += vec3(1.00, 0.55, 0.28) * twilight * 0.42;
        fragColor = vec4(litCloud * ColorModulator.rgb, density * ColorModulator.a);
        return;
    }

    // Mode 0: High-Res Planetary Surface + GPU Micro-Detail + Atmosphere Scatter + Specular
    // uPlanetKind: 0=Venus, 1=Mars, 2=Moon/Mercury, 3=Earth, 4=Gas/Ice Giants, 5=Planet 9 (Cryogenic Sub-Neptune / Ölü Toprak)
    vec4 tex = texture(Sampler0, safeUv);
    vec3 lp = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
    if (isNinthPlanet) {
        float cryoRelief = fbm3(lp * 14.0);
        float fineRime = fbm3(lp * 28.0 + vec3(2.4, -1.7, 3.1));
        // Directional tectonic ridge relief: finite-difference gradient lit by the distant sun.
        float reliefDx = fbm3(lp * 19.0 + vec3(0.028, 0.0, 0.0)) - cryoRelief;
        float reliefDy = fbm3(lp * 19.0 + vec3(0.0, 0.028, 0.0)) - cryoRelief;
        float ridgeLit = clamp((reliefDx + reliefDy) * 5.4, -0.22, 0.22) * (0.35 + 0.65 * smoothstep(-0.12, 0.55, ndotl));
        vec3 crustCol = tex.rgb * (0.86 + 0.20 * cryoRelief + ridgeLit);

        // Distant heliocentric pale-blue sunlight terminator (real outer Solar System lighting)
        float terminator = smoothstep(-0.14, 0.68, ndotl);
        float twDist = (ndotl + 0.04) * 5.0;
        float twBelt = exp(-(twDist * twDist));
        vec3 coldNight = vec3(0.025, 0.036, 0.072);
        vec3 coldDay = vec3(0.76, 0.88, 1.00);
        vec3 shadedP9 = crustCol * mix(coldNight, coldDay, terminator);
        shadedP9 += vec3(0.18, 0.42, 0.78) * twBelt * 0.22;

        // Polar magnetic aurora arcs (dual-band cyan/emerald shimmer matching Planet 9 magnetic canyons)
        float polarMask = smoothstep(0.48, 0.85, abs(lp.y)) * (1.0 - smoothstep(0.88, 0.99, abs(lp.y)));
        float auroraRibbonA = smoothstep(0.42, 0.80, fbm3(vec3(lp.x * 7.5 + uTime * 0.06, lp.y * 4.0, lp.z * 7.5 - uTime * 0.05)));
        float auroraRibbonB = smoothstep(0.48, 0.86, fbm3(vec3(lp.x * 11.0 - uTime * 0.08, lp.y * 5.2, lp.z * 11.0 + uTime * 0.04)));
        vec3 auroraTint = mix(vec3(0.14, 0.62, 0.98), vec3(0.26, 0.94, 0.86), clamp(fineRime * 0.65 + auroraRibbonB * 0.45, 0.0, 1.0));
        shadedP9 += auroraTint * polarMask * (auroraRibbonA * 0.44 + auroraRibbonB * 0.24);

        // Geothermal caldera magma fissures glowing quietly on the shadowed crust (kept tight to the fracture veins)
        float fissure = 1.0 - smoothstep(0.004, 0.030, abs(fbm3(lp * 4.6 + vec3(5.6, 1.2, 8.9)) - 0.5));
        float emberVein = smoothstep(0.09, 0.32, tex.r - tex.b) * fissure;
        float emberPulse = 0.80 + 0.20 * sin(uTime * 1.45 + cryoRelief * 6.0);
        shadedP9 += vec3(0.96, 0.40, 0.10) * emberVein * emberPulse * 0.92;

        // Cold methane-ice Rayleigh limb glow
        float coldRim = safePow(1.0 - ndotv, 2.85) * (0.30 + 0.70 * smoothstep(-0.35, 0.45, ndotl)) * uGlowStrength;
        shadedP9 = mix(shadedP9, atmosCol * 1.24, clamp(coldRim * 0.76, 0.0, 0.84));
        fragColor = vec4(shadedP9 * ColorModulator.rgb, ColorModulator.a);
        return;
    }
    bool isMoonLike = (uPlanetKind > 1.5 && uPlanetKind < 2.5);
    bool isEarth = (uPlanetKind > 2.5 && uPlanetKind < 3.5);
    bool isGasGiant = (uPlanetKind > 3.5 && !isNinthPlanet);

    float micro = fbm3(lp * 22.0);
    vec3 baseCol = tex.rgb * (0.90 + 0.20 * micro);

    if (isGasGiant) {
        // Turbulent zonal shear bands & subtle swirling storm eddies on gas/ice giants
        float eddy = fbm3(vec3(lp.x * 6.5 + uTime * 0.015, lp.y * 18.0, lp.z * 6.5 - uTime * 0.015));
        float fineBands = 0.5 + 0.5 * sin(lp.y * 42.0 + (eddy - 0.5) * 3.4);
        baseCol *= (0.92 + 0.14 * fineBands);
    } else {
        // Crisp directional crater & ridge shadow relief (strongest near lunar/Mercurian terminator)
        float microDx = fbm3(lp * 24.0 + vec3(0.032, 0.0, 0.0)) - micro;
        float microDy = fbm3(lp * 24.0 + vec3(0.0, 0.032, 0.0)) - micro;
        float termContrast = isMoonLike ? (1.35 - 0.45 * abs(ndotl)) : 1.0;
        float reliefScale = (isMoonLike ? 10.4 : 3.2) * termContrast;
        float relief = clamp((microDx + microDy) * reliefScale, -0.26, 0.26);
        baseCol *= (1.0 + relief * (0.40 + 0.60 * smoothstep(-0.14, 0.58, ndotl)));
    }

    if (isMoonLike) {
        // Airless regolith: Lommel-Seeliger backscatter + a crisp terminator reads like real lunar photography.
        float ls = max(ndotl, 0.0) / max(max(ndotl, 0.0) + max(ndotv, 0.08), 0.12);
        float lunarLight = mix(ls, smoothstep(-0.03, 0.28, ndotl), 0.45);
        vec3 regolith = baseCol * (lunarLight * 1.10 + 0.012);
        float termFade = smoothstep(-0.06, 0.10, ndotl);
        regolith *= mix(0.62, 1.0, termFade);
        fragColor = vec4(regolith * ColorModulator.rgb, ColorModulator.a);
        return;
    }

    // Day / Night Terminator
    float wrapHardness = 0.20;
    float dayLight = smoothstep(-wrapHardness, 0.68, ndotl);
    float nightFill = 0.085;
    vec3 nightTint = isEarth ? vec3(0.035, 0.075, 0.165) : vec3(0.06, 0.07, 0.11);

    vec3 shaded = baseCol * mix(nightTint, vec3(1.06), dayLight);

    // Terminator Atmospheric Scattering (warm horizon band on worlds with atmosphere)
    {
        float twSurf = (ndotl + 0.04) * 5.2;
        float twilight = exp(-(twSurf * twSurf));
        vec3 scatterTint = (uPlanetKind < 0.5)
            ? vec3(1.00, 0.72, 0.28) // Venus amber
            : (uPlanetKind < 1.5 ? vec3(0.95, 0.42, 0.18) // Mars rust
                                 : (isEarth ? vec3(1.00, 0.48, 0.22) : atmosCol * 0.58));
        shaded += scatterTint * twilight * (isEarth ? 0.40 : 0.17);
    }

    // Earth Ocean Specular Reflection + Night-Side Warm Ember / Hearth Clusters on Dark Continents
    if (isEarth) {
        float oceanMask = smoothstep(0.04, 0.20, tex.b - tex.r) * smoothstep(0.0, 0.14, tex.b - tex.g * 0.85);
        vec3 halfVec = safeNormalize(sunDir + Vv, Nv);
        float spec = safePow(max(dot(Nv, halfVec), 0.0), 52.0) * smoothstep(0.0, 0.25, ndotl);
        // Schlick Fresnel: flat sea glitter turns glassy silver toward the limb, exactly like a real ocean.
        float fresSpec = mix(0.35, 1.0, safePow(1.0 - ndotv, 3.0));
        shaded += vec3(1.00, 0.95, 0.82) * spec * oceanMask * fresSpec * 0.82;

        // Subtle warm ancient-hearth / ember clusters twinkling along dark temperate continents
        float landMask = (1.0 - oceanMask) * (1.0 - smoothstep(0.58, 0.82, abs(lp.y)));
        float nightMask = 1.0 - smoothstep(-0.34, 0.08, ndotl);
        float clusterRegion = smoothstep(0.48, 0.76, fbm3(lp * 9.5 + vec3(3.1, 1.7, 5.4)));
        float emberSparks = safePow(noise3(lp * 52.0), 8.2);
        float twinkle = 0.78 + 0.22 * sin(uTime * 2.2 + lp.x * 38.0 + lp.z * 29.0);
        float nightEmbers = landMask * nightMask * clusterRegion * emberSparks * twinkle;
        shaded += mix(vec3(1.00, 0.58, 0.16), vec3(1.00, 0.90, 0.56), emberSparks) * nightEmbers * 1.05;
    }

    // Surface Fresnel Rayleigh / Atmospheric Rim Glow
    if (uGlowStrength > 0.01) {
        float fresnel = safePow(1.0 - ndotv, isEarth ? 2.65 : 2.90);
        float fresnelMask = fresnel * (0.20 + 0.80 * smoothstep(-0.32, 0.45, ndotl));
        shaded = mix(shaded, atmosCol * (isEarth ? 1.22 : 1.15), clamp(fresnelMask * uGlowStrength * 0.68, 0.0, 0.82));
    }

    // Subtle cosmic backlight on far side
    shaded += nightTint * nightFill * 0.45;

    fragColor = vec4(shaded * ColorModulator.rgb, ColorModulator.a);
}
