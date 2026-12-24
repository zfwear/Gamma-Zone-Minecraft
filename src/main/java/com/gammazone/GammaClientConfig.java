package com.gammazone;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端本地配置（config/gammazone-client.toml）：只影响本机显示与个人亮度，不涉及服务端区域规则。
 * 可在游戏"模组"菜单里 Gamma Zone 的配置界面直接修改。
 */
public final class GammaClientConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue DISABLE_MOD;
    public static final ModConfigSpec.BooleanValue SHOW_HUD;
    public static final ModConfigSpec.BooleanValue SHOW_BOUNDARIES;
    public static final ModConfigSpec.BooleanValue NON_SHADER_LIGHT_MODE;
    public static final ModConfigSpec.BooleanValue PATH_TRACING_SAFE_MODE;
    public static final ModConfigSpec.ConfigValue<String> PATH_TRACING_KEYWORDS;
    public static final ModConfigSpec.BooleanValue SHOW_ENTRY_MESSAGES;
    public static final ModConfigSpec.BooleanValue SHOW_LEAVE_MESSAGES;
    public static final ModConfigSpec.BooleanValue PERSONAL_GAMMA_ENABLED;
    public static final ModConfigSpec.DoubleValue PERSONAL_GAMMA;
    public static final ModConfigSpec.IntValue HUD_OFFSET_X;
    public static final ModConfigSpec.IntValue HUD_OFFSET_Y;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.comment("伽马片区 客户端本地显示设置").push("client");

        DISABLE_MOD = builder
            .comment("禁用整个模组效果：开启后本机不再接受任何片区亮度（不覆盖伽马、不显示提示/边界/HUD/个人固定），回到玩家自己的原版亮度设置")
            .define("disableMod", false);
        SHOW_HUD = builder
            .comment("在屏幕角落显示当前所在片区的名称、伽马值与过渡状态。默认关闭，可在片区设置界面（状态显示）或本配置中开启")
            .define("showHud", false);
        SHOW_BOUNDARIES = builder
            .comment("手持片区道具时，用线框显示附近（或有权限查看的）片区边界")
            .define("showBoundaries", true);
        NON_SHADER_LIGHT_MODE = builder
            .comment("非光影亮度模式：不开光影时也使用光影下的虚拟补光方案（把片区内方块光照等级统一抬高），而不是改写伽马值；关闭后不开光影时恢复原来的伽马覆盖")
            .define("nonShaderLightMode", true);
        PATH_TRACING_SAFE_MODE = builder
            .comment("路径追踪兼容保护：检测到路径追踪类光影包时，自动停用本机全部画面效果（虚拟补光、调色、伽马覆盖），避免与路径追踪管线冲突导致崩溃；关闭后则照常尝试生效")
            .define("pathTracingSafeMode", true);
        PATH_TRACING_KEYWORDS = builder
            .comment("判定路径追踪光影包的名称关键词（小写、逗号分隔，匹配光影包文件名）")
            .define("pathTracingKeywords", "ptgi,path,raytrac,ray trace,rtx,continuumrt,continuum rt,sspt,nostalgia");
        SHOW_ENTRY_MESSAGES = builder
            .comment("是否显示进入片区时的提示文字（服务端装有本模组时生效；关闭不影响离开提示）")
            .define("showEntryMessages", true);
        SHOW_LEAVE_MESSAGES = builder
            .comment("是否显示离开片区时的提示文字（独立于进入提示开关）")
            .define("showLeaveMessages", true);
        PERSONAL_GAMMA_ENABLED = builder
            .comment("个人伽马固定：开启后忽略片区带来的亮度变化，把自己的伽马值锁定为 personalGamma（只影响本机画面）")
            .define("personalGammaEnabled", false);
        PERSONAL_GAMMA = builder
            .comment("个人伽马固定值（0.0 = 全黑，1.0 = 原版亮度滑块拉满，5 左右接近全亮，20 基本全亮）")
            .defineInRange("personalGamma", 4.0D, 0.0D, 20.0D);
        HUD_OFFSET_X = builder
            .comment("HUD 左上角横向偏移（屏幕缩放坐标，像素）")
            .defineInRange("hudOffsetX", 6, 0, 2000);
        HUD_OFFSET_Y = builder
            .comment("HUD 左上角纵向偏移（屏幕缩放坐标，像素）")
            .defineInRange("hudOffsetY", 6, 0, 2000);

        builder.pop();
        SPEC = builder.build();
    }

    private GammaClientConfig() {
    }

    public static void setDisableMod(boolean value) {
        DISABLE_MOD.set(value);
        SPEC.save();
    }

    public static void setShowHud(boolean value) {
        SHOW_HUD.set(value);
        SPEC.save();
    }

    public static void setShowBoundaries(boolean value) {
        SHOW_BOUNDARIES.set(value);
        SPEC.save();
    }

    public static void setNonShaderLightMode(boolean value) {
        NON_SHADER_LIGHT_MODE.set(value);
        SPEC.save();
    }

    public static void setShowEntryMessages(boolean value) {
        SHOW_ENTRY_MESSAGES.set(value);
        SPEC.save();
    }

    public static void setShowLeaveMessages(boolean value) {
        SHOW_LEAVE_MESSAGES.set(value);
        SPEC.save();
    }

    public static void setPersonalGammaEnabled(boolean value) {
        PERSONAL_GAMMA_ENABLED.set(value);
        SPEC.save();
    }

    public static void setPersonalGamma(double value) {
        PERSONAL_GAMMA.set(value);
        SPEC.save();
    }
}
