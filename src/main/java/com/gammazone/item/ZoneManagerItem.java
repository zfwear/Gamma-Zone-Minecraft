package com.gammazone.item;

import com.gammazone.GammaManager;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 片区管理器：右键打开"伽马片区管理"界面，列出当前维度的片区并可执行
 * 传送 / 复制到此 / 移到此 / 删除。需要管理权限。
 */
public class ZoneManagerItem extends ZoneToolItem {
    public ZoneManagerItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.zone_manager.1",
            "tooltip.gammazone.zone_manager.2");
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            if (!denied(sp)) {
                GammaManager.sendZoneList(sp);
            }
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }
}
