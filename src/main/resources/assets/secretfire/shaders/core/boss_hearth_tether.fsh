#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;

layout(location = 0) out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.53);
    return fract(p.x * p.y);
}

void main() {
    float uTime = TextureMat[0].x;

    // Quantize UVs onto a strict 16x16 per-block voxel pixel grid
    // UV.x = distance along the tether in blocks (repeats 16 pixels per block)
    // UV.y = across ribbon width (0..1 -> 16 pixels across)
    float uBlock = vTexCoord.x;
    float vAcross = clamp(vTexCoord.y, 0.0, 0.9999);

    // Energy flows from the hearth / monolith anchor (uBlock = max) into the boss's chest core (uBlock = 0)
    float flowU = uBlock + uTime * 2.25;
    float pixelX = floor(flowU * 16.0);
    float pixelY = floor(vAcross * 16.0);
    vec2 cell = vec2(pixelX, pixelY);

    float tickBucket = floor(uTime * 10.0);
    float hCell = hash21(cell + vec2(tickBucket * 0.31, 11.7));
    float hCoarse = hash21(floor(cell * 0.5) + vec2(5.3, tickBucket * 0.17));

    // Distance from ribbon centerline (0 at center, 1 at outer edge), snapped to 16-pixel steps
    float centerDist = abs((pixelY + 0.5) / 16.0 - 0.5) * 2.0;

    // Pixelated voxel chain silhouette: discard outer border pixels unevenly so it reads as 16x16 ember links
    float chainLinkMask = step(centerDist, 0.58 + 0.28 * step(0.36, hCoarse));
    float gapMask = step(0.16, hCell + (1.0 - centerDist) * 0.45);
    float mask = chainLinkMask * gapMask;
    if (mask < 0.5) {
        discard;
    }

    // Palette: Dark Basalt Ash (#4A4A52), Dying Ember (#B84A14), Warm Core Pulse (#E87A24)
    vec3 basaltAsh = vec3(0.290, 0.290, 0.322);
    vec3 dyingEmber = vec3(0.722, 0.290, 0.078);
    vec3 corePulse = vec3(0.910, 0.478, 0.141);

    // Traveling 16x16 energy pulse wave toward chest core
    float pulseWave = 0.5 + 0.5 * sin(uBlock * 2.4 + uTime * 5.5);
    float heat = clamp((1.0 - centerDist * 0.85) * 0.65 + hCell * 0.25 + pulseWave * 0.25, 0.0, 1.0);
    heat = floor(heat * 4.0 + 0.5) / 4.0;

    vec3 col = mix(basaltAsh, dyingEmber, clamp(heat * 1.25, 0.0, 1.0));
    float innerCore = step(centerDist, 0.28) * step(0.55, heat + pulseWave * 0.25);
    col = mix(col, corePulse, innerCore * 0.75);

    // Bright core-link glint riding the energy wave toward the chest
    float linkGlint = step(0.90, pulseWave) * step(centerDist, 0.42) * (0.55 + 0.45 * hCell);
    col = mix(col, vec3(1.00, 0.86, 0.52), clamp(linkGlint, 0.0, 0.80));

    float alpha = clamp((0.52 + 0.40 * heat + linkGlint * 0.15) * vVertexColor.a * ColorModulator.a, 0.0, 0.94);
    if (alpha < 0.02) {
        discard;
    }

    fragColor = vec4(col * vVertexColor.rgb * ColorModulator.rgb, alpha);
}
