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
 * 客户端模组总线事件：注册 HUD、片区提示、光影亮度叠层图层与片区色彩调色着色器（仅在物理客户端加载）。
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
    /** 片区色彩调色着色器（加载失败时为 null，自动跳过色彩调色，不影响其他功能）。 */
    private static volatile ShaderInstance gradeShader;

    private ClientModBusEvents() {
    }

    public static ShaderInstance getGradeShader() {
        return gradeShader;
    }

    @SubscribeEvent
    public static void registerLayers(RegisterGuiLayersEvent event) {
        // 叠层放在所有 GUI 之下：只叠在已经画好的世界画面上，不影响快捷栏/聊天栏等
        event.registerBelowAll(SHADER_BRIGHTNESS_LAYER, ShaderBrightnessOverlay::renderGui);
        event.registerAboveAll(HUD_LAYER, ClientHudLayer::render);
        event.registerAboveAll(PROMPT_LAYER, ClientZoneMessages::render);
    }

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) {
        try {
            ShaderInstance shader = new ShaderInstance(event.getResourceProvider(), "gammazone_grade",
                DefaultVertexFormat.POSITION_TEX);
            event.registerShader(shader, loaded -> gradeShader = loaded);
        } catch (Throwable t) {
            LOGGER.warn("[{}] 片区色彩调色着色器加载失败，将跳过色彩调色", GammaZoneMod.MODID, t);
        }
    }
}
