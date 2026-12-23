package com.gammazone.client;

import java.util.List;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;

/**
 * 客户端侧“虚拟补光”。
 *
 * <p>不改服务器世界、不放任何光源方块，只在客户端把片区范围内读取到的方块光照等级抬上去，
 * 让原版光照贴图和光影包用各自真实的光照计算把暗处照亮。效果接近在片区里放了柔和光源：
 * 白天有天空光不太受影响，夜晚、室内背光面和光影暗角会明显更清晰；没有全屏后处理，不会重影，也几乎不占额外 GPU。</p>
 */
public final class ClientVirtualLight {
    /** 单个补光片区：世界包围盒（max 为开区间）、形状、目标方块光照等级（1~15）。 */
    public static final class LightZone {
        final double minX, minY, minZ, maxX, maxY, maxZ;
        final int shape;
        /** 片区内统一的方块光等级（1~14，低于白天天空光 15，不会盖过白天光照/丁达尔光效）。 */
        final int level;
        /** 只在外圈做很短的边缘淡出，片区内亮度基本恒定。 */
        final double fade;
        final double cx, cy, cz;
        final double radiusSphere;
        final double radiusXZ;
        final String sig;

        public LightZone(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                         int shape, float gamma) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.shape = shape;
            int lvl = Math.round((gamma - 1.0F) * 4.0F);
            // 峰值封顶 14：白天室外天空光为 15 占主导，虚拟方块光不会压过白天光效/丁达尔光
            this.level = Math.max(1, Math.min(14, lvl));
            double sx = maxX - minX;
            double sy = maxY - minY;
            double sz = maxZ - minZ;
            // 边缘淡出只保留 1~2.5 格，片区内其余体积亮度完全一致
            this.fade = Math.min(2.5D, Math.max(1.0D, Math.min(sx, Math.min(sy, sz)) * 0.08D));
            this.cx = (minX + maxX) * 0.5D;
            this.cy = (minY + maxY) * 0.5D;
            this.cz = (minZ + maxZ) * 0.5D;
            this.radiusSphere = Math.min(sx, Math.min(sy, sz)) * 0.5D;
            this.radiusXZ = Math.min(sx, sz) * 0.5D;
            this.sig = shape + ":" + minX + "," + minY + "," + minZ + "," + maxX + "," + maxY + "," + maxZ
                + ":" + this.level;
        }

        public String sig() {
            return sig;
        }

        boolean intersectsSection(int sx, int sy, int sz) {
            double x0 = sx * 16.0D;
            double y0 = sy * 16.0D;
            double z0 = sz * 16.0D;
            return maxX > x0 && minX < x0 + 16.0D
                && maxY > y0 && minY < y0 + 16.0D
                && maxZ > z0 && minZ < z0 + 16.0D;
        }

        /** 方块中心到片区边界的内部距离；<= 0 表示不在片区内。 */
        private double insideDistance(double px, double py, double pz) {
            if (shape == 1) {
                double dx = px - cx;
                double dy = py - cy;
                double dz = pz - cz;
                return radiusSphere - Math.sqrt(dx * dx + dy * dy + dz * dz);
            } else if (shape == 2) {
                double dx = px - cx;
                double dz = pz - cz;
                double radial = Math.sqrt(dx * dx + dz * dz);
                double wall = radiusXZ - radial;
                double yLo = py - minY;
                double yHi = maxY - py;
                return Math.min(wall, Math.min(yLo, yHi));
            } else {
                double dx = Math.min(px - minX, maxX - px);
                double dy = Math.min(py - minY, maxY - py);
                double dz = Math.min(pz - minZ, maxZ - pz);
                return Math.min(dx, Math.min(dy, dz));
            }
        }

