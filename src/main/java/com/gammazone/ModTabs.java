package com.gammazone;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 独立的创造模式标签页"伽马片区"。
 *
 * <p>之前通过 BuildCreativeModeTabContentsEvent 把道具注入原版"工具与实用物品"标签页，
 * 在 NeoForge 21.1 下这些事件注入的物品会在创造搜索里重复出现；改为注册自己的标签页并用标准
 * displayItems 生成器填充（与其他模组一致），每个道具在标签页和创造搜索里都只出现一次。</p>
 */
public final class ModTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
        DeferredRegister.create(Registries.CREATIVE_MODE_TAB, GammaZoneMod.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = TABS.register("main",
        () -> CreativeModeTab.builder(CreativeModeTab.Row.TOP, 0)
            .title(Component.translatable("itemGroup.gammazone"))
            .icon(() -> new ItemStack(ModItems.GAMMA_CORE.get()))
            .displayItems((params, output) -> {
                output.accept(ModItems.ZONE_RULER.get());
                output.accept(ModItems.GAMMA_CORE.get());
                output.accept(ModItems.GAMMA_TUNER.get());
                output.accept(ModItems.ZONE_ERASER.get());
                output.accept(ModItems.ZONE_PROBE.get());
                output.accept(ModItems.ZONE_MANAGER.get());
            })
            .build());

    private ModTabs() {
    }
}
