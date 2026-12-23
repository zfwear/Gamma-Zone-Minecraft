package com.gammazone.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端每帧捕获的镜头信息：视锥（判断片区是否在视野内）、相机位置、镜头朝向基向量、垂直 FOV 与宽高比。
 * 用于光影模式的“片区空间亮度”射线判定：只提亮屏幕中属于片区范围的那部分像素。
 */
public final class ClientVisibleZones {
    private static volatile Frustum frustum;
    private static volatile Vec3 cameraPos = Vec3.ZERO;
    private static volatile float lookX = 0.0F, lookY = 0.0F, lookZ = -1.0F;
    private static volatile float upX = 0.0F, upY = 1.0F, upZ = 0.0F;
    private static volatile float leftX = 1.0F, leftY = 0.0F, leftZ = 0.0F;
    private static volatile float tanHalfFovY = 0.7F;
    private static volatile float aspect = 1.777F;

    private ClientVisibleZones() {
    }

    public static void update(Frustum f, Vec3 cam) {
        frustum = f;
        cameraPos = cam == null ? Vec3.ZERO : cam;
    }

    public static void updateCamera(float lx, float ly, float lz, float ux, float uy, float uz,
                                    float ox, float oy, float oz, float tanHalf, float asp) {
        lookX = lx;
        lookY = ly;
        lookZ = lz;
        upX = ux;
        upY = uy;
        upZ = uz;
        leftX = ox;
        leftY = oy;
        leftZ = oz;
        tanHalfFovY = tanHalf > 1.0E-4F ? tanHalf : 0.7F;
        aspect = asp > 1.0E-4F ? asp : 1.777F;
    }

    public static void clear() {
        frustum = null;
        cameraPos = Vec3.ZERO;
    }

    /** 片区包围盒是否在镜头视锥内，且距离不超过客户端渲染距离（“在视角里渲染了”）。 */
    public static boolean isZoneVisible(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return false;
        }
        Frustum f = frustum;
        if (f == null) {
            return false;
        }
        AABB box = new AABB(minX, minY, minZ, maxX + 1.0D, maxY + 1.0D, maxZ + 1.0D);
        Vec3 cam = cameraPos;
        int chunks = Math.max(2, mc.options.renderDistance().get());
        double maxDist = chunks * 16.0D + 16.0D;
        if (box.distanceToSqr(cam) > maxDist * maxDist) {
            return false;
        }
        return f.isVisible(box);
    }

    public static Vec3 getCameraPos() {
        return cameraPos;
    }

    public static float getLookX() {
        return lookX;
    }

    public static float getLookY() {
        return lookY;
    }

    public static float getLookZ() {
        return lookZ;
    }

    public static float getUpX() {
        return upX;
    }

    public static float getUpY() {
        return upY;
    }

    public static float getUpZ() {
        return upZ;
    }

    public static float getLeftX() {
        return leftX;
    }

    public static float getLeftY() {
        return leftY;
    }

    public static float getLeftZ() {
        return leftZ;
    }

    public static float getTanHalfFovY() {
        return tanHalfFovY;
    }

    public static float getAspect() {
        return aspect;
    }
}
