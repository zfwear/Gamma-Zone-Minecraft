package com.gammazone.client;

import java.util.Collections;
import java.util.List;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaNetwork.ZoneBox;
import com.gammazone.ModItems;
import com.gammazone.item.ZoneRulerItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 片区边界线框渲染（客户端）：服务端在玩家手持片区道具且有权限时下发附近片区的范围数据，
 * 这里以线框形式画出长方体 / 球体 / 圆柱体边界；玩家所在（正在生效）的片区用金色，其余用青色。
 */
public final class ClientZoneOverlay {
    private static final int CIRCLE_SEGMENTS = 32;
    private static volatile List<ZoneBox> boxes = Collections.emptyList();

    private ClientZoneOverlay() {
    }

    public static void setBoxes(List<ZoneBox> newBoxes) {
        boxes = (newBoxes == null || newBoxes.isEmpty()) ? Collections.emptyList() : List.copyOf(newBoxes);
    }

    public static void clear() {
        boxes = Collections.emptyList();
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        List<ZoneBox> list = boxes;
        if (list.isEmpty() || GammaClientConfig.DISABLE_MOD.get() || !GammaClientConfig.SHOW_BOUNDARIES.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        var cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffer.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose last = pose.last();

        double bx = Math.floor(mc.player.getX()) + 0.5D;
        double by = Math.floor(mc.player.getY()) + 0.5D;
        double bz = Math.floor(mc.player.getZ()) + 0.5D;
        for (ZoneBox b : list) {
            boolean inside = playerInside(b, bx, by, bz);
            float r = inside ? 1.0F : 0.30F;
            float g = inside ? 0.82F : 0.88F;
            float bl = inside ? 0.25F : 1.0F;
            drawShape(vc, last, b, r, g, bl, 0.9F);
        }
        buffer.endBatch(RenderType.lines());
        pose.popPose();
    }

    /**
     * 手持片区标尺时，在视线指向的位置（包括悬空空气方块）画一个 1x1x1 的选取框，方便确认选点位置。
     */
    public static void renderRulerTarget(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null || GammaClientConfig.DISABLE_MOD.get()) {
            return;
        }
        boolean holding = mc.player.getMainHandItem().is(ModItems.ZONE_RULER.get())
            || mc.player.getOffhandItem().is(ModItems.ZONE_RULER.get());
        if (!holding) {
            return;
        }
        BlockPos target = ZoneRulerItem.computeTarget(mc.level, mc.player);
        PoseStack pose = event.getPoseStack();
        var cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffer.getBuffer(RenderType.lines());
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        PoseStack.Pose last = pose.last();
        double x0 = target.getX() - 0.002D;
        double y0 = target.getY() - 0.002D;
        double z0 = target.getZ() - 0.002D;
        double x1 = target.getX() + 1.002D;
        double y1 = target.getY() + 1.002D;
        double z1 = target.getZ() + 1.002D;
        float r = 1.0F;
        float g = 0.86F;
        float b = 0.25F;
        float a = 1.0F;
        for (int iy = 0; iy < 2; iy++) {
            double y = iy == 0 ? y0 : y1;
            line(vc, last, x0, y, z0, x1, y, z0, r, g, b, a);
            line(vc, last, x0, y, z1, x1, y, z1, r, g, b, a);
            line(vc, last, x0, y, z0, x0, y, z1, r, g, b, a);
            line(vc, last, x1, y, z0, x1, y, z1, r, g, b, a);
        }
        for (int ix = 0; ix < 2; ix++) {
            double x = ix == 0 ? x0 : x1;
            for (int iz = 0; iz < 2; iz++) {
                double z = iz == 0 ? z0 : z1;
                line(vc, last, x, y0, z, x, y1, z, r, g, b, a);
            }
        }
        buffer.endBatch(RenderType.lines());
        pose.popPose();
    }

    private static boolean playerInside(ZoneBox b, double x, double y, double z) {
        int sx = b.maxX() - b.minX() + 1;
        int sy = b.maxY() - b.minY() + 1;
        int sz = b.maxZ() - b.minZ() + 1;
        if (y < b.minY() || y >= b.maxY() + 1.0D) {
            return false;
        }
        double cx = (b.minX() + b.maxX() + 1) / 2.0D;
        double cz = (b.minZ() + b.maxZ() + 1) / 2.0D;
        switch (b.shape()) {
            case 1: { // SPHERE
                double cy = (b.minY() + b.maxY() + 1) / 2.0D;
                double r = Math.min(sx, Math.min(sy, sz)) / 2.0D;
                double dx = x - cx;
                double dy = y - cy;
                double dz = z - cz;
                return dx * dx + dy * dy + dz * dz <= r * r + 1.0E-9D;
            }
            case 2: { // CYLINDER
                double r = Math.min(sx, sz) / 2.0D;
                double dx = x - cx;
                double dz = z - cz;
                return dx * dx + dz * dz <= r * r + 1.0E-9D;
            }
            default:
                return x >= b.minX() && x < b.maxX() + 1.0D && z >= b.minZ() && z < b.maxZ() + 1.0D;
        }
    }

