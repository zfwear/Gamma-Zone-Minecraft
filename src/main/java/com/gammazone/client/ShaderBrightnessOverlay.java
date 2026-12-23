package com.gammazone.client;

import com.gammazone.GammaNetwork.BoostZone;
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
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

/**
 * 光影开启时的伽马片区亮度实现（客户端渲染层）。
 *
 * <p>开启 Iris 光影包后，世界画面由光影管线自行计算光照，原版光照贴图里的 gamma 不再参与最终成像。
 * 因为要同时兼容“服务器的统一光影包”和玩家自己安装的各种光影包（包括路径追踪），这里不修改任何
 * 光影包内部管线，而是在世界画面与光影合成全部完成后、GUI 最底层图层里做屏幕空间后处理：</p>
 *
 * <ol>
 *   <li>首选：把主帧缓冲颜色拷贝到临时纹理，用自定义核心着色器做亮度曲线
 *       `rgb = pow(rgb, 1 / Gamma)`（Gamma &gt; 1 提亮暗部且保留黑位与高光，Gamma &lt; 1 压暗），再整屏写回；</li>
 *   <li>兜底：若自定义着色器缺失或绘制异常，退回单次整屏加法（提亮）/乘法（压暗）叠层；</li>
 *   <li>两种路径都包在 try/catch 里，出错只禁用本机叠层并记录日志，不会让游戏闪退。</li>
 * </ol>
 *
 * <p>叠加使用 {@link ClientGammaState#getGamma()} 的当前插值结果，因此平滑过渡在光影下同样生效。
 * 未开启光影时本类不做任何绘制，仍由 {@code LightTextureMixin} 改原版光照贴图的 gamma。</p>
 */
public final class ShaderBrightnessOverlay {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 兜底加法叠层：伽马值从 1.0 提升到 1.0 + LIFT_GAMMA_SPAN 时，叠加亮度线性达到 MAX_LIFT。 */
    private static final float LIFT_GAMMA_SPAN = 4.0F;
    private static final float MAX_LIFT = 0.85F;
    /** 曲线后处理失败后禁用曲线路径，改用兜底叠层。 */
    private static boolean disableCurve = false;
    /** 兜底叠层也失败后禁用本机全部光影叠层。 */
    private static boolean disableOverlay = false;

    // 屏幕空间后处理用的临时颜色纹理与帧缓冲
    private static int copyTextureId = -1;
    private static int copyFboId = -1;
    private static int copyWidth = -1;
    private static int copyHeight = -1;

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
     * 此时世界画面已经在主帧缓冲里，且光影管线已经结束，绘制整屏后处理不会干扰光影渲染流程。
     */
    public static void renderGui(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (disableOverlay) {
            return;
        }
        try {
            float partial = deltaTracker == null ? 0.0F : deltaTracker.getGameTimeDeltaPartialTick(false);
            float gamma = activeGammaOrNaN(partial);
            if (Float.isNaN(gamma)) {
                return;
            }
            if (!disableCurve && ClientModBusEvents.getBrightnessShader() != null) {
                try {
                    if (renderCurvePass(graphics, gamma, partial)) {
                        return;
                    }
                } catch (Throwable t) {
                    disableCurve = true;
                    cleanupCopyTarget();
                    LOGGER.warn("[{}] 光影亮度曲线后处理失败，已改为整屏叠层兜底", GammaZoneMod.MODID, t);
                }
            }
            renderSimpleOverlay(graphics, gamma);
        } catch (Throwable t) {
            disableOverlay = true;
            cleanupCopyTarget();
            LOGGER.warn("[{}] 光影模式亮度处理失败，已禁用本机光影亮度层（不影响其他功能）", GammaZoneMod.MODID, t);
        }
    }

    /** 满足绘制条件时返回按帧插值后的当前伽马值，否则返回 NaN（不绘制）。 */
    private static float activeGammaOrNaN(float partialTick) {
        if (!ClientGammaState.isActive()) {
            return Float.NaN;
        }
        float gamma = ClientGammaState.getRenderGamma(partialTick);
        if (Math.abs(gamma - 1.0F) < 0.01F) {
            return Float.NaN;
        }
        if (!ShaderCompat.isShaderPackInUse()) {
            return Float.NaN;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return Float.NaN;
        }
        if (mc.getWindow().getWidth() <= 0 || mc.getWindow().getHeight() <= 0
            || mc.getWindow().getGuiScaledWidth() <= 0 || mc.getWindow().getGuiScaledHeight() <= 0) {
            return Float.NaN;
        }
        return gamma;
    }

    /** 首选路径：屏幕空间亮度曲线后处理。返回 false 表示当前无法走曲线路径（回退到整屏叠层）。 */
    private static boolean renderCurvePass(GuiGraphics graphics, float gamma, float partialTick) {
        ShaderInstance shader = ClientModBusEvents.getBrightnessShader();
        if (shader == null) {
            return false;
        }
        if (shader.getUniform("FullGamma") == null || shader.getUniform("FullMode") == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        int width = mc.getWindow().getWidth();
        int height = mc.getWindow().getHeight();
        if (width <= 0 || height <= 0 || !ensureCopyTarget(width, height)) {
            return false;
        }

        ClientGammaState.markVisualApplied();
        graphics.flush();

        // 1) 把主帧缓冲（当前绘制 FBO）的颜色拷贝到临时纹理
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevDraw);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copyFboId);
        GL30.glBlitFramebuffer(0, 0, copyWidth, copyHeight, 0, 0, copyWidth, copyHeight,
            GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);

