#version 150

uniform sampler2D Sampler0;
uniform float Exposure;
uniform float Contrast;
uniform float Saturation;
uniform float Vibrance;
uniform float Temperature;
uniform float Strength;

in vec2 texCoord0;
out vec4 fragColor;

void main() {
    vec4 src = texture(Sampler0, texCoord0);
    vec3 original = clamp(src.rgb, 0.0, 1.0);
    vec3 c = original;

    // 色温：暖色提红压蓝，冷色相反
    float warm = clamp(Temperature, -1.0, 1.0);
    c.r *= 1.0 + 0.22 * warm;
    c.b *= 1.0 - 0.22 * warm;
    c.g *= 1.0 + 0.03 * warm;

    // 曝光补偿（EV）
    float gain = exp2(clamp(Exposure, -1.0, 1.0));
    c *= gain;

    // 软肩高光压缩：避免提亮后直接死白
    c = c / (1.0 + max(c - 0.85, 0.0) * 0.9);

    // 对比度（以 0.5 中灰为轴）
    c = (c - 0.5) * clamp(Contrast, 0.5, 1.5) + 0.5;

    // 饱和度与鲜艳度（鲜艳度对低饱和像素提升更多）
    float luma = dot(clamp(c, 0.0, 1.0), vec3(0.2126, 0.7152, 0.0722));
    vec3 clamped = clamp(c, 0.0, 1.0);
    float mx = max(clamped.r, max(clamped.g, clamped.b));
    float mn = min(clamped.r, min(clamped.g, clamped.b));
    float satNow = mx > 1.0E-5 ? (mx - mn) / mx : 0.0;
    float sat = clamp(Saturation, 0.0, 2.0) + clamp(Vibrance, 0.0, 1.0) * (1.0 - satNow) * 0.9;
    c = mix(vec3(luma), c, sat);

    c = clamp(c, 0.0, 1.0);
    vec3 outColor = mix(original, c, clamp(Strength, 0.0, 1.0));
    fragColor = vec4(outColor, src.a);
}
