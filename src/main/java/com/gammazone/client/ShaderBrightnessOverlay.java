package com.gammazone.client;

import com.gammazone.GammaZoneMod;
import com.mojang.blaze3d.shaders.Uniform;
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
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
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
    /** 色彩调色着色器失败后禁用色彩调色。 */
    private static volatile boolean disableGrade = false;
    // 色彩调色用的临时帧缓冲与纹理
    private static int gradeTextureId = -1;
    private static int gradeFboId = -1;
    private static int gradeWidth = -1;
    private static int gradeHeight = -1;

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
        if (disableOverlay && disableGrade) {
            return;
        }
        try {
            if (ShaderCompat.isPathTracingSafeSkip()) {
                return;
            }
            float partial = deltaTracker == null ? 0.0F : deltaTracker.getGameTimeDeltaPartialTick(false);
            // 片区色彩调色（提亮 + 色彩特化片区）：仅所在片区启用，渲染线程原地做一次拷贝+调色
            if (!disableGrade && ClientGammaState.isColorActive(partial)) {
                try {
                    if (renderGradePass(graphics, partial)) {
                        ClientGammaState.markVisualApplied();
                    }
                } catch (Throwable t) {
                    disableGrade = true;
                    cleanupGradeTarget();
                    LOGGER.warn("[{}] 片区色彩调色失败，已跳过色彩调色（不影响其他功能）", GammaZoneMod.MODID, t);
                }
            }
            if (disableOverlay) {
                return;
            }
            if (!ClientGammaState.usesGammaOverride()) {
                return;
            }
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

    /** 片区色彩调色通道：主帧缓冲颜色 → 临时纹理 → 自定义核心着色器调色 → 写回主帧缓冲（禁用混合，避免重影）。 */
    private static boolean renderGradePass(GuiGraphics graphics, float partialTick) {
        ShaderInstance shader = ClientModBusEvents.getGradeShader();
        if (shader == null || shader.getUniform("Strength") == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getWindow() == null) {
            return false;
        }
        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0 || !ensureGradeTarget(width, height)) {
            return false;
        }
        float[] p = ClientGammaState.getRenderColor(partialTick);
        if (p == null || p.length < 6 || p[5] <= 0.004F) {
            return false;
        }
        graphics.flush();

        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevDraw);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, gradeFboId);
        GL30.glBlitFramebuffer(0, 0, gradeWidth, gradeHeight, 0, 0, gradeWidth, gradeHeight,
            GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);

        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        setUniform(shader, "Exposure", p[0]);
        setUniform(shader, "Contrast", p[1]);
        setUniform(shader, "Saturation", p[2]);
        setUniform(shader, "Vibrance", p[3]);
        setUniform(shader, "Temperature", p[4]);
        setUniform(shader, "Strength", p[5]);
        RenderSystem.setShader(() -> shader);
        RenderSystem.setShaderTexture(0, gradeTextureId);

        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder builder = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.addVertex(-1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F);
        builder.addVertex(1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F);
        builder.addVertex(1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F);
        builder.addVertex(-1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F);
        BufferUploader.drawWithShader(builder.buildOrThrow());

        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        return true;
    }

    private static void setUniform(ShaderInstance shader, String name, float value) {
        Uniform u = shader.getUniform(name);
        if (u != null) {
            u.set(value);
        }
    }

    private static boolean ensureGradeTarget(int width, int height) {
        if (gradeFboId != -1 && gradeWidth == width && gradeHeight == height) {
            return true;
        }
        int maxTex = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        if (maxTex > 0 && (width > maxTex || height > maxTex)) {
            return false;
        }
        cleanupGradeTarget();
        int tex = GL11.glGenTextures();
        int fbo = GL30.glGenFramebuffers();
        if (tex == 0 || fbo == 0) {
            if (tex != 0) {
                GL11.glDeleteTextures(tex);
            }
            if (fbo != 0) {
                GL30.glDeleteFramebuffers(fbo);
            }
            return false;
        }
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int prevFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            GL30.glDeleteFramebuffers(fbo);
            GL11.glDeleteTextures(tex);
            return false;
        }
        gradeTextureId = tex;
        gradeFboId = fbo;
        gradeWidth = width;
        gradeHeight = height;
        return true;
    }

    private static void cleanupGradeTarget() {
        if (gradeFboId != -1) {
            GL30.glDeleteFramebuffers(gradeFboId);
            gradeFboId = -1;
        }
        if (gradeTextureId != -1) {
            GL11.glDeleteTextures(gradeTextureId);
            gradeTextureId = -1;
        }
        gradeWidth = -1;
        gradeHeight = -1;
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
