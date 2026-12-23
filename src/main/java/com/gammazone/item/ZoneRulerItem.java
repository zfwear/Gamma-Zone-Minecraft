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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 片区标尺：右键第一次设起点，第二次设终点（无需潜行）；选区完成后再次右键会以该点重新开始选区。
 * 支持选中悬空空气：视线 64 格内指到方块就选该方块，没指到方块就选视线 64 格处的空气方块（手持标尺时客户端会显示 1x1x1 选取框）。
 * 潜行+右键：清除选区。需要管理权限。
 */
public class ZoneRulerItem extends ZoneToolItem {
    /** 标尺选点的最远距离（格）：也用于空气方块选点。 */
    public static final double RULER_RANGE = 64.0D;

    public ZoneRulerItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.zone_ruler.1",
            "tooltip.gammazone.zone_ruler.2",
            "tooltip.gammazone.zone_ruler.3");
    }

    /**
     * 计算标尺当前指向的方块位置：视线范围内先找固体方块，找不到就取视线尽头处的空气方块。
     */
    public static BlockPos computeTarget(Level level, Player player) {
        Vec3 eye = player.getEyePosition(1.0F);
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(RULER_RANGE));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            return hit.getBlockPos();
        }
        return BlockPos.containing(eye.add(look.scale(RULER_RANGE - 0.01D)));
    }

    private static void selectCorner(Player player, Level level, BlockPos pos) {
        ResourceLocation dim = level.dimension().location();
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
            msg.append(" §7| §r拿着§e伽马值片区核心§r右键即可创建；再右键可重新选择起点");
        } else {
            msg.append("起点 已设为 §e")
                .append(pos.getX()).append(", ").append(pos.getY()).append(", ").append(pos.getZ())
                .append(" §7| §r再右键（可对准悬空空气）设置终点");
        }
        player.displayClientMessage(Component.literal(msg.toString()), true);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (!ctx.getLevel().isClientSide && !deniedCreate(player)) {
            selectCorner(player, ctx.getLevel(), computeTarget(ctx.getLevel(), player));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide) {
            if (player.isShiftKeyDown()) {
                if (!deniedCreate(player)) {
                    SelectionManager.clear(player.getUUID());
                    player.displayClientMessage(Component.literal("§b[伽马片区] §r已清除选区"), true);
                }
            } else if (!deniedCreate(player)) {
                selectCorner(player, level, computeTarget(level, player));
            }
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }
}
