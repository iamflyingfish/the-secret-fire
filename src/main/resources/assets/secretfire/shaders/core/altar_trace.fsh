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
    float uPulse = clamp(TextureMat[0].y, 0.0, 1.0);
    float uTileSeed = TextureMat[0].z;

    // 16x16 voxel-aligned pixel grid (no smooth circles or neon lines)
    vec2 cell = floor(vTexCoord * 16.0);
    vec2 qUv = cell / 16.0;

    float h = hash21(cell + vec2(uTileSeed * 13.7, uTileSeed * 7.3));
    float hAlt = hash21(floor(cell * 0.5) + vec2(uTileSeed * 3.1, 5.9));

    // Faint soot & broken hearth-mark pattern aligned to block edge
    float edgeMask = step(1.0, cell.x) * step(cell.x, 14.0) * step(1.0, cell.y) * step(cell.y, 14.0);
    float sootSpeck = step(0.62, hAlt) * step(0.45, h) * edgeMask;

    // Dying ember flecks pulsing slowly like cooled memory in stone
    float emberBreath = 0.55 + 0.45 * sin(uTime * 1.45 + h * 6.2831);
    float emberSeed = step(0.84, h) * edgeMask;
    float hotFleck = step(0.93, h) * edgeMask;

    vec3 sootCol = vec3(0.11, 0.09, 0.09);
    vec3 emberCol = vec3(0.82, 0.39, 0.14);
    vec3 goldCol = vec3(0.95, 0.71, 0.29);

    vec3 outCol = mix(sootCol, emberCol * (0.7 + 0.4 * emberBreath), emberSeed);
    outCol = mix(outCol, goldCol * (0.85 + 0.35 * emberBreath), hotFleck);

    float alpha = (sootSpeck * 0.24 + emberSeed * (0.28 + 0.22 * emberBreath) + hotFleck * 0.22)
            * uPulse
            * ColorModulator.a
            * vVertexColor.a;

    if (alpha <= 0.01) {
        discard;
    }

    fragColor = vec4(outCol * ColorModulator.rgb * vVertexColor.rgb, clamp(alpha, 0.0, 0.72));
}
