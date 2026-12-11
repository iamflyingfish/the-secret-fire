#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;

layout(location = 0) out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise1(float x) {
    float i = floor(x);
    float f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(hash12(vec2(i, 7.3)), hash12(vec2(i + 1.0, 7.3)), f);
}

void main() {
    float uTime = TextureMat[0].x;
    float uProgress = TextureMat[0].y;
    float uBrightness = TextureMat[0].z;
    float uSeed = TextureMat[0].w;

    // vTexCoord.x: 0.0 (tail fade end) -> 1.0 (star leading tip)
    // vTexCoord.y: 0.0..1.0 across ribbon width, center at 0.5
    float u = clamp(vTexCoord.x, 0.0, 1.0);
    float v = (vTexCoord.y - 0.5) * 2.0;
    float absV = abs(v);

    // 1. Razor-smooth atmospheric comet trail (zero hard triangle borders)
    float tailGrow = smoothstep(0.0, 0.90, u);
    float headCut = 1.0 - smoothstep(0.92, 1.0, u);
    float radialSigma = mix(9.0, 28.0, u * u);
    float trailCore = exp(-absV * absV * radialSigma) * pow(tailGrow, 2.35) * headCut;
    float trailHaze = exp(-absV * absV * 5.2) * pow(tailGrow, 1.45) * 0.28 * headCut;

    // Subtle organic ionization shimmer & detached micro-sparks inside tail wake
    float shimmer = 0.82 + 0.24 * noise1(u * 24.0 - uTime * 11.0 + uSeed * 19.0);
    float emberBreak = smoothstep(0.58, 0.96, noise1(u * 42.0 - uTime * 8.0 + uSeed * 43.0))
                     * exp(-absV * absV * 14.0) * (1.0 - u) * smoothstep(0.05, 0.35, u) * 0.55;

    // 2. Pinpoint analytical shooting star head near u = 0.92 (no blocky 32x32 square!)
    vec2 headDelta = vec2((u - 0.92) * 8.4, v);
    float rSq = dot(headDelta, headDelta);
    float headPinpoint = exp(-rSq * 68.0) * 1.45;
    float headComa = exp(-rSq * 9.5) * 0.48;

    // Subtle alignment-locked 4-ray diffraction glint (no rotating diagonal square)
    float spikeX = exp(-abs(headDelta.y) * 24.0) * exp(-abs(headDelta.x) * 4.5);
    float spikeY = exp(-abs(headDelta.x) * 24.0) * exp(-abs(headDelta.y) * 5.5);
    float glint = (spikeX * 0.55 + spikeY * 0.38) * smoothstep(0.15, 0.55, sin(uProgress * 3.14159265)) * 0.65;

    float lum = (trailCore * shimmer + trailHaze + emberBreak + headPinpoint + headComa + glint) * uBrightness;

    // Smooth boundary fade to guarantee zero quad border artifacts
    float edgeFade = smoothstep(0.0, 0.08, u) * (1.0 - smoothstep(0.95, 1.0, absV));
    vec4 modCol = ColorModulator * vVertexColor;
    float alpha = clamp(lum * edgeFade * modCol.a, 0.0, 1.0);
    if (alpha < 0.003) {
        discard;
    }

    vec3 emberCopper = vec3(0.94, 0.34, 0.08);
    vec3 goldPlasma  = vec3(1.00, 0.78, 0.30);
    vec3 starWhite   = vec3(1.00, 0.98, 0.92);
    float heat = clamp(headPinpoint * 0.85 + pow(u, 1.6) * exp(-absV * absV * 8.0), 0.0, 1.0);
    vec3 baseCol = mix(emberCopper, goldPlasma, smoothstep(0.08, 0.72, u + emberBreak * 0.4));
    vec3 finalCol = mix(baseCol, starWhite, heat) * modCol.rgb;

    fragColor = vec4(finalCol * alpha, alpha);
}
