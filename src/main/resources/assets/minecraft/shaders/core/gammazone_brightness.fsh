#version 150

uniform sampler2D Sampler0;
uniform float Gamma;

in vec2 texCoord0;

out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    vec3 rgb = clamp(color.rgb, 0.0, 1.0);
    // 伽马曲线：Gamma > 1 时指数 1/Gamma < 1 提亮（保留黑位与高光）；Gamma < 1 时压暗
    float exponent = 1.0 / clamp(Gamma, 0.05, 20.0);
    rgb = pow(rgb, vec3(exponent));
    fragColor = vec4(rgb, color.a);
}
