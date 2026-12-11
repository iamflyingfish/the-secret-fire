#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;

layout(location = 0) out vec2 vTexCoord;
layout(location = 1) out vec4 vVertexColor;
layout(location = 2) out vec3 vLocalPos;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    if (TextureMat[0].y > 2.5) {
        // Place all Dead Earth sky dome layers (modes 3..6) strictly at far sky depth behind terrain.
        // Detect Reverse-Z (near=1, far=0) vs Iris UndoReverseZ standard GL (near=0, far=1) from ProjMat.
        vec4 farProbe = ProjMat * vec4(0.0, 0.0, -10000.0, 1.0);
        float farNdc = farProbe.z / max(abs(farProbe.w), 1e-5);
        float skyDepth = farNdc < 0.5 ? 1.0e-5 : 0.999998;
        gl_Position.z = skyDepth * gl_Position.w;
    }
    vTexCoord = UV0;
    vVertexColor = Color;
    vLocalPos = Position;
}
