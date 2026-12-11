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
    float a = 0.5;
    for (int i = 0; i < 3; i++) {
        s += a * noise2(p);
        p = p * 2.13 + vec2(11.3, 5.9);
        a *= 0.48;
    }
    return s;
}

float safeAtan2(float y, float x) {
    return atan(y, abs(x) < 1e-5 ? (x < 0.0 ? -1e-5 : 1e-5) : x);
}

void main() {
    float uTime = TextureMat[0].x;
    float uMode = TextureMat[0].y; // 0:SolarCorona, 1:VolumetricNebulaSheet, 2:SoftEmber/Spark
    float uIntensity = TextureMat[0].z;

    vec2 centered = (vTexCoord - 0.5) * 2.0;
    float r = length(centered);

    // Mode 0: Solar Corona + Rotating Magnetic Streamers + Prominence Needles
    if (uMode < 0.5) {
        if (r > 1.0) {
            discard;
        }
        float angle = safeAtan2(centered.y, centered.x);
        float s1 = noise2(vec2(cos(angle * 3.0 + uTime * 0.18), sin(angle * 3.0 + uTime * 0.18)) * 2.5 + vec2(r * 2.0 - uTime * 0.28));
        float s2 = noise2(vec2(cos(angle * 7.0 - uTime * 0.25), sin(angle * 7.0 - uTime * 0.25)) * 3.2 + vec2(r * 3.2 - uTime * 0.35));
        float prominence = pow(max(abs(cos(angle * 5.0 + uTime * 0.14 + s1 * 1.4)), 1e-4), 4.0) * exp(-r * 3.4) * 0.42;

        float corona = exp(-r * 3.1) * 0.44 + exp(-r * 6.5) * 0.22;
        float streamers = pow(max(clamp(0.42 + 0.58 * (s1 * 0.65 + s2 * 0.35), 0.0, 1.0), 1e-4), 1.55) * exp(-r * 2.5);
        float edgeMask = 1.0 - smoothstep(0.38, 1.0, r);
        // Keep central photosphere clear so sunspots & convection cells remain crisp instead of bleaching white
        float limbHollow = mix(0.24, 1.0, smoothstep(0.12, 0.40, r));

        // Delicate primary 4-ray + subtle diagonal 45-deg optical diffraction needles
        float diagX = (centered.x + centered.y) * 0.7071;
        float diagY = (centered.x - centered.y) * 0.7071;
        float crossRays = (exp(-abs(centered.x) * 32.0) * exp(-abs(centered.y) * 3.0)
                         + exp(-abs(centered.y) * 32.0) * exp(-abs(centered.x) * 3.0)) * 0.32
                        + (exp(-abs(diagX) * 44.0) * exp(-abs(diagY) * 4.5)
                         + exp(-abs(diagY) * 44.0) * exp(-abs(diagX) * 4.5)) * 0.12;

        float lum = (corona + streamers * 0.48 + prominence + crossRays) * limbHollow * edgeMask * uIntensity;
        vec3 col = mix(vec3(0.98, 0.46, 0.10), vec3(1.00, 0.88, 0.58), exp(-r * 2.4)) * ColorModulator.rgb;
        float alpha = clamp(lum * ColorModulator.a, 0.0, 1.0);
        fragColor = vec4(col * alpha, alpha);
        return;
    }

    // Mode 1: Volumetric Nebula / Milky Way Sheet with Silky Curl & Embedded Dust Glints
    if (uMode < 1.5) {
        vec4 tex = texture(Sampler0, vTexCoord);
        float warp = fbm2(centered * 2.1 + vec2(uTime * 0.11, -uTime * 0.08));
        float filament = fbm2(centered * 4.8 + vec2(warp * 1.2 - uTime * 0.06, -warp * 1.1));
        float radialFade = 1.0 - smoothstep(0.10, 0.98, r + (warp - 0.5) * 0.32);
        float lum = radialFade * tex.a * (0.56 + 0.46 * warp + 0.28 * filament) * uIntensity;
        if (lum < 0.005) {
            discard;
        }
        vec3 col = tex.rgb * ColorModulator.rgb * vVertexColor.rgb * lum * (0.86 + 0.28 * filament);
        float alpha = clamp(lum * ColorModulator.a * vVertexColor.a, 0.0, 1.0);
        fragColor = vec4(col, alpha);
        return;
    }

    // Mode 2: Soft Luminous Particle / Reentry Streak with Crisp Hot Core
    vec4 vCol = vVertexColor * ColorModulator;
    float edgeMask = (1.0 - smoothstep(0.15, 1.0, abs(centered.x))) * (1.0 - smoothstep(0.05, 1.0, abs(centered.y)));
    float r2 = dot(centered, centered);
    float softDot = exp(-r2 * 3.8);
    float hotPin = exp(-r2 * 16.0) * 0.55;
    float alpha = clamp((softDot + hotPin) * edgeMask * vCol.a * uIntensity, 0.0, 1.0);
    if (alpha < 0.004) {
        discard;
    }
    vec3 sparkCol = mix(vCol.rgb, vec3(1.0, 0.98, 0.90), clamp(hotPin * 0.9, 0.0, 1.0));
    fragColor = vec4(sparkCol * alpha, alpha);
}
