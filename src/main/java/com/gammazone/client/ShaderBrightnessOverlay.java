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
 * 光影开启时的伽马片区亮度实现（客户端渲染层）。
 *
 * <p>开启 Iris 光影包后，世界画面由光影管线自行计算光照，原版光照贴图里的 gamma 不再参与最终成像，
 * 因此不能靠改 gamma 达到提亮效果。1.0.1 起改为在 GUI 渲染阶段的最底层图层绘制整屏颜色叠加
 * （不关闭光影、不修改光影包，也不在 GameRenderer 的世界渲染管线里改投影/帧缓冲状态，
 * 避免和路径追踪等重光影包冲突）：</p>
 * <ul>
 *   <li>当前伽马 &gt; 1：加法混合叠加（加多少随伽马值增大，最多 +0.85），整体提亮、抬升暗部；</li>
 *   <li>当前伽马 &lt; 1：乘法混合压暗（系数 = 伽马值，最低 0.05），用于偏暗片区。</li>
 * </ul>
 *
 * <p>叠加使用 {@link ClientGammaState#getGamma()} 的当前插值结果，因此平滑过渡在光影下同样生效。
 * 绘制过程整体包在 try/catch 中：若某个光影包导致叠层绘制异常，只禁用本机叠层并记录日志，不会让游戏闪退。</p>
 */
public final class ShaderBrightnessOverlay {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 伽马值从 1.0 提升到 1.0 + LIFT_GAMMA_SPAN 时，叠加亮度线性达到 MAX_LIFT。 */
    private static final float LIFT_GAMMA_SPAN = 4.0F;
    private static final float MAX_LIFT = 0.85F;
    /** 叠层绘制异常后禁用本机叠层，避免每帧反复报错。 */
    private static boolean disableOverlay = false;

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

    /**
     * 注册在 GUI 最底层图层（在快捷栏、聊天栏等所有原版 GUI 之前绘制）：
     * 此时世界画面已经在主帧缓冲里，且光影管线已经结束，绘制整屏叠层不会干扰光影渲染流程。
     */
    public static void renderGui(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (disableOverlay) {
            return;
        }
        try {
            renderGuiUnsafe(graphics);
        } catch (Throwable t) {
            disableOverlay = true;
            LOGGER.warn("[{}] 光影模式亮度叠层绘制失败，已禁用本机叠层（不影响其他功能）", GammaZoneMod.MODID, t);
        }
    }

    private static void renderGuiUnsafe(GuiGraphics graphics) {
        if (!ClientGammaState.isActive()) {
            return;
        }
        float gamma = ClientGammaState.getGamma();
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

        // 确实要绘制了：向服务端回执“渲染生效”
        ClientGammaState.markVisualApplied();

        // 先冲刷之前缓冲的 GUI 绘制，再画整屏叠层，最后让后续 GUI 图层正常画在上面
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
