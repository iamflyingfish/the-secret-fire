#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;
layout(location = 2) in vec3 vLocalPos;

layout(location = 0) out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.53);
    return fract(p.x * p.y);
}

void main() {
    float uTime = TextureMat[0].x;

    // Snap UVs onto a strict 16x16 pixel grid (charred voxel ember arcs, zero smooth neon/laser strips)
    vec2 clampedUv = clamp(vTexCoord, vec2(0.0), vec2(0.9999));
    vec2 qUv = floor(clampedUv * vec2(16.0, 16.0)) / vec2(16.0, 16.0);
    vec2 cell = floor(clampedUv * vec2(16.0, 16.0));

    float uAge = clamp(qUv.x, 0.0, 1.0);
    float vSpan = clamp(qUv.y, 0.0, 1.0);

    // Stepped temporal hash (~12 Hz) so ember sparks crackle on pixel grid boundaries
    float tickBucket = floor(uTime * 12.0);
    float hMain = hash21(cell + vec2(tickBucket * 0.37, 17.3));
    float hCoarse = hash21(floor(cell * 0.5) + vec2(3.1, tickBucket * 0.19));

    // Eroding voxel tail and crisp border mask
    float tailThreshold = 0.14 + (1.0 - uAge) * 0.72;
    float tailSurvival = step(tailThreshold, hMain * 0.65 + uAge * 0.55);
    float edgeMask = step(0.05, vSpan) * step(vSpan, 0.96);

    // Quantized spark heat across 4 discrete brightness steps
    float hotLeading = step(0.68, uAge) * step(0.32, vSpan);
    float emberSeed = step(0.46, hMain + uAge * 0.42 + vSpan * 0.28);
    float coarseBoost = hCoarse > 0.72 ? 0.25 : 0.0;
    float sparkHeat = clamp(emberSeed * (0.35 + 0.65 * uAge) + hotLeading * 0.45 + coarseBoost, 0.0, 1.0);
    sparkHeat = floor(sparkHeat * 4.0 + 0.5) / 4.0;

    // Razor-sharp white-gold leading edge on the freshest pixels of the swing
    float leadingEdge = step(0.932, uAge) * step(0.24, vSpan) * step(vSpan, 0.78);
    // Soften the tail's heat falloff instead of a hard stepped cliff
    float tailFalloff = smoothstep(0.05, 0.62, uAge);

    vec3 ashEdge = vec3(0.08, 0.05, 0.05);
    vec3 emberCore = vec3(1.0, 0.48, 0.08);
    vec3 warmTip = vec3(1.0, 0.90, 0.60);

    vec3 baseCol = mix(ashEdge, emberCore, sparkHeat);
    float tipAccent = step(0.75, vSpan) * step(0.50, sparkHeat) * step(0.38, hMain + uAge * 0.35);
    vec3 finalCol = mix(baseCol, warmTip, tipAccent * (0.45 + 0.55 * uAge));
    finalCol = mix(finalCol, vec3(1.00, 0.97, 0.86), leadingEdge * 0.72);

    float voxelAlpha = (0.30 + 0.62 * sparkHeat + 0.20 * tipAccent + leadingEdge * 0.35) * tailSurvival * edgeMask;
    float fade = clamp(vVertexColor.a * ColorModulator.a, 0.0, 1.0);
    float alpha = clamp(voxelAlpha * fade * (0.20 + 0.80 * uAge) * mix(0.72, 1.0, tailFalloff), 0.0, 0.94);

    if (alpha < 0.015) {
        discard;
    }

    vec3 weaponTint = mix(vec3(1.0), clamp(vVertexColor.rgb, vec3(0.45), vec3(1.20)), 0.45);
    fragColor = vec4(finalCol * weaponTint * ColorModulator.rgb, alpha);
}
