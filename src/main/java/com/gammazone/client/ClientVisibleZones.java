package com.gammazone.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端每帧捕获的镜头视锥：用于判断开启了“视野外可见提亮”的片区是否渲染在玩家视野内。
 */
public final class ClientVisibleZones {
    private static volatile Frustum frustum;
    private static volatile Vec3 cameraPos = Vec3.ZERO;

    private ClientVisibleZones() {
    }

    public static void update(Frustum f, Vec3 cam) {
        frustum = f;
        cameraPos = cam == null ? Vec3.ZERO : cam;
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
}
