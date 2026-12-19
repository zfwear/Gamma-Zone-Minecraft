package com.gammazone;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 服务端通用配置（config/gammazone-common.toml）。
 */
public final class GammaConfig {
    /** 平滑过渡速率的硬性取值范围（伽马值/秒）；片区设置界面与存档清洗共用。 */
    public static final double MIN_SMOOTH_SPEED = 0.1D;
    public static final double MAX_SMOOTH_SPEED = 20.0D;
    public static final double DEFAULT_SMOOTH_SPEED = 2.0D;

    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.DoubleValue DEFAULT_GAMMA;
    public static final ModConfigSpec.DoubleValue MIN_GAMMA;
    public static final ModConfigSpec.DoubleValue MAX_GAMMA;
    public static final ModConfigSpec.DoubleValue GAMMA_STEP;
    public static final ModConfigSpec.IntValue DEFAULT_RADIUS;
    public static final ModConfigSpec.IntValue TUNER_RANGE;
    public static final ModConfigSpec.IntValue MAX_ZONES;
    public static final ModConfigSpec.BooleanValue ANNOUNCE_ZONE_ENTRY;
    public static final ModConfigSpec.BooleanValue NIGHT_VISION_FALLBACK;
    public static final ModConfigSpec.BooleanValue DEFAULT_SMOOTH;
    public static final ModConfigSpec.DoubleValue DEFAULT_SMOOTH_SPEED_VALUE;
    public static final ModConfigSpec.BooleanValue DEFAULT_FULL_HEIGHT;
    public static final ModConfigSpec.IntValue REQUIRED_PERMISSION_LEVEL;
    public static final ModConfigSpec.BooleanValue ALLOW_SINGLEPLAYER_HOST;
    public static final ModConfigSpec.BooleanValue BOUNDARY_VIEW;
    public static final ModConfigSpec.IntValue BOUNDARY_VIEW_RANGE;
    public static final ModConfigSpec.IntValue MIN_ZONE_VOLUME;
    public static final ModConfigSpec.IntValue NON_ADMIN_MAX_X;
    public static final ModConfigSpec.IntValue NON_ADMIN_MAX_Y;
    public static final ModConfigSpec.IntValue NON_ADMIN_MAX_Z;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("伽马片区 Gamma Zone 通用设置").push("general");

