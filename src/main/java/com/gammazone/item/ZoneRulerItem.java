package com.gammazone.item;

import com.gammazone.GammaManager;
import com.gammazone.SelectionManager;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * 片区标尺：右键方块第一次设起点，第二次设终点（无需潜行）；选区完成后再次右键方块会以该点重新开始选区。
 * 潜行+右键空气：清除选区。需要管理权限。
 */
public class ZoneRulerItem extends ZoneToolItem {
    public ZoneRulerItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.zone_ruler.1",
            "tooltip.gammazone.zone_ruler.2",
            "tooltip.gammazone.zone_ruler.3");
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (!ctx.getLevel().isClientSide && !deniedCreate(player)) {
            BlockPos pos = ctx.getClickedPos().immutable();
            ResourceLocation dim = ctx.getLevel().dimension().location();
            SelectionManager.Selection sel = SelectionManager.getOrCreate(player.getUUID());
            boolean completed = SelectionManager.pickCorner(sel, dim, pos);

            StringBuilder msg = new StringBuilder("§b[伽马片区] §r");
            if (completed) {
                msg.append("终点 已设为 §e")
                    .append(pos.getX()).append(", ").append(pos.getY()).append(", ").append(pos.getZ());
                int dx = Math.abs(sel.corner1.getX() - sel.corner2.getX()) + 1;
                int dy = Math.abs(sel.corner1.getY() - sel.corner2.getY()) + 1;
                int dz = Math.abs(sel.corner1.getZ() - sel.corner2.getZ()) + 1;
                double volume = (double) dx * (double) dy * (double) dz;
                msg.append(" §7| §r选区 §e").append(dx).append("×").append(dy).append("×").append(dz)
                    .append(" §7(").append(GammaManager.formatGamma((float) volume)).append(" 格)");
                msg.append(" §7| §r拿着§e伽马值片区核心§r右键即可创建；再右键方块可重新选择起点");
            } else {
                msg.append("起点 已设为 §e")
                    .append(pos.getX()).append(", ").append(pos.getY()).append(", ").append(pos.getZ())
                    .append(" §7| §r再右键方块设置终点");
            }
            player.displayClientMessage(Component.literal(msg.toString()), true);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && player.isShiftKeyDown() && !deniedCreate(player)) {
            SelectionManager.clear(player.getUUID());
            player.displayClientMessage(Component.literal("§b[伽马片区] §r已清除选区"), true);
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }
}
