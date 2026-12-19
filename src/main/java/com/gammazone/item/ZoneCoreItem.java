package com.gammazone.item;

import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaRegion;
import com.gammazone.GammaZoneData;
import com.gammazone.SelectionManager;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * 伽马值片区核心：
 * <ul>
 *   <li>管理员站在已有片区内、直接右键（不潜行）：打开当前生效片区的设置界面；</li>
 *   <li>片区外右键，或任意位置潜行+右键：按选区创建片区；没有完整选区且对准方块时，以该方块为中心按默认半径创建立方片区。</li>
 * </ul>
 * 管理员不受尺寸限制；非管理员需要配置开放 nonAdminMaxX/Y/Z，且单次创建的 X×Y×Z 不能超过上限。
 * 按选区创建一次后立即清除选区；与已有片区范围完全相同时拒绝创建。
 */
public class ZoneCoreItem extends ZoneToolItem {
    public ZoneCoreItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.gamma_core.1",
            "tooltip.gammazone.gamma_core.2",
            "tooltip.gammazone.gamma_core.3");
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (!ctx.getLevel().isClientSide) {
            handleUse(player, ctx.getLevel(), ctx.getClickedPos());
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide) {
            handleUse(player, level, null);
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }

    private static void handleUse(Player player, Level level, BlockPos clicked) {
        if (deniedCreate(player)) {
            return;
        }
        boolean admin = GammaManager.canManage(player);
        if (admin && player instanceof ServerPlayer sp && !sp.isShiftKeyDown()) {
            GammaRegion current = GammaManager.getRegionAt(sp);
            if (current != null) {
                GammaManager.openSettings(sp, current);
                return;
            }
        }
        createRegion(player, level, clicked, admin);
    }

    private static void createRegion(Player player, Level level, BlockPos clicked, boolean admin) {
        MinecraftServer server = level.getServer();
        if (server == null) {
            return;
        }
        ResourceLocation dim = level.dimension().location();
        SelectionManager.Selection sel = SelectionManager.get(player.getUUID());

        BlockPos a;
        BlockPos b;
        boolean fromSelection = false;
        if (sel != null && sel.isCompleteFor(dim)) {
            a = sel.corner1;
            b = sel.corner2;
            fromSelection = true;
        } else if (clicked != null) {
            int r = GammaConfig.DEFAULT_RADIUS.get();
            int minY = level.getMinBuildHeight();
            int maxY = level.getMaxBuildHeight() - 1;
            a = new BlockPos(clicked.getX() - r, Math.max(minY, clicked.getY() - r), clicked.getZ() - r);
            b = new BlockPos(clicked.getX() + r, Math.min(maxY, clicked.getY() + r), clicked.getZ() + r);
        } else {
            player.displayClientMessage(Component.literal(
                "§c[伽马片区] §r没有完整选区：先用§e片区标尺§r选好两个角点，或对准一个方块右键按默认半径创建"), true);
            return;
        }

        // 最终范围：管理员按默认全高设置展开；非管理员不套用默认全高，按实际尺寸计算
        BlockPos[] cand;
        if (admin) {
            cand = GammaManager.candidateBounds(level, a, b);
        } else {
            cand = new BlockPos[]{
                new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ())),
                new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()))};
        }

        GammaZoneData data = GammaZoneData.get(server);

        if (!admin) {
            int dx = cand[1].getX() - cand[0].getX() + 1;
            int dy = cand[1].getY() - cand[0].getY() + 1;
            int dz = cand[1].getZ() - cand[0].getZ() + 1;
            int mx = GammaConfig.NON_ADMIN_MAX_X.get();
            int my = GammaConfig.NON_ADMIN_MAX_Y.get();
            int mz = GammaConfig.NON_ADMIN_MAX_Z.get();
            if (!GammaManager.fitLimit(dx, dy, dz, mx, my, mz)) {
                if (fromSelection) {
                    SelectionManager.clear(player.getUUID());
                }
                boolean disabled = mx <= 0 || my <= 0 || mz <= 0;
                player.displayClientMessage(Component.literal("§c[伽马片区] §r非管理员单次最多放置 §e"
                    + mx + "×" + my + "×" + mz + " §c的片区，当前为 §e" + dx + "×" + dy + "×" + dz
                    + (disabled ? " §c（当前未开放非管理员创建）" : "")), false);
                return;
            }
        }

        // 完全相同的片区不允许重复创建；核心按选区创建一次后即清除选区，想再建需重新选点
        GammaRegion identical = data.findIdentical(dim, cand[0], cand[1]);
        if (identical != null) {
            if (fromSelection) {
                SelectionManager.clear(player.getUUID());
            }
            player.displayClientMessage(Component.literal("§c[伽马片区] §r已存在完全相同的片区 §e"
                + identical.displayName() + " §7" + identical.boundsString()
                + " §c，不能重复创建" + (fromSelection ? "（选区已清除）" : "")), false);
            return;
        }

        int maxZones = GammaConfig.MAX_ZONES.get();
        if (data.size() >= maxZones) {
            if (fromSelection) {
                SelectionManager.clear(player.getUUID());
            }
            player.displayClientMessage(Component.literal("§c[伽马片区] 片区数量已达上限 " + maxZones + "，请先清除不用的片区"), true);
            return;
        }

        if (fromSelection) {
            SelectionManager.clear(player.getUUID());
        }

        float gamma = GammaConfig.clampGamma(GammaConfig.DEFAULT_GAMMA.get());
        GammaRegion region = data.add(dim, a, b, gamma, 0, null);
        GammaManager.applyCreationDefaults(region, level);
        if (!admin && region.fullHeight) {
            // 非管理员创建的片区不套用默认全高，保持其实际选区高度
            region.setFullHeight(false, level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        }
        data.setDirty();
        GammaManager.refreshAll(server);

        player.displayClientMessage(Component.literal("§a[伽马片区] §r已创建 §e" + region.displayName()
            + " §7" + region.boundsString()
            + " §r尺寸 §e" + region.sizeString()
            + " §r伽马 §e" + GammaManager.formatGamma(gamma)
            + " §r平滑 " + (region.smooth ? "§a开(" + GammaManager.formatGamma(region.smoothSpeed) + "/秒)" : "§c关")
            + " §r全高 " + (region.fullHeight ? "§a开" : "§c关")
            + (fromSelection ? " §7| §r选区已清除，再次创建需重新选点" : "")
            + (admin ? " §7| 在片区内直接右键核心可打开设置" : "")), false);
    }
}
