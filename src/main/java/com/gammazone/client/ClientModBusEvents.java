package com.gammazone.client;

import com.gammazone.GammaZoneMod;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.logging.LogUtils;

import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.slf4j.Logger;

/**
 * 客户端模组总线事件：注册 HUD、片区提示、光影亮度叠层图层与光影亮度曲线着色器（仅在物理客户端加载）。
 */
@EventBusSubscriber(modid = GammaZoneMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientModBusEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation HUD_LAYER =
        ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_hud");
    private static final ResourceLocation PROMPT_LAYER =
        ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_prompt");
    private static final ResourceLocation SHADER_BRIGHTNESS_LAYER =
        ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "shader_brightness");
    /** 光影模式屏幕空间亮度曲线着色器（加载失败时为 null，自动退回整屏叠层）。 */
    private static volatile ShaderInstance brightnessShader;

    private ClientModBusEvents() {
    }

    public static ShaderInstance getBrightnessShader() {
        return brightnessShader;
    }

    @SubscribeEvent
    public static void registerLayers(RegisterGuiLayersEvent event) {
        // 光影叠层放在所有 GUI 之下：只叠在已经画好的世界画面上，不影响快捷栏/聊天栏等
        event.registerBelowAll(SHADER_BRIGHTNESS_LAYER, ShaderBrightnessOverlay::renderGui);
        event.registerAboveAll(HUD_LAYER, ClientHudLayer::render);
        event.registerAboveAll(PROMPT_LAYER, ClientZoneMessages::render);
    }

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) {
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(), "gammazone_brightness",
                DefaultVertexFormat.POSITION_TEX);
            event.registerShader(shader, loaded -> brightnessShader = loaded);
        } catch (Throwable t) {
            LOGGER.warn("[{}] 光影亮度曲线着色器加载失败，将退回整屏叠层", GammaZoneMod.MODID, t);
        }
    }
}