    private static void drawShape(VertexConsumer vc, PoseStack.Pose pose, ZoneBox b, float r, float g, float bl, float a) {
        double x0 = b.minX();
        double y0 = b.minY();
        double z0 = b.minZ();
        double x1 = b.maxX() + 1.0D;
        double y1 = b.maxY() + 1.0D;
        double z1 = b.maxZ() + 1.0D;
        double cx = (x0 + x1) / 2.0D;
        double cy = (y0 + y1) / 2.0D;
        double cz = (z0 + z1) / 2.0D;
        switch (b.shape()) {
            case 1 -> { // SPHERE：三个正交大圆
                double rad = Math.min(x1 - x0, Math.min(y1 - y0, z1 - z0)) / 2.0D;
                ring(vc, pose, cx, cy, cz, rad, 0, r, g, bl, a); // XY 平面
                ring(vc, pose, cx, cy, cz, rad, 1, r, g, bl, a); // XZ 平面
                ring(vc, pose, cx, cy, cz, rad, 2, r, g, bl, a); // YZ 平面
            }
            case 2 -> { // CYLINDER：上下两个圆 + 4 条竖线
                double rad = Math.min(x1 - x0, z1 - z0) / 2.0D;
                ring(vc, pose, cx, y0, cz, rad, 1, r, g, bl, a);
                ring(vc, pose, cx, y1, cz, rad, 1, r, g, bl, a);
                for (int k = 0; k < 4; k++) {
                    double ang = Math.PI / 4.0D + k * Math.PI / 2.0D;
                    double px = cx + Math.cos(ang) * rad;
                    double pz = cz + Math.sin(ang) * rad;
                    line(vc, pose, px, y0, pz, px, y1, pz, r, g, bl, a);
                }
            }
            default -> { // BOX：12 条棱
                for (int iy = 0; iy < 2; iy++) {
                    double y = iy == 0 ? y0 : y1;
                    line(vc, pose, x0, y, z0, x1, y, z0, r, g, bl, a);
                    line(vc, pose, x0, y, z1, x1, y, z1, r, g, bl, a);
                    line(vc, pose, x0, y, z0, x0, y, z1, r, g, bl, a);
                    line(vc, pose, x1, y, z0, x1, y, z1, r, g, bl, a);
                }
                for (int ix = 0; ix < 2; ix++) {
                    double x = ix == 0 ? x0 : x1;
                    for (int iz = 0; iz < 2; iz++) {
                        double z = iz == 0 ? z0 : z1;
                        line(vc, pose, x, y0, z, x, y1, z, r, g, bl, a);
                    }
                }
            }
        }
    }

    /** 画圆：plane 0=XY、1=XZ、2=YZ。 */
    private static void ring(VertexConsumer vc, PoseStack.Pose pose, double cx, double cy, double cz,
                             double rad, int plane, float r, float g, float bl, float a) {
        double prevX = 0;
        double prevY = 0;
        double prevZ = 0;
        for (int i = 0; i <= CIRCLE_SEGMENTS; i++) {
            double ang = Math.PI * 2.0D * i / CIRCLE_SEGMENTS;
            double c = Math.cos(ang) * rad;
            double s = Math.sin(ang) * rad;
            double x;
            double y;
            double z;
            if (plane == 0) {
                x = cx + c;
                y = cy + s;
                z = cz;
            } else if (plane == 1) {
                x = cx + c;
                y = cy;
                z = cz + s;
            } else {
                x = cx;
                y = cy + c;
                z = cz + s;
            }
            if (i > 0) {
                line(vc, pose, prevX, prevY, prevZ, x, y, z, r, g, bl, a);
            }
            prevX = x;
            prevY = y;
            prevZ = z;
        }
    }

    private static void line(VertexConsumer vc, PoseStack.Pose pose,
                             double x1, double y1, double z1, double x2, double y2, double z2,
                             float r, float g, float b, float a) {
        float nx = (float) (x2 - x1);
        float ny = (float) (y2 - y1);
        float nz = (float) (z2 - z1);
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1.0E-5F) {
            nx /= len;
            ny /= len;
            nz /= len;
        }
        vc.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(r, g, b, a).setNormal(pose, nx, ny, nz);
    }
}
