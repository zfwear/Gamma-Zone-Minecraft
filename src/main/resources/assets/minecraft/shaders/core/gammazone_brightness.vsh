#version 150

in vec3 Position;
in vec2 UV0;

out vec2 texCoord0;

void main() {
    // Position 直接使用 NDC 坐标（-1 ~ 1），不依赖投影/视图矩阵
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    texCoord0 = UV0;
}
