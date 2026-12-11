#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;

layout(location = 0) out vec4 fragColor;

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
    float a = 0.52;
    for (int i = 0; i < 3; i++) {
        s += a * noise2(p);
        p = p * 2.13 + vec2(11.3, 5.9);
        a *= 0.48;
    }
    return s;
}

void main() {
    float uTime = TextureMat[0].x;
    float uLayerKind = TextureMat[0].y;   // 0:OuterAmber, 1:MidGold, 2:InnerWhite, 3:HeartOrb
    float uSpeechPulse = TextureMat[0].z; // >= 1.0
    float uSeed = TextureMat[0].w;

    vec4 modCol = ColorModulator * vVertexColor;

    // Layer 4: Soft Warm Altar Ground-Glow Halo pooling light underneath the levitating Secret Fire
    if (uLayerKind > 3.5) {
        vec2 c = (vTexCoord - 0.5) * 2.0;
        float r = length(c);
        if (r > 1.0) {
            discard;
        }
        float swirl = fbm2(c * 2.6 + vec2(uTime * 0.35, -uTime * 0.28 + uSeed));
        float pool = exp(-r * r * 3.4) * (0.76 + 0.24 * swirl);
        float ringD = (r - 0.44) * 4.6;
        float warmRing = exp(-(ringD * ringD)) * (0.18 + 0.14 * sin(uTime * 3.8 + uSeed));
        float edgeFade = 1.0 - smoothstep(0.58, 1.0, r);
        float lum = (pool + warmRing) * edgeFade * (0.92 + 0.16 * max(uSpeechPulse - 1.0, 0.0));
        float alpha = clamp(lum * modCol.a, 0.0, 0.58);
        if (alpha < 0.004) {
            discard;
        }
        vec3 poolCol = mix(vec3(0.92, 0.38, 0.04), vec3(1.00, 0.86, 0.42), exp(-r * r * 2.4));
        fragColor = vec4(poolCol * modCol.rgb, alpha);
        return;
    }

    // Layer 3: Levitating White-Gold Inner Heart Orb with subtle 4-way sacred star glint
    if (uLayerKind > 2.5) {
        vec4 tex = texture(Sampler0, vTexCoord);
        vec2 c = (vTexCoord - 0.5) * 2.0;
        float r = length(c);
        if (r > 1.0) {
            discard;
        }
        float flicker = 0.90 + 0.10 * sin(uTime * 7.5 + uSeed) * cos(uTime * 11.3);
        float core = exp(-r * r * 7.8);
        float halo = exp(-r * r * 2.5) * 0.68;
        float glint = (exp(-abs(c.x) * 26.0) * exp(-abs(c.y) * 3.4)
                     + exp(-abs(c.y) * 26.0) * exp(-abs(c.x) * 3.4)) * 0.36;
        float edgeFade = 1.0 - smoothstep(0.60, 1.0, r);
        float lum = (tex.a * 0.55 + core + halo + glint) * edgeFade * flicker;
        float alpha = clamp(lum * modCol.a, 0.0, 1.0);
        if (alpha < 0.004) {
            discard;
        }
        vec3 orbCol = mix(vec3(1.00, 0.80, 0.28), vec3(1.00, 0.99, 0.95), clamp(core + tex.a * 0.45, 0.0, 1.0));
        fragColor = vec4(orbCol * modCol.rgb, alpha);
        return;
    }

    // Layers 0..2: Roaring, upward-advecting multi-layered Secret Fire tongues
    // Note: in segmented flame bands, vTexCoord.y = 1 at base -> 0 at tip
    float hNorm = 1.0 - clamp(vTexCoord.y, 0.0, 1.0);
    float scrollSpeed = 1.95 + uLayerKind * 0.50;
    vec2 flowCoord = vec2(vTexCoord.x * 4.2 + uSeed * 1.37, hNorm * 3.5 - uTime * scrollSpeed);
    float turbA = fbm2(flowCoord);
    float turbB = fbm2(flowCoord * 1.95 + vec2(-uTime * 0.68, turbA * 1.40));
    float fineCurl = noise2(flowCoord * 3.8 + vec2(turbB * 1.8, -uTime * 1.2));

    // Progressive heat-shimmer lateral distortion (anchored at base, lively at tips)
    float shimmerWeight = smoothstep(0.05, 0.88, hNorm);
    float uvShiftX = (turbA - 0.5) * (0.08 + 0.19 * shimmerWeight) + (fineCurl - 0.5) * 0.03 * shimmerWeight;
    float uvShiftY = (turbB - 0.5) * 0.055 * shimmerWeight;
    vec2 sampleUv = clamp(vTexCoord + vec2(uvShiftX, uvShiftY), vec2(0.004), vec2(0.996));

    vec4 tex = texture(Sampler0, sampleUv);

    // Procedural teardrop & flame-tongue silhouette mask guarantees crisp organic flame shape
    // with soft base/tip/side fades (prevents hard rectangular clipping regardless of texture state)
    float swayCenter = 0.5 + (turbA - 0.5) * (0.08 + 0.16 * hNorm);
    float distX = abs(vTexCoord.x - swayCenter);
    float layerNarrow = uLayerKind < 0.5 ? 1.0 : (uLayerKind < 1.5 ? 0.84 : 0.68);
    float halfWidth = mix(0.42, 0.04, pow(max(hNorm, 0.0001), 0.72)) * layerNarrow * (0.82 + 0.34 * turbB);
    float radialMask = 1.0 - smoothstep(halfWidth * 0.32, max(halfWidth, 0.02), distX);
    float baseFade = smoothstep(0.02, 0.16, hNorm);
    float tipFade = (1.0 - smoothstep(0.60, 0.96, hNorm - (turbB - 0.5) * 0.16))
            * (1.0 - smoothstep(0.88, 0.99, hNorm));
    float proceduralEnvelope = radialMask * baseFade * tipFade;

    // Blend sampled flame alpha with procedural envelope so both detail and silhouette stay razor-clean
    float combinedMask = proceduralEnvelope * mix(0.35, 1.0, tex.a);
    float lickErode = smoothstep(0.28, 0.96, hNorm) * 0.38;
    float lickCut = clamp((combinedMask * (0.88 + 0.48 * turbB)) - lickErode * (1.0 - turbA * 0.85 - fineCurl * 0.15), 0.0, 1.0);
    float hotRibbon = smoothstep(0.32, 0.90, combinedMask * 0.78 + turbB * 0.40) * (1.0 - hNorm * 0.44);

    // Deep volcanic crimson base stop
    vec3 colOuter = mix(vec3(0.76, 0.14, 0.03), vec3(1.00, 0.72, 0.10), clamp(hotRibbon + (1.0 - hNorm) * 0.38, 0.0, 1.0));

    // Rising ember motes: discrete sparks in a slowly rising cell grid, fading as they climb.
    vec2 moteCell = floor(vec2(vTexCoord.x * 14.0 + uSeed * 3.1, (hNorm * 11.0) - uTime * 2.7));
    float moteRandom = hash12(moteCell + vec2(uSeed * 7.0, 1.7));
    float emberMote = step(0.972, moteRandom) * smoothstep(0.02, 0.32, hNorm) * (1.0 - smoothstep(0.55, 0.95, hNorm));
    vec3 colMid   = mix(vec3(1.00, 0.66, 0.05), vec3(1.00, 0.96, 0.78), clamp(hotRibbon * 0.88 + (1.0 - hNorm) * 0.44, 0.0, 1.0));
    vec3 colInner = mix(vec3(1.00, 0.88, 0.40), vec3(1.00, 0.99, 0.97), clamp(hotRibbon * 0.96 + (1.0 - hNorm) * 0.56, 0.0, 1.0));

    vec3 flameCol = uLayerKind < 0.5
        ? colOuter
        : (uLayerKind < 1.5 ? colMid : colInner);

    // Subtle upward incandescent boost when speaking in Communion
    flameCol *= (1.0 + max(uSpeechPulse - 1.0, 0.0) * 0.45);

    // Ember motes burn bright white-gold inside the bright core and fade toward the flame edge
    flameCol = mix(flameCol, vec3(1.00, 0.90, 0.62), emberMote * 0.60);

    float alpha = clamp(lickCut * modCol.a + emberMote * 0.55 * modCol.a, 0.0, 1.0);
    if (alpha < 0.004) {
        discard;
    }
    fragColor = vec4(flameCol * modCol.rgb, alpha);
}