        // 2) 用自定义曲线着色器把处理后的画面覆盖写回主帧缓冲
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        applyCurveUniforms(shader, gamma, width, height, partialTick);
        RenderSystem.setShader(() -> shader);
        RenderSystem.setShaderTexture(0, copyTextureId);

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
        // 给后续 GUI 图层留一个安全的默认着色器
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        return true;
    }

    /** 兜底路径：整屏加法（提亮）或乘法（压暗）叠层，不依赖自定义着色器。 */
    private static void renderSimpleOverlay(GuiGraphics graphics, float gamma) {
        ClientGammaState.markVisualApplied();
        graphics.flush();
        RenderSystem.enableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Matrix4f matrix = graphics.pose().last().pose();
        int width = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        int height = Minecraft.getInstance().getWindow().getGuiScaledHeight();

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

    /**
     * 设置亮度曲线着色器参数：
     * - 人在片区内（或开启个人伽马固定）：FullMode=1，整屏曲线；
     * - 人在片区外且开启了“视野外可见提亮”的片区在视野内：FullMode=0，传入最多 4 个可见片区，
     *   由着色器按像素射线判断是否命中片区，只提亮画面里属于片区的部分。
     */
    private static void applyCurveUniforms(ShaderInstance shader, float gamma, int width, int height, float partialTick) {
        boolean masked = ClientGammaState.isBoostActive() && !ClientGammaState.isServerActive();
        float[] zoneData = new float[32];
        int zoneCount = 0;
        if (masked) {
            for (BoostZone z : ClientGammaState.getBoostZones()) {
                if (zoneCount >= 4) {
                    break;
                }
                if (!ClientVisibleZones.isZoneVisible(z.minX(), z.minY(), z.minZ(), z.maxX(), z.maxY(), z.maxZ())) {
                    continue;
                }
                int b = zoneCount * 8;
                zoneData[b] = z.minX();
                zoneData[b + 1] = z.minY();
                zoneData[b + 2] = z.minZ();
                zoneData[b + 3] = z.maxX() + 1.0F;
                zoneData[b + 4] = z.maxY() + 1.0F;
                zoneData[b + 5] = z.maxZ() + 1.0F;
                zoneData[b + 6] = z.shape();
                zoneData[b + 7] = ClientGammaState.getBoostVisualGamma(z.zoneId(), partialTick);
                zoneCount++;
            }
            if (zoneCount == 0) {
                masked = false;
            }
        }
        setFloat(shader, "FullMode", masked ? 0.0F : 1.0F);
        setFloat(shader, "FullGamma", gamma);
        setFloat(shader, "ZoneCount", (float) zoneCount);
        if (masked) {
            setFloats(shader, "ZoneData", zoneData);
        }
        Vec3 cam = ClientVisibleZones.getCameraPos();
        setFloat(shader, "CamPosX", (float) cam.x);
        setFloat(shader, "CamPosY", (float) cam.y);
        setFloat(shader, "CamPosZ", (float) cam.z);
        setFloat(shader, "CamLookX", ClientVisibleZones.getLookX());
        setFloat(shader, "CamLookY", ClientVisibleZones.getLookY());
        setFloat(shader, "CamLookZ", ClientVisibleZones.getLookZ());
        setFloat(shader, "CamUpX", ClientVisibleZones.getUpX());
        setFloat(shader, "CamUpY", ClientVisibleZones.getUpY());
        setFloat(shader, "CamUpZ", ClientVisibleZones.getUpZ());
        setFloat(shader, "CamLeftX", ClientVisibleZones.getLeftX());
        setFloat(shader, "CamLeftY", ClientVisibleZones.getLeftY());
        setFloat(shader, "CamLeftZ", ClientVisibleZones.getLeftZ());
        setFloat(shader, "TanHalfFovY", ClientVisibleZones.getTanHalfFovY());
        setFloat(shader, "Aspect", ClientVisibleZones.getAspect());
        setFloat(shader, "NdcPixelX", 2.0F / (float) width);
        setFloat(shader, "NdcPixelY", 2.0F / (float) height);
    }

    private static void setFloat(ShaderInstance shader, String name, float value) {
        Uniform u = shader.getUniform(name);
        if (u != null) {
            u.set(value);
        }
    }

    private static void setFloats(ShaderInstance shader, String name, float[] values) {
        Uniform u = shader.getUniform(name);
        if (u != null) {
            u.set(values);
        }
    }

    /** 创建/复用与窗口大小一致的临时颜色纹理和帧缓冲。 */
    private static boolean ensureCopyTarget(int width, int height) {
        if (copyFboId != -1 && copyWidth == width && copyHeight == height) {
            return true;
        }
        int maxTex = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        if (maxTex > 0 && (width > maxTex || height > maxTex)) {
            return false;
        }
        cleanupCopyTarget();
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
        copyTextureId = tex;
        copyFboId = fbo;
        copyWidth = width;
        copyHeight = height;
        return true;
    }

    private static void cleanupCopyTarget() {
        try {
            if (copyFboId != -1) {
                GL30.glDeleteFramebuffers(copyFboId);
            }
            if (copyTextureId != -1) {
                GL11.glDeleteTextures(copyTextureId);
            }
        } catch (Throwable ignored) {
            // 清理失败只影响显存回收，忽略
        }
        copyFboId = -1;
        copyTextureId = -1;
        copyWidth = -1;
        copyHeight = -1;
    }
}
