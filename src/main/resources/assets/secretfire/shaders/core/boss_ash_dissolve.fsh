#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexPerFaceColorBack;
layout(location = 3) in vec4 vertexPerFaceColorFront;
layout(location = 4) in vec4 lightMapColor;
layout(location = 5) in vec4 overlayColor;
layout(location = 6) in vec2 texCoord0;
layout(location = 7) in float vDissolveProgress;

layout(location = 0) out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(127.1, 311.7));
    p += dot(p, p + 34.53);
    return fract(p.x * p.y);
}

void main() {
    vec4 texColor = texture(Sampler0, texCoord0);
    if (texColor.a < 0.1) {
        discard;
    }

    vec4 faceVertexColor = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
    vec4 litColor = texColor * faceVertexColor * ColorModulator;
    litColor.rgb = mix(overlayColor.rgb, litColor.rgb, overlayColor.a);
    litColor *= lightMapColor;

    float progress = clamp(vDissolveProgress, 0.0, 1.0);
    if (progress > 0.001) {
        // Strict 16x16 pixel-art grid quantization within each 64x64 texture quadrant (4x4 = 16x16 blocks per tile)
        vec2 clampedUv = clamp(texCoord0, vec2(0.0), vec2(0.9999));
        vec2 cell16 = floor(clampedUv * 64.0);
        vec2 tileIdx = floor(clampedUv * 4.0);
        vec2 localCell = (cell16 - tileIdx * 16.0 + 0.5) / 16.0;

        // Extremities-to-center gradient: outer edges of each limb/plate dissolve first, core center dissolves last
        float radialEdge = clamp(length(localCell - vec2(0.5)) * 1.38, 0.0, 1.0);
        float isCoreTile = step(0.48, clampedUv.x) * step(0.48, clampedUv.y);
        float hCell = hash21(cell16);
        float hCoarse = hash21(floor(cell16 * 0.5) + vec2(19.7, 7.3));

        float cellThresh = clamp(
                (1.0 - radialEdge * 0.50) * 0.54
                + hCell * 0.28
                + hCoarse * 0.10
                + isCoreTile * 0.14,
                0.02,
                0.97
        );

        // Edge-band dissolve: at progress == 0 the cut sits below every cell, so no stray ember specks remain.
        float edge = 0.09;
        float cut = progress * (1.0 + edge) - edge;

        float margin = cellThresh - cut;
        if (margin < 0.0) {
            discard;
        }

        // Thin dissolve frontier: dying ember (#B84A14) cooling into dark basalt ash (#4A4A52)
        vec3 dyingEmber = vec3(0.910, 0.478, 0.141); // #E87A24 molten frontier
        vec3 coolingEmber = vec3(0.722, 0.290, 0.078); // #B84A14
        vec3 basaltAsh  = vec3(0.290, 0.290, 0.322); // #4A4A52
        vec3 deepAsh    = vec3(0.180, 0.180, 0.204); // #2E2E34

        if (margin < 0.11) {
            float band = clamp(margin / 0.11, 0.0, 1.0);
            float qBand = floor(band * 4.0) / 4.0;
            // Pre-char armor into dark basalt ash (#4A4A52) ahead of the erosion line
            vec3 ashSurface = mix(deepAsh, basaltAsh, hCell);
            litColor.rgb = mix(ashSurface, litColor.rgb, smoothstep(0.25, 1.0, qBand));

            // Razor-thin 16x16 pixel erosion border (margin < 0.028): faint dying ember (#B84A14) cooling to ash (#4A4A52)
            if (margin < 0.028) {
                float emberPulse = step(0.42, hCell + (0.028 - margin) * 10.0);
                float heatRamp = 1.0 - margin / 0.028;
                vec3 rimCol = mix(coolingEmber, dyingEmber, heatRamp * 0.85);
                rimCol = mix(basaltAsh, rimCol, clamp(emberPulse + heatRamp * 0.45, 0.0, 1.0));
                litColor.rgb = mix(litColor.rgb, rimCol, 0.88);
            }
        }
    }

    litColor.a = 1.0;
    fragColor = apply_fog(
            litColor,
            sphericalVertexDistance,
            cylindricalVertexDistance,
            FogEnvironmentalStart,
            FogEnvironmentalEnd,
            FogRenderDistanceStart,
            FogRenderDistanceEnd,
            FogColor
    );
}