        MIN_GAMMA = builder
            .comment("允许设置的最小伽马值（0.0 为全黑）")
            .defineInRange("minGamma", 0.0D, 0.0D, 10.0D);
        MAX_GAMMA = builder
            .comment("允许设置的最大伽马值。原版亮度滑块上限为 1.0；1.21.1 中该值会线性外推光照贴图，5 左右已接近全亮，20 基本等于全亮")
            .defineInRange("maxGamma", 20.0D, 0.1D, 100.0D);
        DEFAULT_GAMMA = builder
            .comment("新创建片区时使用的默认伽马值")
            .defineInRange("defaultGamma", 4.0D, 0.0D, 100.0D);
        GAMMA_STEP = builder
            .comment("伽马值调谐器每次右键调整的步长")
            .defineInRange("gammaStep", 0.5D, 0.05D, 5.0D);
        DEFAULT_RADIUS = builder
            .comment("伽马值片区核心未使用选区、直接对方块创建时，以该方块为中心的立方体半边长")
            .defineInRange("defaultRadius", 16, 1, 256);
        TUNER_RANGE = builder
            .comment("调谐器 / 清除器 / 探针在玩家不在片区内时，寻找附近片区的最大距离（格）")
            .defineInRange("tunerRange", 64, 1, 1024);
        MAX_ZONES = builder
            .comment("世界内允许存在的片区总数上限")
            .defineInRange("maxZones", 1000, 1, 100000);
        ANNOUNCE_ZONE_ENTRY = builder
            .comment("进出片区提示文字的总开关（关闭后任何片区都不提示；单个片区还可在设置界面里关闭自己的提示）")
            .define("announceZoneEntry", true);
        NIGHT_VISION_FALLBACK = builder
            .comment("对未安装本模组的客户端，在片区内自动施加隐藏图标的夜视作为亮度回退（离开后移除）")
            .define("nightVisionFallback", true);
        DEFAULT_SMOOTH = builder
            .comment("新创建片区默认是否开启伽马平滑过渡")
            .define("defaultSmooth", true);
        DEFAULT_SMOOTH_SPEED_VALUE = builder
            .comment("新创建片区默认的平滑过渡速率（单位：伽马值/秒；2.0 表示从 1.0 过渡到 4.0 约需 1.5 秒）")
            .defineInRange("defaultSmoothSpeed", 2.0D, MIN_SMOOTH_SPEED, MAX_SMOOTH_SPEED);
        DEFAULT_FULL_HEIGHT = builder
            .comment("新创建片区默认是否选取 XZ 矩形全部高度（忽略所选角点的 Y，直接覆盖该维度建筑高度上下限）")
            .define("defaultFullHeight", false);
        REQUIRED_PERMISSION_LEVEL = builder
            .comment("管理片区（使用全部片区道具、打开设置/管理界面、执行 /gammazone 命令）所需的最低权限等级。2=管理员/OP，0=所有人可用")
            .defineInRange("requiredPermissionLevel", 2, 0, 4);
        ALLOW_SINGLEPLAYER_HOST = builder
            .comment("单人游戏中，即使主机玩家没有 OP 权限也允许管理片区（避免本地测试被锁在门外）")
            .define("allowSingleplayerHost", true);
        BOUNDARY_VIEW = builder
            .comment("是否向手持片区道具（且有权限）的玩家显示附近片区的边界线框（客户端可再用 showBoundaries 关闭显示）")
            .define("boundaryView", true);
        BOUNDARY_VIEW_RANGE = builder
            .comment("边界线框显示的最大范围（格，按与片区包围盒的最短距离计算）")
            .defineInRange("boundaryViewRange", 48, 8, 256);
        MIN_ZONE_VOLUME = builder
            .comment("过滤小片区：体积（格³，按形状估算）小于该值的片区不生效、不显示边界、也不会被调谐/清除选中；0 表示不过滤")
            .defineInRange("minZoneVolume", 0, 0, 1000000);
        NON_ADMIN_MAX_X = builder
            .comment("非管理员玩家单次最多可放置片区的 X 边长；X/Y/Z 任一为 0 表示禁止非管理员创建片区")
            .defineInRange("nonAdminMaxX", 0, 0, 4096);
        NON_ADMIN_MAX_Y = builder
            .comment("非管理员玩家单次最多可放置片区的 Y 高度（与 nonAdminMaxX 配合，任一为 0 则禁止）")
            .defineInRange("nonAdminMaxY", 0, 0, 4096);
        NON_ADMIN_MAX_Z = builder
            .comment("非管理员玩家单次最多可放置片区的 Z 边长（与 nonAdminMaxX 配合，任一为 0 则禁止）")
            .defineInRange("nonAdminMaxZ", 0, 0, 4096);

        builder.pop();

        SPEC = builder.build();
    }

    private GammaConfig() {
    }

    public static float minGamma() {
        return MIN_GAMMA.get().floatValue();
    }

    public static float maxGamma() {
        return MAX_GAMMA.get().floatValue();
    }

    public static float clampGamma(double value) {
        double min = minGamma();
        double max = Math.max(min, maxGamma());
        return (float) Math.max(min, Math.min(max, value));
    }

    public static float clampSmoothSpeed(double value) {
        if (!Double.isFinite(value)) {
            return (float) DEFAULT_SMOOTH_SPEED;
        }
        return (float) Math.max(MIN_SMOOTH_SPEED, Math.min(MAX_SMOOTH_SPEED, value));
    }

    /** 是否允许非管理员创建片区（三个方向上限都大于 0 才开启）。 */
    public static boolean nonAdminCreationAllowed() {
        return NON_ADMIN_MAX_X.get() > 0 && NON_ADMIN_MAX_Y.get() > 0 && NON_ADMIN_MAX_Z.get() > 0;
    }
}
