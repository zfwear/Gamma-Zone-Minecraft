package com.gammazone.client;

import com.gammazone.GammaZoneMod;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

/**
 * 客户端模组总线事件：注册 HUD 与片区提示图层（仅在物理客户端加载）。
 */
@EventBusSubscriber(modid = GammaZoneMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientModBusEvents {
    private static final ResourceLocation HUD_LAYER =
        ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_hud");
    private static final ResourceLocation PROMPT_LAYER =
        ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_prompt");

    private ClientModBusEvents() {
    }

    @SubscribeEvent
    public static void registerLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(HUD_LAYER, ClientHudLayer::render);
        event.registerAboveAll(PROMPT_LAYER, ClientZoneMessages::render);
    }
}
