package com.gammazone.client;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.GL11;

/**
 * 光影开启时的伽马片区亮度实现（客户端渲染层）。
 *
 * <p>开启 Iris 光影包后，世界画面由光影管线自行计算光照，原版光照贴图里的 gamma 不再参与最终成像，
 * 因此不能靠改 gamma 达到提亮效果。这里在世界画面渲染完成之后、GUI 绘制之前，
 * 直接对主帧缓冲做一次全屏颜色叠加（不关闭光影、不修改光影包）：</p>
 * <ul>
 *   <li>当前伽马 &gt; 1：加法混合叠加（加多少随伽马值增大，最多 +0.85），整体提亮、抬升暗部，
 *       相当于更强的"全局亮度"；</li>
 *   <li>当前伽马 &lt; 1：乘法混合压暗（系数 = 伽马值，最低 0.05），用于偏暗片区。</li>
 * </ul>
 *
 * <p>未开启光影时本类不做任何绘制，仍由 {@code LightTextureMixin} 改写原版光照贴图的 gamma。
 * 叠加使用 {@link ClientGammaState#getGamma()} 的当前插值结果，因此平滑过渡在光影下同样生效。</p>
 */
public final class ShaderBrightnessOverlay {
    /** 伽马值从 1.0 提升到 1.0 + LIFT_GAMMA_SPAN 时，叠加亮度线性达到 MAX_LIFT。 */
    private static final float LIFT_GAMMA_SPAN = 4.0F;
    private static final float MAX_LIFT = 0.85F;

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
     * 在 GameRenderer 完成世界渲染并绑定主帧缓冲之后调用（仅在检测到光影包启用时真正绘制）。
     */
    public static void postProcessWorld() {
        float gamma = ClientGammaState.getGamma();
        if (Math.abs(gamma - 1.0F) < 0.01F) {
            return;
        }
        if (!ShaderCompat.isShaderPackInUse()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) {
            return;
        }
        Window window = mc.getWindow();
        int width = window.getGuiScaledWidth();
        int height = window.getGuiScaledHeight();
        if (width <= 0 || height <= 0) {
            return;
        }

        RenderSystem.viewport(0, 0, window.getWidth(), window.getHeight());
        RenderSystem.disableScissor();
        RenderSystem.setProjectionMatrix(
            new Matrix4f().setOrtho(0.0F, (float) width, (float) height, 0.0F, 1000.0F, 21000.0F),
            VertexSorting.ORTHOGRAPHIC_Z);
        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.translation(0.0F, 0.0F, -11000.0F);
        RenderSystem.applyModelViewMatrix();

        RenderSystem.enableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        // 光影模式下实际绘制了整帧提亮/压暗层，向服务端回执“渲染生效”
        ClientGammaState.markVisualApplied();

        if (gamma > 1.0F) {
            float lift = liftForGamma(gamma);
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ZERO, GL11.GL_ONE);
            drawFullscreenQuad(width, height, lift, lift, lift, 1.0F);
        } else {
            float factor = darkenFactorForGamma(gamma);
            RenderSystem.blendFuncSeparate(GL11.GL_DST_COLOR, GL11.GL_ZERO, GL11.GL_ZERO, GL11.GL_ONE);
            drawFullscreenQuad(width, height, factor, factor, factor, 1.0F);
        }

        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        stack.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    private static void drawFullscreenQuad(float w, float h, float r, float g, float b, float a) {
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Matrix4f pose = new Matrix4f();
        builder.addVertex(pose, 0.0F, h, 0.0F).setColor(r, g, b, a);
        builder.addVertex(pose, w, h, 0.0F).setColor(r, g, b, a);
        builder.addVertex(pose, w, 0.0F, 0.0F).setColor(r, g, b, a);
        builder.addVertex(pose, 0.0F, 0.0F, 0.0F).setColor(r, g, b, a);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }
}
