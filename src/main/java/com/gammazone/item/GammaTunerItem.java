package com.gammazone.item;

import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaRegion;
import com.gammazone.GammaZoneData;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 伽马值调谐器：右键使目标片区伽马 +step，潜行+右键 -step。
 * 目标片区：玩家当前所在片区；不在片区内时取附近 tunerRange 格内最近的片区。需要管理权限。
 */
public class GammaTunerItem extends ZoneToolItem {
    public GammaTunerItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.gamma_tuner.1",
            "tooltip.gammazone.gamma_tuner.2",
            "tooltip.gammazone.gamma_tuner.3");
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            MinecraftServer server = sp.getServer();
            if (server != null && !denied(sp)) {
                GammaZoneData data = GammaZoneData.get(server);
                GammaRegion region = GammaManager.findRegionForTuning(sp, data);
                if (region == null) {
                    sp.displayClientMessage(Component.literal("§c[伽马片区] §r你不在任何片区内，附近 "
                        + GammaConfig.TUNER_RANGE.get() + " 格内也没有片区"), true);
                } else {
                    double step = GammaConfig.GAMMA_STEP.get();
                    float min = GammaConfig.minGamma();
                    float max = Math.max(min, GammaConfig.maxGamma());
                    float old = region.gamma;
                    boolean down = sp.isShiftKeyDown();
                    double next = Math.round((old + (down ? -step : step)) * 1000.0D) / 1000.0D;
                    if (next < min) {
                        next = min;
                    }
                    if (next > max) {
                        next = max;
                    }
                    if (Math.abs(next - old) < 1.0E-6D) {
                        sp.displayClientMessage(Component.literal("§b[伽马片区] §r" + region.displayName()
                            + " 伽马已达" + (down ? "下限" : "上限") + " §e" + GammaManager.formatGamma(region.gamma)), true);
                    } else {
                        region.gamma = (float) next;
                        data.setDirty();
                        GammaManager.refreshAll(server);
                        sp.displayClientMessage(Component.literal("§b[伽马片区] §r" + region.displayName()
                            + " 伽马 §e" + GammaManager.formatGamma(old) + " §7→ §a"
                            + GammaManager.formatGamma(region.gamma)), true);
                    }
                }
            }
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }
}
