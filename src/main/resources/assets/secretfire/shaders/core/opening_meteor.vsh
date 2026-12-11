#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out vec3 vLocalPos;
layout(location = 1) out vec3 vNormalView;
layout(location = 2) out vec3 vPosView;
layout(location = 3) out vec2 vFaceUv;
layout(location = 4) out float vCraterHeat;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    vLocalPos = Position;

    vec3 decoded = Color.rgb * 2.0 - 1.0;
    vec3 fallbackN = length(Position) > 1e-4 ? normalize(Position) : vec3(0.0, 1.0, 0.0);
    vec3 localN = length(decoded) > 0.15 ? normalize(decoded) : fallbackN;
    vec3 transformedN = mat3(ModelViewMat) * localN;
    vNormalView = length(transformedN) > 1e-5 ? normalize(transformedN) : vec3(0.0, 1.0, 0.0);

    vPosView = viewPos.xyz;
    vFaceUv = UV0;
    vCraterHeat = clamp(Color.a, 0.0, 1.0);
}
