package com.gammazone.client;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.core.SectionPos;

/**
 * 客户端侧“虚拟环境光”（虚拟补光 2.0）。
 *
 * <p>不改服务器世界、不放任何光源方块，只在客户端把片区范围内读取到的方块光照等级抬上去，
 * 让原版光照贴图和光影包用各自真实的光照计算把暗处照亮。只改方块光层，天空光/太阳直射/体积光保持不变。</p>
 *
 * <p>2.0 重写重建调度：距离优先队列、按版本戳去重、玩家移动时懒加载附近扇区、每 tick 限量重建；
 * 不再把整片全高区域一次性塞进队列，也不会在队列满时丢弃后面的片区。</p>
 */
public final class ClientVirtualLight {
    /** 单个补光片区：世界包围盒（max 为开区间）、形状、目标方块光照等级（1~15）。 */
    public static final class LightZone {
        final double minX, minY, minZ, maxX, maxY, maxZ;
        final int shape;
        /** 片区内统一的方块光等级（1~15，满级 15 在 MakeUp 下约为满火把光亮度）。 */
        final int level;
        /** 只在外圈做很短的边缘淡出，片区内亮度基本恒定。 */
        final double fade;
        final double cx, cy, cz;
        final double radiusSphere;
        final double radiusXZ;
        final String sig;

