package com.gammazone.client;

import java.util.Collections;
import java.util.List;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaRegion;
import com.gammazone.GammaNetwork.BoostZone;
import com.gammazone.client.mixin.OptionInstanceAccessor;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * 客户端伽马覆盖状态（仅客户端加载）。
 *
 * <p>不修改 options.txt 与玩家的亮度滑块，只在渲染线程读取 gamma 时返回本覆盖值。
 * 优先使用所在片区的伽马；不在片区内时，如果开启了“视野外可见提亮”的片区出现在镜头视锥内，
 * 也会临时应用该片区的伽马；都没有则回到玩家自己的原版亮度。过渡按片区平滑设置逐 tick 逼近。</p>
 */
public final class ClientGammaState {
    // 服务端同步过来的“所在片区”状态（个人固定开启期间也会缓存，关闭固定后立刻接管）
    private static boolean serverActive;
    private static float serverGamma;
    private static boolean serverSmooth;
    private static float serverSpeed = 2.0F;
    private static String serverZoneName = "";
    /** 所在片区的形状与范围（用于客户端侧虚拟补光；无片区时为 0）。 */
    private static int serverShape = 0;
    private static int serverLightLevel = 0;
    private static int serverMinX = 0, serverMinY = 0, serverMinZ = 0;
    private static int serverMaxX = 0, serverMaxY = 0, serverMaxZ = 0;
    /** 上一次推送给 ClientVirtualLight 的片区签名，避免每 tick 重建。 */
    private static String lastLightSig = "";
    /** 是否已收到过服务端任意一次状态/提示，用于停止握手重试。 */
    private static boolean serverAck;
    /** 开启了视野外可见提亮的附近片区（服务端每 0.5 秒同步一次变化）。 */
    private static volatile List<BoostZone> boostZones = Collections.emptyList();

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
    /** 当前显示的片区名（HUD 用；个人固定时为“个人固定”，视野提亮时带“（视野内）”）。 */
    private static String zoneName = "";
    /** 当前是否处于个人伽马固定状态。 */
    private static boolean personalApplied = false;
    /** 当前目标是否来自视野外可见提亮。 */
    private static boolean boostApplied = false;
    /** 最近一次确认“覆盖值真的被渲染管线使用”的时间戳（光照贴图重定向或光影叠层绘制时刷新）。 */
    private static volatile long lastVisualAppliedMs = 0L;
    /** 若 OptionInstanceAccessor 因其他模组冲突/驱动问题不可用，则安全禁用本机覆盖（服务端会用夜视兜底）。 */
    private static volatile boolean overrideUnavailable = false;
    /** 上一 tick 的伽马值，用于渲染时按帧插值，避免 20Hz 跳变。 */
    private static float prevTickGamma = 1.0F;
    /** 每个可见提亮片区的逐 tick 平滑值：[0]=上一 tick，[1]=当前 tick。 */
    private static final java.util.Map<String, float[]> boostVisualGammas = new java.util.HashMap<>();
    /** 片区内色彩增强目标参数（来自服务端，仅所在片区生效）。 */
    private static volatile float serverColorExposure = 0.0F;
    private static volatile float serverColorContrast = 1.0F;
    private static volatile float serverColorSaturation = 1.0F;
    private static volatile float serverColorVibrance = 0.0F;
    private static volatile float serverColorTemp = 0.0F;
    private static volatile boolean serverAiEnhance = false;
    /** 色彩增强当前混合强度（0 = 关闭，1 = 完全按片区参数）；离开片区时平滑淡出。 */
    private static float colorMix = 0.0F;
    private static float prevColorMix = 0.0F;
    /** 淡出期间保留的最后一组片区色彩参数。 */
    private static float heldColorExposure = 0.0F;
    private static float heldColorContrast = 1.0F;
    private static float heldColorSaturation = 1.0F;
    private static float heldColorVibrance = 0.0F;
    private static float heldColorTemp = 0.0F;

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
        // 开启光影时原版 gamma 不参与最终画面（光影忽略光照贴图），基准亮度按 1.0 处理；
        // 否则像 Tweakeroo 伽马覆盖把 options.gamma 改成 16 时，过渡会从过曝基线开始，画面发灰且过渡生硬。
        if (ShaderCompat.isShaderPackInUse()) {
            return 1.0D;
        }
        Double value = mc.options.gamma().get();
        if (value == null || !Double.isFinite(value)) {
            return 1.0D;
        }
        return Math.max(0.0D, value);
    }

    /** 服务端状态同步：active=true 表示处于片区内，gamma 为目标伽马，zoneName 为片区显示名。 */
    public static void apply(float newTarget, boolean active, boolean smooth, float speed, String newZoneName,
                              int shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                              int lightLevel, float colorExposure, float colorContrast, float colorSaturation,
                              float colorVibrance, float colorTemp, boolean aiEnhance) {
        serverAck = true;
        if (GammaClientConfig.DISABLE_MOD.get()) {
            return;
        }
        serverActive = active;
        serverGamma = active ? Math.max(0.0F, newTarget) : 0.0F;
        serverSmooth = smooth;
        serverSpeed = (Float.isFinite(speed) && speed > 0.0F) ? speed : 2.0F;
        serverZoneName = newZoneName == null ? "" : newZoneName;
        serverShape = active ? shape : 0;
        serverLightLevel = active ? Math.max(0, Math.min(15, lightLevel)) : 0;
        serverMinX = active ? minX : 0;
        serverMinY = active ? minY : 0;
        serverMinZ = active ? minZ : 0;
        serverMaxX = active ? maxX : 0;
        serverMaxY = active ? maxY : 0;
        serverMaxZ = active ? maxZ : 0;
        serverColorExposure = active ? GammaRegion.clampColorExposure(colorExposure) : 0.0F;
        serverColorContrast = active ? GammaRegion.clampColorContrast(colorContrast) : 1.0F;
        serverColorSaturation = active ? GammaRegion.clampColorSaturation(colorSaturation) : 1.0F;
        serverColorVibrance = active ? GammaRegion.clampColorVibrance(colorVibrance) : 0.0F;
        serverColorTemp = active ? GammaRegion.clampColorTemp(colorTemp) : 0.0F;
        serverAiEnhance = active && aiEnhance;
    }

    /** 服务端同步的片区是否启用了 AI 自动亮度与色彩。 */
    public static boolean isAiEnhanceEnabled() {
        return serverActive && serverAiEnhance;
    }

    public static void setBoostZones(List<BoostZone> zones) {
        serverAck = true;
        boostZones = (zones == null || zones.isEmpty()) ? Collections.emptyList() : List.copyOf(zones);
    }

    public static List<BoostZone> getBoostZones() {
        return boostZones;
    }

    public static boolean isServerAcked() {
        return serverAck;
    }

    /** 客户端渲染管线真的使用了覆盖伽马值时调用（由 LightTextureMixin / ShaderBrightnessOverlay 调用）。 */
    public static void markVisualApplied() {
        long now = System.currentTimeMillis();
        // 每帧都会调用，节流到最多每 250 毫秒写一次，避免无意义的时间戳写入
        if (now - lastVisualAppliedMs >= 250L) {
            lastVisualAppliedMs = now;
        }
    }

    /** 最近 1.5 秒内覆盖值是否真的渲染生效过（用于向服务端回报，决定是否需要夜视兜底）。 */
    public static boolean isVisualAppliedRecently() {
        return System.currentTimeMillis() - lastVisualAppliedMs < 1500L;
    }

    /** 当前镜头视锥内可见、开启了视野外提亮的片区（服务端已按生效优先级排序）。 */
    private static BoostZone pickVisibleBoost() {
        for (BoostZone z : boostZones) {
            if (ClientVisibleZones.isZoneVisible(z.minX(), z.minY(), z.minZ(), z.maxX(), z.maxY(), z.maxZ())) {
                return z;
            }
        }
        return null;
    }

    /** 客户端每 tick 调用一次（20 次/秒）：推进过渡并在 tick 前后记录插值起点。 */
    public static void tick() {
        float before = currentGamma;
        prevColorMix = colorMix;
        tickInternal();
        prevTickGamma = before;
        updateBoostVisualGammas();
        updateVirtualLightZones();
        updateColorMix();
    }

    private static boolean hasColorEffect() {
        return serverAiEnhance
            || Math.abs(serverColorExposure) > 1.0E-3F
            || Math.abs(serverColorContrast - 1.0F) > 1.0E-3F
            || Math.abs(serverColorSaturation - 1.0F) > 1.0E-3F
            || Math.abs(serverColorVibrance) > 1.0E-3F
            || Math.abs(serverColorTemp) > 1.0E-3F;
    }

    private static void updateColorMix() {
        if (GammaClientConfig.DISABLE_MOD.get() || GammaClientConfig.PERSONAL_GAMMA_ENABLED.get()) {
            colorMix = 0.0F;
            return;
        }
        boolean wanted = serverActive && hasColorEffect();
        if (wanted) {
            heldColorExposure = serverColorExposure;
            heldColorContrast = serverColorContrast;
            heldColorSaturation = serverColorSaturation;
            heldColorVibrance = serverColorVibrance;
            heldColorTemp = serverColorTemp;
        }
        float target = wanted ? 1.0F : 0.0F;
        if (Math.abs(colorMix - target) < 1.0E-4F) {
            colorMix = target;
            return;
        }
        float speed = (serverSmooth && serverSpeed > 0.0F) ? serverSpeed : 8.0F;
        float step = Math.max(0.02F, speed / 20.0F);
        if (colorMix < target) {
            colorMix = Math.min(target, colorMix + step);
        } else {
            colorMix = Math.max(target, colorMix - step);
        }
    }

    /** 当前是否需要执行片区内色彩调色（按帧插值后）。 */
    public static boolean isColorActive(float partialTick) {
        float p = Math.max(0.0F, Math.min(1.0F, partialTick));
        float mix = prevColorMix + (colorMix - prevColorMix) * p;
        return mix > 0.005F;
    }

    /**
     * 渲染用色彩参数：[0]=曝光(EV) [1]=对比度 [2]=饱和度 [3]=鲜艳度 [4]=色温 [5]=混合强度(0~1)。
     */
    public static float[] getRenderColor(float partialTick) {
        float p = Math.max(0.0F, Math.min(1.0F, partialTick));
        float mix = prevColorMix + (colorMix - prevColorMix) * p;
        return new float[]{heldColorExposure, heldColorContrast, heldColorSaturation, heldColorVibrance, heldColorTemp, mix};
    }

    /**
     * 把当前生效的片区（所在片区 + 视野外提亮片区）同步给客户端虚拟补光系统。
     * 只处理伽马大于 1 的提亮片区：按 (伽马 - 1) * 4 映射到 1~15 方块光照等级，靠边平滑衰减。
     */
    private static void updateVirtualLightZones() {
        boolean lightMode = ShaderCompat.isShaderPackInUse() || GammaClientConfig.NON_SHADER_LIGHT_MODE.get();
        if (GammaClientConfig.DISABLE_MOD.get() || GammaClientConfig.PERSONAL_GAMMA_ENABLED.get() || !lightMode) {
            if (!lastLightSig.isEmpty()) {
                lastLightSig = "";
                ClientVirtualLight.setZones(java.util.Collections.emptyList());
            }
            return;
        }
        StringBuilder sig = new StringBuilder();
        java.util.List<ClientVirtualLight.LightZone> zones = new java.util.ArrayList<>();
        if (serverActive && (serverLightLevel > 0 || serverGamma > 1.001F)) {
            ClientVirtualLight.LightZone z = new ClientVirtualLight.LightZone(serverMinX, serverMinY, serverMinZ,
                serverMaxX + 1.0D, serverMaxY + 1.0D, serverMaxZ + 1.0D, serverShape, serverGamma, serverLightLevel);
            if (z.level > 0) {
                zones.add(z);
                sig.append('A').append(z.sig());
            }
        }
        for (BoostZone b : boostZones) {
            if (b.lightLevel() > 0 || b.gamma() > 1.001F) {
                ClientVirtualLight.LightZone z = new ClientVirtualLight.LightZone(b.minX(), b.minY(), b.minZ(),
                    b.maxX() + 1.0D, b.maxY() + 1.0D, b.maxZ() + 1.0D, b.shape(), b.gamma(), b.lightLevel());
                if (z.level > 0) {
                    zones.add(z);
                    sig.append('B').append(z.sig());
                }
            }
        }
        String s = sig.toString();
        if (!s.equals(lastLightSig)) {
            lastLightSig = s;
            ClientVirtualLight.setZones(zones);
        }
    }

    /**
     * 渲染时按帧插值后的当前伽马（0~1 的 partialTick）。整屏模式（片区内/个人固定）使用。
     */
    public static float getRenderGamma(float partialTick) {
        float p = Math.max(0.0F, Math.min(1.0F, partialTick));
        return prevTickGamma + (currentGamma - prevTickGamma) * p;
    }

    /** 某个可见提亮片区按帧插值后的伽马值（用于光影模式的片区轮廓提亮）。 */
    public static float getBoostVisualGamma(String zoneId, float partialTick) {
        float[] pair = boostVisualGammas.get(zoneId);
        if (pair == null) {
            return 1.0F;
        }
        float p = Math.max(0.0F, Math.min(1.0F, partialTick));
        return pair[0] + (pair[1] - pair[0]) * p;
    }

    /** 维护可见提亮片区的平滑伽马：新进入视野的片区从 1.0 淡入到目标伽马。 */
    private static void updateBoostVisualGammas() {
        if (GammaClientConfig.DISABLE_MOD.get() || boostZones.isEmpty()) {
            boostVisualGammas.clear();
            return;
        }
        java.util.Set<String> visible = new java.util.HashSet<>();
        for (BoostZone z : boostZones) {
            if (!ClientVisibleZones.isZoneVisible(z.minX(), z.minY(), z.minZ(), z.maxX(), z.maxY(), z.maxZ())) {
                continue;
            }
            visible.add(z.zoneId());
            float[] pair = boostVisualGammas.get(z.zoneId());
            if (pair == null) {
                pair = new float[]{1.0F, 1.0F};
                boostVisualGammas.put(z.zoneId(), pair);
            }
            float target = Math.max(0.0F, z.gamma());
            if (!z.smooth()) {
                pair[0] = target;
                pair[1] = target;
                continue;
            }
            pair[0] = pair[1];
            float speed = (Float.isFinite(z.smoothSpeed()) && z.smoothSpeed() > 0.0F) ? z.smoothSpeed() : 2.0F;
            float step = Math.max(0.0005F, speed / 20.0F);
            if (pair[1] < target) {
                pair[1] = Math.min(target, pair[1] + step);
            } else {
                pair[1] = Math.max(target, pair[1] - step);
            }
        }
        boostVisualGammas.keySet().removeIf(id -> !visible.contains(id));
    }

    private static void tickInternal() {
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
            boostApplied = false;
            writeOverride(g);
            return;
        }
        if (personalApplied) {
            // 刚从个人固定切回：以当前固定值为起点，过渡到片区/视野提亮/原版状态
            personalApplied = false;
            overrideActive = true;
            if (serverActive) {
                smoothTransition = serverSmooth;
                smoothSpeed = serverSpeed;
            } else {
                smoothTransition = true;
                smoothSpeed = Math.max(smoothSpeed, 2.0F);
            }
            writeOverride(currentGamma);
        }

        // 计算期望状态：所在片区 > 视野内开启提亮的片区 > 玩家自己的原版亮度
        boolean wantActive = false;
        float wantGamma = 0.0F;
        boolean wantSmooth = false;
        float wantSpeed = 2.0F;
        String wantName = "";
        boolean fromBoost = false;

        if (serverActive) {
            wantActive = true;
            wantGamma = Math.max(0.0F, serverGamma);
            wantSmooth = serverSmooth;
            wantSpeed = serverSpeed;
            wantName = serverZoneName;
        } else {
            BoostZone b = pickVisibleBoost();
            if (b != null) {
                wantActive = true;
                wantGamma = Math.max(0.0F, b.gamma());
                wantSmooth = b.smooth();
                wantSpeed = (Float.isFinite(b.smoothSpeed()) && b.smoothSpeed() > 0.0F) ? b.smoothSpeed() : 2.0F;
                wantName = b.displayName() + "（视野内）";
                fromBoost = true;
            }
        }

        if (wantActive) {
            if (!overrideActive) {
                // 首次进入覆盖：从玩家当前实际使用的亮度起步，避免第一次进入时跳变
                currentGamma = (float) ownGamma();
                overrideActive = true;
            }
            targetIsOwn = false;
            targetGamma = wantGamma;
            smoothTransition = wantSmooth;
            smoothSpeed = wantSpeed;
            zoneName = wantName;
            boostApplied = fromBoost;
            if (!smoothTransition) {
                currentGamma = targetGamma;
            }
            writeOverride(currentGamma);
        } else {
            boostApplied = false;
            if (!overrideActive) {
                targetIsOwn = true;
                return;
            }
            targetIsOwn = true;
            targetGamma = (float) ownGamma();
            if (!smoothTransition || Math.abs(currentGamma - targetGamma) < 1.0E-5F) {
                reset();
                return;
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

    /** 停止覆盖并回到原版亮度（保留服务端同步缓存与提亮列表，用于平滑恢复后再次进入）。 */
    public static void reset() {
        overrideActive = false;
        targetIsOwn = true;
        smoothTransition = false;
        currentGamma = 1.0F;
        targetGamma = 1.0F;
        zoneName = "";
        personalApplied = false;
        boostApplied = false;
        writeOverride(1.0D);
    }

    /** 断线/重连时彻底清空（包括服务端同步缓存、握手状态与提亮列表）。 */
    public static void fullReset() {
        reset();
        serverActive = false;
        serverGamma = 0.0F;
        serverSmooth = false;
        serverSpeed = 2.0F;
        serverZoneName = "";
        serverAck = false;
        boostZones = Collections.emptyList();
        lastVisualAppliedMs = 0L;
        prevTickGamma = 1.0F;
        boostVisualGammas.clear();
        serverShape = 0;
        serverLightLevel = 0;
        serverMinX = serverMinY = serverMinZ = serverMaxX = serverMaxY = serverMaxZ = 0;
        serverColorExposure = 0.0F;
        serverColorContrast = 1.0F;
        serverColorSaturation = 1.0F;
        serverColorVibrance = 0.0F;
        serverColorTemp = 0.0F;
        serverAiEnhance = false;
        colorMix = 0.0F;
        prevColorMix = 0.0F;
        heldColorExposure = 0.0F;
        heldColorContrast = 1.0F;
        heldColorSaturation = 1.0F;
        heldColorVibrance = 0.0F;
        heldColorTemp = 0.0F;
        lastLightSig = "";
        ClientVirtualLight.clear();
    }

    private static void writeOverride(double value) {
        try {
            Object option = OVERRIDE;
            if (option instanceof OptionInstanceAccessor accessor) {
                accessor.setValue(Double.valueOf(value));
            } else {
                overrideUnavailable = true;
            }
        } catch (Throwable t) {
            overrideUnavailable = true;
        }
    }

    public static boolean isActive() {
        return overrideActive && !overrideUnavailable;
    }

    /**
     * 是否需要改写原版光照贴图的伽马（或光影下的全屏压暗/个人固定叠层）。
     * 伽马大于 1 的片区提亮已交给客户端虚拟补光（方块光照等级），不需要也不再做全屏后处理。
     */
    public static boolean usesGammaOverride() {
        if (!overrideActive || overrideUnavailable) {
            return false;
        }
        if (personalApplied) {
            return true;
        }
        boolean lightMode = ShaderCompat.isShaderPackInUse() || GammaClientConfig.NON_SHADER_LIGHT_MODE.get();
        if (!lightMode) {
            return true;
        }
        if (serverActive) {
            return serverGamma < 0.999F;
        }
        if (boostApplied) {
            return targetGamma < 0.999F;
        }
        return targetIsOwn && currentGamma < 0.999F;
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

    public static boolean isServerActive() {
        return serverActive;
    }

    public static boolean isBoostActive() {
        return boostApplied;
    }

    public static int getBoostZoneCount() {
        return boostZones.size();
    }

    public static float getServerGamma() {
        return serverGamma;
    }

    public static String getServerZoneName() {
        return serverZoneName;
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
