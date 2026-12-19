package com.gammazone.client;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaManager;
import com.gammazone.client.mixin.OptionInstanceAccessor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * 客户端伽马覆盖状态（仅客户端加载）。
 *
 * <p>不修改 options.txt 与玩家的亮度滑块，只在渲染线程读取 gamma 时返回本覆盖值。
 * 正常模式下按服务端下发的"是否平滑过渡 + 过渡速率"逐 tick 逼近目标值；
 * 打开"个人伽马固定"后忽略片区亮度，直接把输出锁定为 personalGamma，
 * 关闭后从当前值出发按片区状态平滑过渡回去。</p>
 */
public final class ClientGammaState {
    // 服务端同步过来的原始状态（个人固定开启期间也会缓存，关闭固定后立刻接管）
    private static boolean serverActive;
    private static float serverGamma;
    private static boolean serverSmooth;
    private static float serverSpeed = 2.0F;
    private static String serverZoneName = "";

    /** 是否正在覆盖原版 gamma（含平滑过渡过程中）。 */
    private static boolean overrideActive;
    /** 目标值是否为玩家自己的原版亮度。 */
    private static boolean targetIsOwn = true;
    /** 当前实际输出给光照贴图的伽马值。 */
    private static float currentGamma = 1.0F;
    /** 正在逼近的目标伽马值。 */
    private static float targetGamma = 1.0F;
    /** 最近一次片区下发的平滑过渡设置（离开片区回落到原版时沿用）。 */
    private static boolean smoothTransition = false;
    private static float smoothSpeed = 2.0F;
    /** 当前显示的片区名（HUD 用；个人固定时为“个人固定”）。 */
    private static String zoneName = "";
    /** 当前是否处于个人伽马固定状态。 */
    private static boolean personalApplied = false;

    /**
     * 专用于覆盖的 OptionInstance。构造时借用 UnitDouble 仅满足构造参数；
     * 实际取值通过 {@link OptionInstanceAccessor} 直接写 value 字段，从而支持 0~20 的伽马，
     * 不受原版滑块 [0,1] 值域限制，也不会写入 options.txt。
     */
    private static final OptionInstance<Double> OVERRIDE = new OptionInstance<>(
        "options.gamma",
        OptionInstance.noTooltip(),
        (caption, value) -> Component.literal(GammaManager.formatGamma(value.floatValue())),
        OptionInstance.UnitDouble.INSTANCE,
        1.0D,
        value -> {
        });

    private ClientGammaState() {
    }