        public LightZone(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                         int shape, float gamma, int overrideLevel) {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.shape = shape;
            int lvl = overrideLevel > 0 ? overrideLevel : autoLevelForGamma(gamma);
            this.level = Math.max(1, Math.min(15, lvl));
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

        public int level() {
            return level;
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
         * 只在边缘 1~2.5 格做平滑淡出。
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

    /** 自动补光等级：按伽马换算，伽马 >= 4.75 达到 15（满级）。 */
    public static int autoLevelForGamma(float gamma) {
        if (!(gamma > 1.0F)) {
            return 1;
        }
        int lvl = Math.round((gamma - 1.0F) * 4.0F);
        return Math.max(1, Math.min(15, lvl));
    }

    private static final class Snapshot {
        final List<LightZone> zones;
        final int version;

        Snapshot(List<LightZone> zones, int version) {
            this.zones = zones;
            this.version = version;
        }
    }

    private static final Object LOCK = new Object();
    private static volatile Snapshot snapshot = new Snapshot(Collections.emptyList(), 0);
    private static volatile int nextVersion = 1;

    /** 待重建扇区队列：按与玩家的距离优先（近处先重建）。 */
    private static final PriorityQueue<Long> dirtyQueue = new PriorityQueue<>(Comparator.comparingLong(ClientVirtualLight::distanceKey));
    private static final Set<Long> queued = new HashSet<>();
    /** 每 tick 重建上限；队列里有几千个扇区时也只会按此预算慢慢消耗，不会卡顿。 */
    private static final int REMESH_BUDGET_PER_TICK = 12;
    private static final int MAX_QUEUED = 12000;
    /** 懒加载时每次把玩家附近多少区块范围内的受影响扇区加入队列。 */
    private static final int LAZY_RADIUS_CHUNKS = 8;

    private static volatile int playerSx;
    private static volatile int playerSy;
    private static volatile int playerSz;
    private static long lastPlayerSectionKey = Long.MIN_VALUE;
    private static int lastRenderDistance = -1;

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

    /** 更新补光片区列表；有变化时把新旧片区附近的已加载扇区加入重建队列（近处优先）。 */
    public static void setZones(List<LightZone> newZones) {
        List<LightZone> list = (newZones == null || newZones.isEmpty())
            ? Collections.emptyList() : List.copyOf(newZones);
        Snapshot old = snapshot;
        if (sameZones(old.zones, list)) {
            return;
        }
        snapshot = new Snapshot(list, nextVersion++);
        synchronized (LOCK) {
            enqueueSections(old.zones, Integer.MAX_VALUE);
            enqueueSections(list, Integer.MAX_VALUE);
        }
    }

    public static void clear() {
        snapshot = new Snapshot(Collections.emptyList(), nextVersion++);
        synchronized (LOCK) {
            dirtyQueue.clear();
            queued.clear();
            lastPlayerSectionKey = Long.MIN_VALUE;
            lastRenderDistance = -1;
        }
    }

    /** 当前待重建扇区数量（诊断命令用）。 */
    public static int queuedCount() {
        synchronized (LOCK) {
            return queued.size();
        }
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

    private static long distanceKey(long key) {
        int sx = SectionPos.x(key);
        int sy = SectionPos.y(key);
        int sz = SectionPos.z(key);
        long dx = sx - playerSx;
        long dz = sz - playerSz;
        long dy = sy - playerSy;
        return dx * dx + dz * dz + dy * dy / 2L;
    }

    /** 把与这些片区相交、且在玩家附近的已加载扇区加入重建队列。 */
    private static void enqueueSections(List<LightZone> zones, int radiusOverride) {
        if (zones.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        int rd = Math.max(2, mc.options.renderDistance().get()) + 2;
        int radius = Math.max(2, Math.min(rd, radiusOverride == Integer.MAX_VALUE ? rd : radiusOverride));
        int playerBlockX = mc.player.blockPosition().getX();
        int playerBlockY = mc.player.blockPosition().getY();
        int playerBlockZ = mc.player.blockPosition().getZ();
        playerSx = SectionPos.blockToSectionCoord(playerBlockX);
        playerSy = SectionPos.blockToSectionCoord(playerBlockY);
        playerSz = SectionPos.blockToSectionCoord(playerBlockZ);
        int minSectionY = SectionPos.blockToSectionCoord(mc.level.getMinBuildHeight());
        int maxSectionY = SectionPos.blockToSectionCoord(mc.level.getMaxBuildHeight() - 1);

        outer:
        for (LightZone z : zones) {
            int minSx = Math.max(Math.floorDiv((int) Math.floor(z.minX) - 1, 16), playerSx - radius);
            int maxSx = Math.min(Math.floorDiv((int) Math.ceil(z.maxX) + 1, 16), playerSx + radius);
            int minSz = Math.max(Math.floorDiv((int) Math.floor(z.minZ) - 1, 16), playerSz - radius);
            int maxSz = Math.min(Math.floorDiv((int) Math.ceil(z.maxZ) + 1, 16), playerSz + radius);
            int minSy = Math.max(Math.floorDiv((int) Math.floor(z.minY) - 1, 16), minSectionY);
            int maxSy = Math.min(Math.floorDiv((int) Math.ceil(z.maxY) + 1, 16), maxSectionY);
            if (minSx > maxSx || minSy > maxSy || minSz > maxSz) {
                continue;
            }
            for (int sx = minSx; sx <= maxSx; sx++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    if (mc.level.getChunkSource().getChunkNow(sx, sz) == null) {
                        continue;
                    }
                    for (int sy = minSy; sy <= maxSy; sy++) {
                        if (!z.intersectsSection(sx, sy, sz)) {
                            continue;
                        }
                        if (queued.size() >= MAX_QUEUED) {
                            break outer;
                        }
                        long key = SectionPos.asLong(sx, sy, sz);
                        if (queued.add(key)) {
                            dirtyQueue.add(key);
                        }
                    }
                }
            }
        }
    }

    /** 客户端每 tick 调用：玩家换了扇区或视距变化时补入附近扇区，并限量按距离重建。 */
    public static void drainRemesh(Minecraft mc) {
        if (mc == null || mc.level == null || mc.levelRenderer == null) {
            return;
        }
        if (!hasZones()) {
            return;
        }
        synchronized (LOCK) {
            if (mc.player != null) {
                playerSx = SectionPos.blockToSectionCoord(mc.player.blockPosition().getX());
                playerSy = SectionPos.blockToSectionCoord(mc.player.blockPosition().getY());
                playerSz = SectionPos.blockToSectionCoord(mc.player.blockPosition().getZ());
                long playerKey = SectionPos.asLong(playerSx, playerSy, playerSz);
                int rd = mc.options.renderDistance().get();
                if (playerKey != lastPlayerSectionKey || rd != lastRenderDistance) {
                    lastPlayerSectionKey = playerKey;
                    lastRenderDistance = rd;
                    enqueueSections(snapshot.zones, LAZY_RADIUS_CHUNKS + 1);
                }
            }
            int budget = REMESH_BUDGET_PER_TICK;
            Long key;
            while (budget-- > 0 && (key = dirtyQueue.poll()) != null) {
                queued.remove(key);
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
}
