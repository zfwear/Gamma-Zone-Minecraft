package com.gammazone;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * 单个伽马片区：一个维度内由包围盒界定的区域（含边界），内部所有玩家获得同一目标伽马值。
 * 形状默认为长方体（包围盒），也可切换为内切球体或圆柱体。
 */
public final class GammaRegion {
    /** 片区形状：长方体（默认）、球体（包围盒内切球）、圆柱体（竖直轴，包围盒 XZ 内切圆，Y 取包围盒范围）。 */
    public enum Shape {
        BOX("box", "长方体"),
        SPHERE("sphere", "球体"),
        CYLINDER("cylinder", "圆柱体");

        public final String id;
        public final String label;

        Shape(String id, String label) {
            this.id = id;
            this.label = label;
        }

        public static Shape byId(String id) {
            if (id != null) {
                for (Shape s : values()) {
                    if (s.id.equals(id)) {
                        return s;
                    }
                }
            }
            return BOX;
        }

        public static Shape byOrdinal(int ordinal) {
            Shape[] values = values();
            if (ordinal < 0 || ordinal >= values.length) {
                return BOX;
            }
            return values[ordinal];
        }
    }

    public final String id;
    public String name;
    public ResourceLocation dimension;
    public BlockPos min;
    public BlockPos max;
    public float gamma;
    public int priority;
    public final long order;

    /** 平滑过渡开关：进入/离开片区时是否平滑过渡，而不是瞬间跳变。 */
    public boolean smooth = true;
    /** 平滑过渡速率：每秒变化的伽马值。 */
    public float smoothSpeed = 2.0F;
    /** 是否选取 XZ 矩形全部高度（忽略角点 Y，覆盖所在维度的建筑高度上下限）。 */
    public boolean fullHeight = false;
    /** 进入该片区时是否显示动作栏提示文字。 */
    public boolean announce = true;
    /** 关闭"全部高度"时恢复用的原始 Y 范围。 */
    public int baseMinY;
    public int baseMaxY;
    /** 片区形状。 */
    public Shape shape = Shape.BOX;
    /** 自定义进入提示文字（空 = 使用默认"进入 xxx (γ=...)"；支持 & 颜色代码与 %player%）。 */
    public String enterText = "";
    /** 进入片区时以服务端权限执行的命令（空 = 不执行；支持 %player% 占位符）。 */
    public String enterCommand = "";
    /** 离开片区时以服务端权限执行的命令（空 = 不执行；支持 %player% 占位符）。 */
    public String leaveCommand = "";

    public GammaRegion(String id, String name, ResourceLocation dimension, BlockPos a, BlockPos b,
                       float gamma, int priority, long order) {
        this.id = id;
        this.name = (name == null || name.isBlank()) ? id : name.trim();
        this.dimension = dimension;
        this.min = new BlockPos(
            Math.min(a.getX(), b.getX()),
            Math.min(a.getY(), b.getY()),
            Math.min(a.getZ(), b.getZ()));
        this.max = new BlockPos(
            Math.max(a.getX(), b.getX()),
            Math.max(a.getY(), b.getY()),
            Math.max(a.getZ(), b.getZ()));
        this.gamma = gamma;
        this.priority = priority;
        this.order = order;
        this.baseMinY = this.min.getY();
        this.baseMaxY = this.max.getY();
    }

    public int sizeX() {
        return max.getX() - min.getX() + 1;
    }

    public int sizeY() {
        return max.getY() - min.getY() + 1;
    }

    public int sizeZ() {
        return max.getZ() - min.getZ() + 1;
    }

    public double centerX() {
        return (min.getX() + max.getX() + 1) / 2.0D;
    }

    public double centerY() {
        return (min.getY() + max.getY() + 1) / 2.0D;
    }

    public double centerZ() {
        return (min.getZ() + max.getZ() + 1) / 2.0D;
    }

    /** XZ 平面内切圆半径（圆柱体用）。 */
    public double radiusXZ() {
        return Math.min(sizeX(), sizeZ()) / 2.0D;
    }

    /** 包围盒内切球半径（球体用）。 */
    public double radiusSphere() {
        return Math.min(sizeX(), Math.min(sizeY(), sizeZ())) / 2.0D;
    }

    /** 实际占用体积（按形状估算，用于重叠时的优先级比较）。 */
    public double volume() {
        switch (shape) {
            case SPHERE: {
                double r = radiusSphere();
                return 4.0D / 3.0D * Math.PI * r * r * r;
            }
            case CYLINDER: {
                double r = radiusXZ();
                return Math.PI * r * r * sizeY();
            }
            default:
                return (double) sizeX() * (double) sizeY() * (double) sizeZ();
        }
    }

