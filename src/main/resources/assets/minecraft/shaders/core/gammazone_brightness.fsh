#version 150

uniform sampler2D Sampler0;

// 全屏模式（人在片区内 / 个人伽马固定）：直接对整个画面做亮度曲线
uniform float FullGamma;
uniform float FullMode;

// 片区轮廓模式（人在片区外，但镜头里有开启“视野外可见提亮”的片区）：按世界空间射线只处理片区覆盖的像素
uniform float ZoneCount;
uniform float ZoneData[32]; // 4 个片区 * 8 个浮点: minX,minY,minZ,maxX,maxY,maxZ,形状(0盒/1球/2柱),伽马

uniform float CamPosX;
uniform float CamPosY;
uniform float CamPosZ;
uniform float CamLookX;
uniform float CamLookY;
uniform float CamLookZ;
uniform float CamUpX;
uniform float CamUpY;
uniform float CamUpZ;
uniform float CamLeftX;
uniform float CamLeftY;
uniform float CamLeftZ;
uniform float TanHalfFovY;
uniform float Aspect;
uniform float NdcPixelX;
uniform float NdcPixelY;

in vec2 texCoord0;

out vec4 fragColor;

const int MAX_ZONES = 4;

vec3 applyGamma(vec3 c, float gamma) {
    vec3 clamped = clamp(c, 0.0, 1.0);
    if (gamma >= 1.0) {
        // 提亮：只抬升暗部与中低亮度，高光区域几乎不变（按亮度比例缩放保持色相）
        // - 夜晚：暗部和中暗部变清晰，但纯黑/近黑保持黑，不会整屏发灰起雾
        // - 白天：高光只抬升很少，不会过曝刺眼
        float s = clamp((gamma - 1.0) * 0.40, 0.0, 1.5);
        float luma = dot(clamped, vec3(0.2126, 0.7152, 0.0722));
        if (luma < 0.0002) {
            return clamped;
        }
        // 权重集中在低/中亮度：暗角、阴影、夜晚暗处被明显抬升，中高亮度逐渐收敛，高光几乎不动
        float lifted = luma + s * pow(luma, 0.5) * (1.0 - luma) * (1.0 - luma);
        lifted = clamp(lifted, 0.0, 1.0);
        vec3 outColor = clamped * (lifted / luma);
        return clamp(outColor, 0.0, 1.0);
    }
    // 压暗：线性空间乘法曝光
    vec3 lin = pow(clamped, vec3(2.2));
    lin *= pow(clamp(gamma, 0.05, 1.0), 1.5);
    return pow(clamp(lin, 0.0, 1.0), vec3(1.0 / 2.2));
}

bool rayBox(vec3 ro, vec3 rd, vec3 bmin, vec3 bmax) {
    vec3 inv = vec3(
        abs(rd.x) < 1e-6 ? 1e6 : 1.0 / rd.x,
        abs(rd.y) < 1e-6 ? 1e6 : 1.0 / rd.y,
        abs(rd.z) < 1e-6 ? 1e6 : 1.0 / rd.z);
    vec3 t0 = (bmin - ro) * inv;
    vec3 t1 = (bmax - ro) * inv;
    vec3 tmin = min(t0, t1);
    vec3 tmax = max(t0, t1);
    float tn = max(max(tmin.x, tmin.y), tmin.z);
    float tf = min(min(tmax.x, tmax.y), tmax.z);
    return tf >= max(tn, 0.0);
}

bool raySphere(vec3 ro, vec3 rd, vec3 center, float r) {
    vec3 oc = ro - center;
    float b = dot(oc, rd);
    float cc = dot(oc, oc) - r * r;
    float h = b * b - cc;
    if (h < 0.0) {
        return false;
    }
    return -b + sqrt(h) >= 0.0;
}

bool rayCylinder(vec3 ro, vec3 rd, vec3 center, float r, float ymin, float ymax) {
    vec2 o = ro.xz - center.xz;
    vec2 d = rd.xz;
    float a = dot(d, d);
    if (a < 1e-8) {
        if (dot(o, o) > r * r) {
            return false;
        }
        if (abs(rd.y) < 1e-6) {
            return ro.y >= ymin && ro.y <= ymax;
        }
        float ta = (ymin - ro.y) / rd.y;
        float tb = (ymax - ro.y) / rd.y;
        float enter = max(min(ta, tb), 0.0);
        float exitT = max(ta, tb);
        return exitT >= enter;
    }
    float b = dot(o, d);
    float cc = dot(o, o) - r * r;
    float h = b * b - a * cc;
    if (h < 0.0) {
        return false;
    }
    float root = sqrt(h);
    float t1 = (-b - root) / a;
    float t2 = (-b + root) / a;
    if (t2 < 0.0) {
        return false;
    }
    t1 = max(t1, 0.0);
    float y1 = ro.y + rd.y * t1;
    float y2 = ro.y + rd.y * t2;
    float lo = min(y1, y2);
    float hi = max(y1, y2);
    return hi >= ymin && lo <= ymax;
}

float zoneHitGamma(vec3 ro, vec3 rd) {
    int count = int(ZoneCount + 0.5);
    for (int z = 0; z < MAX_ZONES; z++) {
        if (z >= count) {
            break;
        }
        int b = z * 8;
        vec3 bmin = vec3(ZoneData[b], ZoneData[b + 1], ZoneData[b + 2]);
        vec3 bmax = vec3(ZoneData[b + 3], ZoneData[b + 4], ZoneData[b + 5]);
        float shape = ZoneData[b + 6];
        float gamma = ZoneData[b + 7];
        bool hit;
        if (shape < 0.5) {
            hit = rayBox(ro, rd, bmin, bmax);
        } else if (shape < 1.5) {
            vec3 c = (bmin + bmax) * 0.5;
            float r = min(min(bmax.x - bmin.x, bmax.y - bmin.y), bmax.z - bmin.z) * 0.5;
            hit = raySphere(ro, rd, c, r);
        } else {
            vec3 c = (bmin + bmax) * 0.5;
            float r = min(bmax.x - bmin.x, bmax.z - bmin.z) * 0.5;
            hit = rayCylinder(ro, rd, c, r, bmin.y, bmax.y);
        }
        if (hit) {
            return gamma;
        }
    }
    return 1.0;
}

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    vec3 rgb = color.rgb;

    if (FullMode > 0.5) {
        rgb = applyGamma(rgb, FullGamma);
        fragColor = vec4(rgb, color.a);
        return;
    }

    if (ZoneCount > 0.5) {
        vec3 ro = vec3(CamPosX, CamPosY, CamPosZ);
        vec3 look = vec3(CamLookX, CamLookY, CamLookZ);
        vec3 up = vec3(CamUpX, CamUpY, CamUpZ);
        vec3 left = vec3(CamLeftX, CamLeftY, CamLeftZ);
        vec2 ndc = texCoord0 * 2.0 - 1.0;
        float sum = 0.0;
        // 2x2 超采样：射线命中的伽马平均后自然形成柔和轮廓边缘
        for (int sy = 0; sy < 2; sy++) {
            for (int sx = 0; sx < 2; sx++) {
                vec2 off = vec2((float(sx) - 0.5) * NdcPixelX, (float(sy) - 0.5) * NdcPixelY) * 0.5;
                vec2 n = ndc + off;
                vec3 dir = normalize(look - left * (n.x * Aspect * TanHalfFovY) + up * (n.y * TanHalfFovY));
                sum += zoneHitGamma(ro, dir);
            }
        }
        rgb = applyGamma(rgb, sum * 0.25);
    }

    fragColor = vec4(rgb, color.a);
}