    /** 读取玩家自己的原版伽马设置（亮度滑块或 options.txt 中的值）。 */
    private static double ownGamma() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) {
            return 1.0D;
        }
        Double value = mc.options.gamma().get();
        if (value == null || !Double.isFinite(value)) {
            return 1.0D;
        }
        return Math.max(0.0D, value);
    }

    /**
     * 服务端状态同步：active=true 表示处于片区内，gamma 为目标伽马，zoneName 为片区显示名；
     * active=false 表示已离开所有片区，需要回到玩家自己的设置。
     */
    public static void apply(float newTarget, boolean active, boolean smooth, float speed, String newZoneName) {
        if (GammaClientConfig.DISABLE_MOD.get()) {
            // 玩家在模组配置里禁用了整个模组：直接忽略服务端同步并恢复原版亮度
            reset();
            return;
        }
        serverActive = active;
        serverGamma = active ? Math.max(0.0F, newTarget) : 0.0F;
        serverSmooth = smooth;
        serverSpeed = (Float.isFinite(speed) && speed > 0.0F) ? speed : 2.0F;
        serverZoneName = newZoneName == null ? "" : newZoneName;
        if (GammaClientConfig.PERSONAL_GAMMA_ENABLED.get()) {
            // 个人伽马固定期间不应用片区亮度，状态只缓存；关闭固定后由 tick() 接管
            return;
        }
        applyServerState();
    }

    /** 把缓存的服务端状态应用到当前输出状态。 */
    private static void applyServerState() {
        if (serverActive) {
            if (!overrideActive) {
                // 首次进入覆盖：从玩家当前实际使用的亮度起步，避免第一次进入时跳变
                currentGamma = (float) ownGamma();
                overrideActive = true;
            }
            zoneName = serverZoneName;
            targetGamma = serverGamma;
            targetIsOwn = false;
            smoothTransition = serverSmooth;
            smoothSpeed = serverSpeed;
            if (!smoothTransition) {
                currentGamma = targetGamma;
            }
            writeOverride(currentGamma);
        } else {
            if (!overrideActive) {
                return;
            }
            targetIsOwn = true;
            targetGamma = (float) ownGamma();
            if (!smoothTransition || Math.abs(currentGamma - targetGamma) < 1.0E-5F) {
                reset();
            } else {
                writeOverride(currentGamma);
            }
        }
    }

    /** 客户端每 tick 调用一次（20 次/秒）。 */
    public static void tick() {
        if (GammaClientConfig.DISABLE_MOD.get()) {
            if (overrideActive || personalApplied) {
                reset();
            }
            return;
        }
        if (GammaClientConfig.PERSONAL_GAMMA_ENABLED.get()) {
            float g = (float) Math.max(0.0D, GammaClientConfig.PERSONAL_GAMMA.get().doubleValue());
            overrideActive = true;
            targetIsOwn = false;
            targetGamma = g;
            currentGamma = g;
            smoothTransition = false;
            zoneName = "个人固定";
            personalApplied = true;
            writeOverride(g);
            return;
        }
        if (personalApplied) {
            // 刚从个人固定切回：以当前固定值为起点，过渡到服务端缓存的片区状态
            personalApplied = false;
            if (serverActive) {
                targetGamma = serverGamma;
                targetIsOwn = false;
                smoothTransition = serverSmooth;
                smoothSpeed = serverSpeed;
                zoneName = serverZoneName;
                if (!smoothTransition) {
                    currentGamma = targetGamma;
                }
            } else {
                targetGamma = (float) ownGamma();
                targetIsOwn = true;
                smoothTransition = true;
                smoothSpeed = Math.max(smoothSpeed, 2.0F);
            }
            writeOverride(currentGamma);
        }
        if (!overrideActive) {
            return;
        }
        if (Math.abs(currentGamma - targetGamma) < 1.0E-5F) {
            currentGamma = targetGamma;
            if (targetIsOwn) {
                reset();
            }
            return;
        }
        float step = smoothTransition
            ? Math.max(0.0005F, smoothSpeed / 20.0F)
            : Math.abs(targetGamma - currentGamma);
        if (currentGamma < targetGamma) {
            currentGamma = Math.min(targetGamma, currentGamma + step);
        } else {
            currentGamma = Math.max(targetGamma, currentGamma - step);
        }
        if (targetIsOwn && Math.abs(currentGamma - targetGamma) < 1.0E-5F) {
            reset();
            return;
        }
        writeOverride(currentGamma);
    }

    public static void reset() {
        overrideActive = false;
        targetIsOwn = true;
        smoothTransition = false;
        currentGamma = 1.0F;
        targetGamma = 1.0F;
        zoneName = "";
        serverActive = false;
        serverGamma = 0.0F;
        serverSmooth = false;
        serverSpeed = 2.0F;
        serverZoneName = "";
        personalApplied = false;
        writeOverride(1.0D);
    }

    private static void writeOverride(double value) {
        ((OptionInstanceAccessor) (Object) OVERRIDE).setValue(Double.valueOf(value));
    }

    public static boolean isActive() {
        return overrideActive;
    }

    public static boolean isRestoring() {
        return overrideActive && targetIsOwn;
    }

    public static boolean isTransitioning() {
        return overrideActive && Math.abs(currentGamma - targetGamma) > 1.0E-4F;
    }

    public static boolean isPersonalLocked() {
        return personalApplied;
    }

    public static String getZoneName() {
        return zoneName;
    }

    public static float getGamma() {
        return currentGamma;
    }

    public static float getTargetGamma() {
        return targetGamma;
    }

    public static OptionInstance<Double> overrideOption() {
        return OVERRIDE;
    }
}
