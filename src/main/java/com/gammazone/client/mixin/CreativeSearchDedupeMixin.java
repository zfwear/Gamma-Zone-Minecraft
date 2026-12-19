package com.gammazone.client.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.searchtree.SearchTree;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 修复原版创造搜索的重复显示。
 *
 * <p>原版 {@code SearchTree.plainText} 会把物品名称和每一条提示文字分别加入后缀数组索引，
 * 因此同一物品的文字里搜索词出现 N 次，搜索结果里就会显示 N 个同样的物品
 * （例如"伽马值片区核心"名称 + 提示第 3 行各含一次"伽马"→ 显示 2 个）。
 * 这里在 {@code CreativeModeInventoryScreen.refreshSearchResults()} 获取搜索结果后按
 * "物品 + 数据组件"去重，保持首次出现的顺序，对所有物品生效。</p>
 */
@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeSearchDedupeMixin {
    @Redirect(
        method = "refreshSearchResults",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/searchtree/SearchTree;search(Ljava/lang/String;)Ljava/util/List;"
        )
    )
    private List<ItemStack> gammazone$dedupeSearch(SearchTree<ItemStack> tree, String query) {
        List<ItemStack> raw = tree.search(query);
        if (raw == null || raw.size() <= 1) {
            return raw;
        }
        Set<ItemStack> unique = ItemStackLinkedSet.createTypeAndComponentsSet();
        unique.addAll(raw);
        if (unique.size() == raw.size()) {
            return raw;
        }
        return new ArrayList<>(unique);
    }
}