        /**
         * 计算方块处应得的方块光照等级：整个片区体积内（X/Y/Z 三轴）统一为同一个等级，
         * 只在边缘 1~2.5 格做平滑淡出；白天天空光仍占主导，不影响太阳光/丁达尔光效。
         */
        int apply(int bx, int by, int bz, int original) {
            if (level <= original) {
                return original;
            }
            double px = bx + 0.5D;
            double py = by + 0.5D;
            double pz = bz + 0.5D;
            double distInside = insideDistance(px, py, pz);
            if (distInside <= 0.0D) {
                return original;
            }
            if (distInside >= fade) {
                return Math.max(original, level);
            }
            double t = distInside / fade;
            double s = t * t * (3.0D - 2.0D * t);
            int eff = (int) Math.round(level * s);
            return Math.max(original, eff);
        }
    }

    private static final class Snapshot {
        final List<LightZone> zones;
        final int version;

        Snapshot(List<LightZone> zones, int version) {
            this.zones = zones;
            this.version = version;
        }
    }

    private static volatile Snapshot snapshot = new Snapshot(Collections.emptyList(), 0);
    private static volatile int nextVersion = 1;
    private static final ConcurrentLinkedQueue<Long> dirtySections = new ConcurrentLinkedQueue<>();
    private static final java.util.Set<Long> queuedSections = ConcurrentHashMap.newKeySet();
    private static final int MAX_QUEUED = 6000;
    private static final int REMESH_BUDGET_PER_TICK = 10;

    private ClientVirtualLight() {
    }

    public static boolean hasZones() {
        return !snapshot.zones.isEmpty();
    }

    /** 查询/网格构建用：返回方块在该坐标处被虚拟补光后的方块光照等级。 */
    public static int overrideBlockLight(int bx, int by, int bz, int original) {
        List<LightZone> zones = snapshot.zones;
        if (zones.isEmpty()) {
            return original;
        }
        int result = original;
        for (int i = 0, n = zones.size(); i < n; i++) {
            result = zones.get(i).apply(bx, by, bz, result);
        }
        return result;
    }

    public static boolean sectionNeedsOverride(int sx, int sy, int sz) {
        List<LightZone> zones = snapshot.zones;
        if (zones.isEmpty()) {
            return false;
        }
        for (int i = 0, n = zones.size(); i < n; i++) {
            if (zones.get(i).intersectsSection(sx, sy, sz)) {
                return true;
            }
        }
        return false;
    }

    /** 更新补光片区列表；有变化时把新旧片区附近的已加载区块加入重建队列。 */
    public static void setZones(List<LightZone> newZones) {
        List<LightZone> list = (newZones == null || newZones.isEmpty())
            ? Collections.emptyList() : List.copyOf(newZones);
        Snapshot old = snapshot;
        if (sameZones(old.zones, list)) {
            return;
        }
        snapshot = new Snapshot(list, nextVersion++);
        enqueueSections(old.zones);
        enqueueSections(list);
    }

    public static void clear() {
        snapshot = new Snapshot(Collections.emptyList(), nextVersion++);
        dirtySections.clear();
        queuedSections.clear();
    }

    private static boolean sameZones(List<LightZone> a, List<LightZone> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).sig.equals(b.get(i).sig)) {
                return false;
            }
        }
        return true;
    }

    private static void enqueueSections(List<LightZone> zones) {
        if (zones.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        int rd = Math.max(2, mc.options.renderDistance().get()) + 2;
        int playerCx = SectionPos.blockToSectionCoord(mc.player.blockPosition().getX());
        int playerCz = SectionPos.blockToSectionCoord(mc.player.blockPosition().getZ());
        for (LightZone z : zones) {
            int minSx = Math.floorDiv((int) Math.floor(z.minX) - 1, 16);
            int maxSx = Math.floorDiv((int) Math.ceil(z.maxX) + 1, 16);
            int minSy = Math.floorDiv((int) Math.floor(z.minY) - 1, 16);
            int maxSy = Math.floorDiv((int) Math.ceil(z.maxY) + 1, 16);
            int minSz = Math.floorDiv((int) Math.floor(z.minZ) - 1, 16);
            int maxSz = Math.floorDiv((int) Math.ceil(z.maxZ) + 1, 16);
            minSx = Math.max(minSx, playerCx - rd);
            maxSx = Math.min(maxSx, playerCx + rd);
            minSz = Math.max(minSz, playerCz - rd);
            maxSz = Math.min(maxSz, playerCz + rd);
            for (int sx = minSx; sx <= maxSx; sx++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    if (mc.level.getChunkSource().getChunkNow(sx, sz) == null) {
                        continue;
                    }
                    for (int sy = minSy; sy <= maxSy; sy++) {
                        if (queuedSections.size() >= MAX_QUEUED) {
                            return;
                        }
                        long key = SectionPos.asLong(sx, sy, sz);
                        if (queuedSections.add(key)) {
                            dirtySections.add(key);
                        }
                    }
                }
            }
        }
    }

    /** 客户端每 tick 调用：限量标记少量区块重新构建网格，避免一次性卡顿。 */
    public static void drainRemesh(Minecraft mc) {
        if (mc == null || mc.level == null || mc.levelRenderer == null || dirtySections.isEmpty()) {
            return;
        }
        int budget = REMESH_BUDGET_PER_TICK;
        Long key;
        while (budget-- > 0 && (key = dirtySections.poll()) != null) {
            queuedSections.remove(key);
            int sx = SectionPos.x(key);
            int sy = SectionPos.y(key);
            int sz = SectionPos.z(key);
            if (mc.level.getChunkSource().getChunkNow(sx, sz) == null) {
                continue;
            }
            int x0 = sx * 16;
            int y0 = sy * 16;
            int z0 = sz * 16;
            mc.levelRenderer.setBlocksDirty(x0, y0, z0, x0 + 15, y0 + 15, z0 + 15);
        }
    }
}
