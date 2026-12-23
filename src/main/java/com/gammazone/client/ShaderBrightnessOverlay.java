package com.gammazone.client;

import com.gammazone.GammaZoneMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

/**
 * 光影模式下的轻量全屏叠层。
 *
 * <p>伽马大于 1 的片区提亮已经改由 {@link ClientVirtualLight} 通过抬高客户端方块光照等级实现，
 * 光影包用自己的光照计算自然照亮暗处，不再做全屏提亮后处理（没有重影、也不会像硬叠夜视，几乎不占 GPU）。</p>
 *
 * <p>本类只保留两个轻量用途：</p>
 * <ul>
 *   <li>伽马小于 1 的压暗片区：在线性上整屏乘以压暗系数（光影本身不支持降低光照）；</li>
 *   <li>个人伽马固定开关开启时：按固定值做简单的整屏提亮/压暗。</li>
 * </ul>
 * <p>未开启光影时本类不做任何绘制，由 {@code LightTextureMixin} 改原版光照贴图的 gamma。</p>
 */
public final class ShaderBrightnessOverlay {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 个人固定整屏提亮时的加法叠加上限。 */
    private static final float LIFT_GAMMA_SPAN = 4.0F;
    private static final float MAX_LIFT = 0.85F;
    private static volatile boolean disableOverlay = false;

    private ShaderBrightnessOverlay() {
    }

    /** 伽马值对应的加法叠加量（0~MAX_LIFT）；伽马不大于 1 时不提亮。 */
    public static float liftForGamma(float gamma) {
        if (!(gamma > 1.0F)) {
            return 0.0F;
        }
        float t = Math.min(1.0F, (gamma - 1.0F) / LIFT_GAMMA_SPAN);
        return t * MAX_LIFT;
    }

    /** 伽马值小于 1 时对应的乘法压暗系数。 */
    public static float darkenFactorForGamma(float gamma) {
        if (!(gamma < 1.0F)) {
            return 1.0F;
        }
        return Math.max(0.05F, gamma);
    }

    /** 注册在 GUI 最底层图层：只叠在已经画好的世界画面上，不影响快捷栏/聊天栏等。 */
    public static void renderGui(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (disableOverlay) {
            return;
        }
        try {
            if (!ClientGammaState.usesGammaOverride()) {
                return;
            }
            float partial = deltaTracker == null ? 0.0F : deltaTracker.getGameTimeDeltaPartialTick(false);
            float gamma = ClientGammaState.getRenderGamma(partial);
            if (Math.abs(gamma - 1.0F) < 0.01F) {
                return;
            }
            if (!ShaderCompat.isShaderPackInUse()) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.level == null || mc.player == null) {
                return;
            }
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            ClientGammaState.markVisualApplied();
            graphics.flush();
            RenderSystem.enableBlend();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.depthMask(false);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            Matrix4f matrix = graphics.pose().last().pose();
            if (gamma > 1.0F) {
                float lift = liftForGamma(gamma);
                RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
                drawFullscreenQuad(matrix, width, height, lift, lift, lift, 1.0F);
            } else {
                float factor = darkenFactorForGamma(gamma);
                RenderSystem.blendFuncSeparate(GL11.GL_DST_COLOR, GL11.GL_ZERO, GL11.GL_ZERO, GL11.GL_ONE);
                drawFullscreenQuad(matrix, width, height, factor, factor, factor, 1.0F);
            }
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        } catch (Throwable t) {
            disableOverlay = true;
            LOGGER.warn("[{}] 光影模式亮度叠层失败，已禁用本机叠层（不会崩溃）", GammaZoneMod.MODID, t);
        }
    }

    private static void drawFullscreenQuad(Matrix4f matrix, float w, float h, float r, float g, float b, float a) {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        builder.addVertex(matrix, 0.0F, h, 0.0F).setColor(r, g, b, a);
        builder.addVertex(matrix, w, h, 0.0F).setColor(r, g, b, a);
        builder.addVertex(matrix, w, 0.0F, 0.0F).setColor(r, g, b, a);
        builder.addVertex(matrix, 0.0F, 0.0F, 0.0F).setColor(r, g, b, a);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }
}
