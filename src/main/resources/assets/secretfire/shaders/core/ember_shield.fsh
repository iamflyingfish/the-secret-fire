#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in vec4 vVertexColor;
layout(location = 2) in vec3 vLocalPos;
layout(location = 3) in vec3 vNormalView;
layout(location = 4) in vec3 vPosView;

layout(location = 0) out vec4 fragColor;

vec3 safeNormalize(vec3 v, vec3 fallback) {
    float len = length(v);
    return len > 1e-5 ? (v / len) : fallback;
}

void main() {
    float uTime = TextureMat[0].x;
    float uMode = TextureMat[0].y;      // 0:ThirdPersonDome, 1:SwirlArc, 2:ShockRing, 3:CrownBeam, 4:FirstPersonRim
    float uRadius = max(TextureMat[0].z, 0.1);
    float uImpactAge = clamp(TextureMat[0].w, 0.0, 1.0);

    vec4 modCol = ColorModulator * vVertexColor;

    // Modes 0 & 4: Translucent golden-ivory Fresnel protective dome (BlendFunction.LIGHTNING = SRC_ALPHA, ONE -> output NON-premultiplied tint)
    if (uMode < 0.5 || uMode > 3.5) {
        bool firstPerson = uMode > 3.5;
        vec3 Nv = safeNormalize(vNormalView, vec3(0.0, 1.0, 0.0));
        vec3 Vv = safeNormalize(-vPosView, vec3(0.0, 0.0, 1.0));
        float ndotv = clamp(abs(dot(Nv, Vv)), 0.0, 1.0);

        // Keep first-person center clear for aiming while framing the screen edge gently
        if (firstPerson && ndotv > 0.52) {
            discard;
        }

        float localY = vLocalPos.y * uRadius;
        float bottomFade = smoothstep(-1.08, -0.32, localY);

        vec3 n = safeNormalize(vLocalPos, vec3(0.0, 1.0, 0.0));
        vec3 qn = floor(n * 20.0) / 20.0;
        float cellHash = fract(sin(dot(qn, vec3(12.9898, 78.233, 37.719))) * 43758.5453);

        // Monotonic (non-reversed) Fresnel rim + quantized energy lattice wave
        float fresnel = pow(clamp(1.0 - ndotv, 0.0, 1.0), firstPerson ? 2.4 : 1.75);
        float rimBand = 1.0 - smoothstep(0.08, firstPerson ? 0.52 : 0.78, ndotv);
        float wardSweep = 0.5 + 0.5 * sin(qn.y * 11.0 - uTime * 3.4 + cellHash * 6.28318);
        float lattice = floor((0.35 + 0.65 * wardSweep) * 4.0) / 4.0;

        // Diamond ember interference: diagonal pixel lattice that only reads along the silhouette.
        vec2 diamondCell = floor((n.xz + n.yy) * 13.0);
        float diamondHash = fract(sin(dot(diamondCell, vec2(41.31, 289.17))) * 15873.71);
        float diamondBands = step(0.86, diamondHash);
        float diamondRim = diamondBands * rimBand * (0.42 + 0.58 * sin(uTime * 2.3 + diamondHash * 6.28318));

        float impactRipple = 0.0;
        if (uImpactAge > 0.005) {
            vec3 impDir = safeNormalize(ModelOffset, vec3(0.0, 1.0, 0.0));
            float impAng = acos(clamp(dot(qn, impDir), -1.0, 1.0));
            float ringRadius = (1.0 - uImpactAge) * 1.55;
            float ringDelta = (impAng - ringRadius) * 10.0;
            float ringBand = exp(-(ringDelta * ringDelta));
            // Second, tight inner ring trails the main shock so the hit reads as a warm double pulse.
            float innerRadius = ringRadius - 0.24;
            float innerDelta = (impAng - innerRadius) * 16.0;
            float innerRing = exp(-(innerDelta * innerDelta)) * 0.55;
            float contactCap = exp(-impAng * 4.8) * uImpactAge * 0.45;
            impactRipple = (ringBand * uImpactAge + innerRing * uImpactAge + contactCap);
        }

        float baseIntensity = firstPerson
            ? (fresnel * 0.34 * (0.75 + 0.25 * lattice) + impactRipple * 0.45 * rimBand + diamondRim * 0.22)
            : (0.09 + 0.07 * lattice + fresnel * 0.48 + rimBand * 0.14 * lattice + impactRipple * 0.62 + diamondRim * 0.30);

        float maxAlpha = firstPerson
            ? (uImpactAge > 0.005 ? 0.55 : 0.36)
            : (uImpactAge > 0.005 ? 0.85 : 0.68);
        float alpha = clamp(baseIntensity * bottomFade * ColorModulator.a, 0.0, maxAlpha);
        if (alpha < 0.005) {
            discard;
        }

        // Rich burnished gold on face curving up to bright ivory-gold along Fresnel silhouette
        vec3 deepAmber = ColorModulator.rgb * vec3(0.96, 0.68, 0.22);
        vec3 brightIvory = mix(ColorModulator.rgb, vec3(1.00, 0.97, 0.84), 0.55);
        vec3 tint = mix(deepAmber, brightIvory, clamp(fresnel * 0.85 + rimBand * 0.25, 0.0, 1.0));
        tint = mix(tint, vec3(1.00, 0.99, 0.92), clamp(impactRipple * 1.2, 0.0, 1.0));
        // Diamond lattice glints burn a touch hotter than the ivory rim
        tint = mix(tint, vec3(1.00, 0.94, 0.74), clamp(diamondRim * 1.4, 0.0, 1.0));
        fragColor = vec4(tint, alpha);
        return;
    }

    // Modes 1..3: Orbital Energy Arcs, Horizontal Shock/Ground Rings & Opening Crown Gleam
    vec4 tex = texture(Sampler0, vTexCoord);
    float travelShimmer = uMode < 1.5
        ? (0.76 + 0.24 * sin(vTexCoord.x * 12.56637 - uTime * 4.2))
        : 1.0;
    float alpha = clamp(tex.a * modCol.a * travelShimmer, 0.0, 1.0);
    if (alpha < 0.004) {
        discard;
    }
    vec3 col = tex.rgb * modCol.rgb * (0.95 + 0.22 * travelShimmer);
    fragColor = vec4(col, alpha);
}
