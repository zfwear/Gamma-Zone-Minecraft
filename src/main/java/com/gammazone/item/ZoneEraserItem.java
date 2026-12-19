package com.gammazone.item;

import java.util.List;

import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaRegion;
import com.gammazone.GammaZoneData;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 片区清除器：右键删除玩家当前生效的片区；不在片区内时删除附近 tunerRange 格内最近的片区。需要管理权限。
 */
public class ZoneEraserItem extends ZoneToolItem {
    public ZoneEraserItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.zone_eraser.1",
            "tooltip.gammazone.zone_eraser.2");
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            MinecraftServer server = sp.getServer();
            if (server != null && !denied(sp)) {
                GammaZoneData data = GammaZoneData.get(server);
                ResourceLocation dim = level.dimension().location();
                List<GammaRegion> here = data.containing(dim, sp.blockPosition());
                GammaRegion target = here.isEmpty() ? null : here.get(0);
                if (target == null) {
                    target = data.nearest(dim, sp.position(), GammaConfig.TUNER_RANGE.get());
                }
                if (target == null) {
                    sp.displayClientMessage(Component.literal("§c[伽马片区] §r未找到可清除的片区（当前不在片区内，附近 "
                        + GammaConfig.TUNER_RANGE.get() + " 格内也没有）"), true);
                } else {
                    String desc = target.displayName() + " §7" + target.boundsString();
                    data.remove(target.id);
                    GammaManager.refreshAll(server);
                    sp.displayClientMessage(Component.literal("§a[伽马片区] §r已清除片区 §e" + desc), false);
                }
            }
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }
}
