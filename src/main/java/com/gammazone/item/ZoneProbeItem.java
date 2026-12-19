package com.gammazone.item;

import java.util.List;

import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaRegion;
import com.gammazone.GammaZoneData;

import net.minecraft.ChatFormatting;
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
 * 片区探针：右键在聊天栏列出玩家所在片区及重叠顺序（不在片区内则列出附近最近的片区）；
 * 潜行+右键列出当前维度全部片区（最多 20 条）。需要管理权限。
 */
public class ZoneProbeItem extends ZoneToolItem {
    public ZoneProbeItem(Properties properties) {
        super(properties,
            "tooltip.gammazone.zone_probe.1",
            "tooltip.gammazone.zone_probe.2");
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            MinecraftServer server = sp.getServer();
            if (server != null && !denied(sp)) {
                GammaZoneData data = GammaZoneData.get(server);
                ResourceLocation dim = level.dimension().location();
                if (sp.isShiftKeyDown()) {
                    showAllInDimension(sp, data, dim);
                } else {
                    showHereOrNearby(sp, data, dim);
                }
            }
        }
        return InteractionResultHolder.success(player.getItemInHand(hand));
    }

    private static void showAllInDimension(ServerPlayer sp, GammaZoneData data, ResourceLocation dim) {
        List<GammaRegion> all = data.inDimension(dim);
        sp.sendSystemMessage(Component.literal("§b[伽马片区] §r当前维度（" + dim + "）共有 §e" + all.size() + " §r个片区：").withStyle(ChatFormatting.RESET));
        if (all.isEmpty()) {
            sp.sendSystemMessage(Component.literal(" §7暂无片区"));
            return;
        }
        all.sort(GammaZoneData.EFFECTIVE_ORDER);
        int limit = 20;
        for (int i = 0; i < all.size() && i < limit; i++) {
            sp.sendSystemMessage(describe(all.get(i)));
        }
        if (all.size() > limit) {
            sp.sendSystemMessage(Component.literal(" §7…… 还有 " + (all.size() - limit) + " 个，请用 /gammazone list 查看"));
        }
    }

    private static void showHereOrNearby(ServerPlayer sp, GammaZoneData data, ResourceLocation dim) {
        List<GammaRegion> here = data.containing(dim, sp.blockPosition());
        if (!here.isEmpty()) {
            GammaRegion effective = here.get(0);
            sp.sendSystemMessage(Component.literal("§b[伽马片区] §r你位于 §e" + here.size() + " §r个片区重叠处，生效的是 §e"
                + effective.displayName() + " §r(γ=" + GammaManager.formatGamma(effective.gamma) + ")"));
            for (GammaRegion r : here) {
                sp.sendSystemMessage(describe(r));
            }
            return;
        }
        List<GammaRegion> near = data.nearestList(dim, sp.position(), GammaConfig.TUNER_RANGE.get(), 3);
        if (near.isEmpty()) {
            sp.sendSystemMessage(Component.literal("§b[伽马片区] §r你不在任何片区内，附近 " + GammaConfig.TUNER_RANGE.get() + " 格内也没有片区"));
            return;
        }
        sp.sendSystemMessage(Component.literal("§b[伽马片区] §r你不在任何片区内；附近最近的片区："));
        for (GammaRegion r : near) {
            sp.sendSystemMessage(describe(r).copy().append(Component.literal(" §7| §r距离 " + Math.round(r.distanceTo(sp.position())) + " 格")));
        }
    }

    private static Component describe(GammaRegion r) {
        return Component.literal(" §e" + r.displayName()
            + " §7| §r" + r.boundsString()
            + " §7| §r尺寸 " + r.sizeString()
            + " §7| §r形状 " + r.shape.label
            + " §7| §r伽马 §a" + GammaManager.formatGamma(r.gamma)
            + " §7| §r优先级 " + r.priority);
    }
}
