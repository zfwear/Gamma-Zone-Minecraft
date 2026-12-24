package com.gammazone.client;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaNetwork;
import com.gammazone.GammaZoneMod;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import org.joml.Vector3f;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * 客户端事件（仅在物理客户端加载）：进服握手（带重试）、每 tick 推进亮度过渡、
 * 捕获镜头视锥、渲染片区边界线框、退服时清除状态、客户端诊断命令。
 */
@EventBusSubscriber(modid = GammaZoneMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class ClientEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int HELLO_RETRY_TICKS = 20;
    private static final int ACK_INTERVAL_TICKS = 10;
    private static int helloTimer = 0;
    private static int ackTimer = 0;
    private static boolean helloInFlight = false;
    private static boolean clientErrorLogged = false;

    private ClientEvents() {
    }

    private static boolean sendHello(ClientPacketListener listener) {
        if (listener == null) {
            return false;
        }
        try {
            if (listener instanceof ICommonPacketListener ext
                && ext.hasChannel(GammaNetwork.ClientHelloPayload.TYPE)) {
                PacketDistributor.sendToServer(new GammaNetwork.ClientHelloPayload());
                return true;
            }
        } catch (Throwable ignored) {
            // 握手包发送失败时下次 tick 会重试，不影响游戏
        }
        return false;
    }

    /** 供配置界面在重新启用模组时立即重新握手（让服务端重新下发当前状态）。 */
    public static void resendHello() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && mc.getConnection() != null) {
            sendHello(mc.getConnection());
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientGammaState.fullReset();
        helloTimer = 0;
        ackTimer = 0;
        helloInFlight = sendHello(event.getPlayer().connection);
    }

    private static void logClientError(String what, Throwable t) {
        if (!clientErrorLogged) {
            clientErrorLogged = true;
            LOGGER.warn("[{}] 客户端 {} 处理异常，已安全处理（不会崩溃）", GammaZoneMod.MODID, what, t);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        try {
            ClientGammaState.tick();
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                ClientVirtualLight.drainRemesh(mc);
                if (ClientVirtualLight.hasZones()) {
                    // 虚拟补光生效中：向服务端回执渲染生效，避免服务端再叠加夜视兜底
                    ClientGammaState.markVisualApplied();
                }
            }
            // 直到收到服务端任意一次状态同步前，每秒重试一次握手（修复进服握手丢失导致只收到提示没有亮度）
            if (mc != null && mc.player != null && mc.getConnection() != null) {
                if (!ClientGammaState.isServerAcked()) {
                    if (++helloTimer >= HELLO_RETRY_TICKS) {
                        helloTimer = 0;
                        helloInFlight = sendHello(mc.getConnection());
                    }
                }
                // 每 0.5 秒刷新一次光影包检测缓存 + 向服务端回报渲染回执
                if (++ackTimer >= ACK_INTERVAL_TICKS) {
                    ackTimer = 0;
                    ShaderCompat.refresh();
                    ClientPacketListener conn = mc.getConnection();
                    if (conn instanceof ICommonPacketListener ext && ext.hasChannel(GammaNetwork.GammaAckPayload.TYPE)) {
                        PacketDistributor.sendToServer(new GammaNetwork.GammaAckPayload(
                            ClientGammaState.isActive(), ClientGammaState.isVisualAppliedRecently(),
                            GammaClientConfig.DISABLE_MOD.get()));
                    }
                }
            }
        } catch (Throwable t) {
            logClientError("tick", t);
            ClientGammaState.fullReset();
        }
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        try {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                Camera camera = event.getCamera();
                Vec3 cam = camera.getPosition();
                Frustum frustum = new Frustum(event.getProjectionMatrix(), event.getModelViewMatrix());
                frustum.prepare(cam.x, cam.y, cam.z);
                ClientVisibleZones.update(frustum, cam);
                Vector3f look = camera.getLookVector();
                Vector3f up = camera.getUpVector();
                Vector3f left = camera.getLeftVector();
                float m11 = event.getProjectionMatrix().m11();
                float tanHalf = 1.0F / Math.max(1.0E-4F, Math.abs(m11));
                Minecraft mc = Minecraft.getInstance();
                int fw = mc == null ? 1 : Math.max(1, mc.getWindow().getWidth());
                int fh = mc == null ? 1 : Math.max(1, mc.getWindow().getHeight());
                ClientVisibleZones.updateCamera(look.x, look.y, look.z, up.x, up.y, up.z,
                    left.x, left.y, left.z, tanHalf, (float) fw / (float) fh);
            }
            ClientZoneOverlay.render(event);
            ClientZoneOverlay.renderRulerTarget(event);
        } catch (Throwable t) {
            logClientError("render", t);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientGammaState.fullReset();
        ClientZoneOverlay.clear();
        ClientVisibleZones.clear();
        ClientZoneMessages.clear();
        helloInFlight = false;
    }

    /** 客户端诊断命令：/gammazoneclient，所有玩家可用，显示本机亮度覆盖与提示开关状态。 */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("gammazoneclient").executes(ctx -> {
            CommandSourceStack src = ctx.getSource();
            String msg = "§b[伽马片区客户端] §r服务端同步=" + (ClientGammaState.isServerAcked() ? "已收到" : "未收到")
                + " §7| §r所在片区=" + (ClientGammaState.isServerActive() ? "是" : "否")
                + " §7| §r目标伽马=" + GammaManager.formatGamma(ClientGammaState.getTargetGamma())
                + " 当前=" + GammaManager.formatGamma(ClientGammaState.getGamma())
                + " §7| §r覆盖生效=" + (ClientGammaState.isActive() ? "是" : "否")
                + " §7| §r个人固定=" + (ClientGammaState.isPersonalLocked() ? "是" : "否")
                + " §7| §r禁用模组=" + (GammaClientConfig.DISABLE_MOD.get() ? "是" : "否")
                + " §7| §r进入/离开提示=" + (GammaClientConfig.SHOW_ENTRY_MESSAGES.get() ? "开" : "关") + "/"
                + (GammaClientConfig.SHOW_LEAVE_MESSAGES.get() ? "开" : "关")
                + " §7| §r虚拟光队列=" + ClientVirtualLight.queuedCount()
                + " §7| §r色彩=" + (ClientGammaState.isColorActive(0.0F)
                    ? String.format(java.util.Locale.ROOT, "开(%.2f)", ClientGammaState.getRenderColor(0.0F)[5]) : "关")
                + " §7| §rAI自动=" + (ClientGammaState.isAiEnhanceEnabled() ? "开(需NPU运行时)" : "关")
                + " §7| §r光影包=" + (ShaderCompat.getCurrentPackName().isEmpty() ? "无" : ShaderCompat.getCurrentPackName())
                + " §7| §r路径追踪保护=" + (ShaderCompat.isPathTracingActive()
                    ? (ShaderCompat.isPathTracingSafeSkip() ? "生效中(本机效果已停用)" : "检测到但保护已关闭") : "未触发");
            src.sendSuccess(() -> Component.literal(msg), false);
            return 1;
        }));
    }
}
