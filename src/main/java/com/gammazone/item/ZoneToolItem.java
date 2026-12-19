package com.gammazone.item;

import java.util.List;

import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 片区道具基类：统一追加灰色说明文本（使用 lang 键），并提供服务端权限检查。
 */
public abstract class ZoneToolItem extends Item {
    private final String[] tooltipKeys;

    protected ZoneToolItem(Properties properties, String... tooltipKeys) {
        super(properties);
        this.tooltipKeys = tooltipKeys;
    }

    /**
     * 服务端权限检查：无权限时向玩家提示并返回 true（调用方应直接中止本次道具操作）。
     * 权限等级由配置 requiredPermissionLevel 决定（默认 2 = 管理员/OP）。
     */
    protected static boolean denied(Player player) {
        if (player == null || player.level().isClientSide) {
            return false;
        }
        if (GammaManager.canManage(player)) {
            return false;
        }
        player.displayClientMessage(Component.literal("§c[伽马片区] §r权限不足：需要权限等级 "
            + GammaConfig.REQUIRED_PERMISSION_LEVEL.get() + "（管理员/OP）才能使用片区道具"), true);
        return true;
    }

    /**
     * 标尺/核心的权限检查：管理员可用；非管理员只有在配置开放了"非管理员最大放置尺寸"
     * （nonAdminMaxX/Y/Z 均大于 0）时才能用于选点与创建片区。
     */
    protected static boolean deniedCreate(Player player) {
        if (player == null || player.level().isClientSide) {
            return false;
        }
        if (GammaManager.canManage(player) || GammaConfig.nonAdminCreationAllowed()) {
            return false;
        }
        player.displayClientMessage(Component.literal("§c[伽马片区] §r权限不足：需要权限等级 "
            + GammaConfig.REQUIRED_PERMISSION_LEVEL.get() + "（管理员/OP），或未开放非管理员创建片区"), true);
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        for (String key : tooltipKeys) {
            tooltip.add(Component.translatable(key).withStyle(ChatFormatting.GRAY));
        }
        super.appendHoverText(stack, context, tooltip, flag);
    }
}
