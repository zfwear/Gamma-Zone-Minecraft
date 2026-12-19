package com.gammazone;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/**
 * 玩家使用"片区标尺"选择的两处角点（仅保存在服务端内存中，下线清除）。
 */
public final class SelectionManager {
    public static final class Selection {
        public ResourceLocation dimension;
        public BlockPos corner1;
        public BlockPos corner2;

        public boolean isCompleteFor(ResourceLocation dim) {
            return dimension != null && dimension.equals(dim) && corner1 != null && corner2 != null;
        }
    }

    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    private SelectionManager() {
    }

    public static Selection get(UUID playerId) {
        return SELECTIONS.get(playerId);
    }

    public static Selection getOrCreate(UUID playerId) {
        return SELECTIONS.computeIfAbsent(playerId, k -> new Selection());
    }

    /**
     * 标尺的顺序选点逻辑（不需要潜行）：
     * <ul>
     *   <li>还没有起点：把本次点击设为起点，返回 false；</li>
     *   <li>已有起点、还没有终点：把本次点击设为终点，选区完成，返回 true；</li>
     *   <li>已有完整选区：以本次点击作为新起点重新开始选区，返回 false。</li>
     * </ul>
     * 切换维度时自动清空旧选区。
     */
    public static boolean pickCorner(Selection sel, ResourceLocation dim, BlockPos pos) {
        if (!dim.equals(sel.dimension)) {
            sel.dimension = dim;
            sel.corner1 = null;
            sel.corner2 = null;
        }
        if (sel.corner1 == null) {
            sel.corner1 = pos;
            sel.corner2 = null;
            return false;
        }
        if (sel.corner2 == null) {
            sel.corner2 = pos;
            return true;
        }
        sel.corner1 = pos;
        sel.corner2 = null;
        return false;
    }

    public static void clear(UUID playerId) {
        Selection sel = SELECTIONS.get(playerId);
        if (sel != null) {
            sel.corner1 = null;
            sel.corner2 = null;
        }
    }

    public static void remove(UUID playerId) {
        SELECTIONS.remove(playerId);
    }
}