    public boolean contains(BlockPos pos) {
        return contains(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    /** 以连续坐标判断是否在片区内（方块坐标为方块中心 x+0.5）。 */
    public boolean contains(double x, double y, double z) {
        if (y < min.getY() || y >= max.getY() + 1.0D) {
            return false;
        }
        switch (shape) {
            case SPHERE: {
                double dx = x - centerX();
                double dy = y - centerY();
                double dz = z - centerZ();
                double r = radiusSphere();
                return dx * dx + dy * dy + dz * dz <= r * r + 1.0E-9D;
            }
            case CYLINDER: {
                double dx = x - centerX();
                double dz = z - centerZ();
                double r = radiusXZ();
                return dx * dx + dz * dz <= r * r + 1.0E-9D;
            }
            default:
                return x >= min.getX() && x < max.getX() + 1.0D
                    && z >= min.getZ() && z < max.getZ() + 1.0D;
        }
    }

    /** 点到片区包围盒的最短距离（在内部时为 0）。用于调谐/清除/探针/边界显示。 */
    public double distanceTo(Vec3 pos) {
        double dx = Math.max(Math.max(min.getX() - pos.x, pos.x - (max.getX() + 1.0D)), 0.0D);
        double dy = Math.max(Math.max(min.getY() - pos.y, pos.y - (max.getY() + 1.0D)), 0.0D);
        double dz = Math.max(Math.max(min.getZ() - pos.z, pos.z - (max.getZ() + 1.0D)), 0.0D);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * 切换"选取 XZ 矩形全部高度"。
     * 开启时把 Y 范围扩展到该维度的建筑高度上下限（记住原 Y 范围，XZ 不变）；
     * 关闭时恢复之前记住的 Y 范围。
     */
    public void setFullHeight(boolean enabled, int worldMinY, int worldMaxY) {
        if (enabled == this.fullHeight) {
            return;
        }
        if (enabled) {
            this.baseMinY = min.getY();
            this.baseMaxY = max.getY();
            this.min = new BlockPos(min.getX(), worldMinY, min.getZ());
            this.max = new BlockPos(max.getX(), worldMaxY, max.getZ());
            this.fullHeight = true;
        } else {
            int lo = Math.min(baseMinY, baseMaxY);
            int hi = Math.max(baseMinY, baseMaxY);
            this.min = new BlockPos(min.getX(), lo, min.getZ());
            this.max = new BlockPos(max.getX(), hi, max.getZ());
            this.fullHeight = false;
        }
    }

    /** 复制本片区的外观/规则字段（不含位置与编号）到目标片区。 */
    public void copySettingsTo(GammaRegion target) {
        target.gamma = this.gamma;
        target.priority = this.priority;
        target.smooth = this.smooth;
        target.smoothSpeed = this.smoothSpeed;
        target.announce = this.announce;
        target.shape = this.shape;
        target.enterText = this.enterText;
        target.enterCommand = this.enterCommand;
        target.leaveCommand = this.leaveCommand;
    }

    public String displayName() {
        return name.equals(id) ? id : name + " (" + id + ")";
    }

    public String boundsString() {
        return "[" + min.getX() + ", " + min.getY() + ", " + min.getZ() + "] ~ ["
            + max.getX() + ", " + max.getY() + ", " + max.getZ() + "]";
    }

    public String sizeString() {
        return sizeX() + "×" + sizeY() + "×" + sizeZ();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putString("name", name);
        tag.putString("dim", dimension.toString());
        tag.putIntArray("min", new int[]{min.getX(), min.getY(), min.getZ()});
        tag.putIntArray("max", new int[]{max.getX(), max.getY(), max.getZ()});
        tag.putFloat("gamma", gamma);
        tag.putInt("priority", priority);
        tag.putLong("order", order);
        tag.putBoolean("smooth", smooth);
        tag.putFloat("smoothSpeed", smoothSpeed);
        tag.putBoolean("fullHeight", fullHeight);
        tag.putBoolean("announce", announce);
        tag.putInt("baseMinY", baseMinY);
        tag.putInt("baseMaxY", baseMaxY);
        tag.putString("shape", shape.id);
        tag.putString("enterText", enterText);
        tag.putString("enterCommand", enterCommand);
        tag.putString("leaveCommand", leaveCommand);
        return tag;
    }

    public static GammaRegion load(CompoundTag tag) {
        String id = tag.getString("id");
        if (id.isEmpty()) {
            return null;
        }
        ResourceLocation dim = ResourceLocation.tryParse(tag.getString("dim"));
        if (dim == null) {
            return null;
        }
        int[] mn = tag.getIntArray("min");
        int[] mx = tag.getIntArray("max");
        if (mn.length < 3 || mx.length < 3) {
            return null;
        }
        BlockPos a = new BlockPos(mn[0], mn[1], mn[2]);
        BlockPos b = new BlockPos(mx[0], mx[1], mx[2]);
        float gamma = tag.contains("gamma") ? tag.getFloat("gamma") : 4.0F;
        if (!Float.isFinite(gamma)) {
            gamma = 4.0F;
        }
        int priority = tag.getInt("priority");
        long order = tag.getLong("order");
        String name = tag.contains("name") ? tag.getString("name") : id;
        GammaRegion region = new GammaRegion(id, name, dim, a, b, gamma, priority, order);

        // 新字段（旧存档缺失时使用默认值，保持向后兼容）
        region.smooth = !tag.contains("smooth") || tag.getBoolean("smooth");
        if (tag.contains("smoothSpeed")) {
            region.smoothSpeed = GammaConfig.clampSmoothSpeed(tag.getFloat("smoothSpeed"));
        }
        region.fullHeight = tag.getBoolean("fullHeight");
        region.announce = !tag.contains("announce") || tag.getBoolean("announce");
        if (tag.contains("baseMinY") && tag.contains("baseMaxY")) {
            region.baseMinY = tag.getInt("baseMinY");
            region.baseMaxY = tag.getInt("baseMaxY");
        }
        region.shape = Shape.byId(tag.getString("shape"));
        region.enterText = limit(tag.getString("enterText"), 64);
        region.enterCommand = limit(tag.getString("enterCommand"), 256);
        region.leaveCommand = limit(tag.getString("leaveCommand"), 256);
        return region;
    }

    private static String limit(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
