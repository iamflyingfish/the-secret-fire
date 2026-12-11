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
layout(location = 3) out vec2 vTexCoord;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    vLocalPos = Position;
    vec3 rawNormal = mat3(ModelViewMat) * (length(Position) > 1e-5 ? Position : vec3(0.0, 1.0, 0.0));
    vNormalView = length(rawNormal) > 1e-5 ? normalize(rawNormal) : vec3(0.0, 1.0, 0.0);
    vPosView = viewPos.xyz;
    vTexCoord = UV0;
}
