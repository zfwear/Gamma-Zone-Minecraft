package com.gammazone.client;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaManager;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * 屏幕角落 HUD（客户端）：处于伽马片区（或正在平滑恢复 / 个人伽马固定）时显示当前状态。
 * 默认关闭；可在片区设置界面、模组配置界面、"状态显示"开关、/gammazonehud 或 gammazone-client.toml 中开启。
 */
public final class ClientHudLayer {
    private ClientHudLayer() {
    }

    /** 响应 /gammazonehud 或服务端切换请求：翻转本机 HUD 开关、保存配置并在动作栏提示。 */
    public static void toggleByPlayer() {
        boolean now = !GammaClientConfig.SHOW_HUD.get();
        GammaClientConfig.setShowHud(now);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal("§b[伽马片区] §rHUD 状态显示："
                + (now ? "§a开" : "§c关")), true);
        }
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (GammaClientConfig.DISABLE_MOD.get() || !GammaClientConfig.SHOW_HUD.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        if (!ClientGammaState.isActive()) {
            return;
        }
        String zone = ClientGammaState.getZoneName();
        float current = ClientGammaState.getGamma();
        float target = ClientGammaState.getTargetGamma();
        boolean transitioning = ClientGammaState.isTransitioning();

        String line1 = "伽马片区：" + (zone.isEmpty() ? "未知" : zone);
        String line2;
        if (ClientGammaState.isPersonalLocked()) {
            line2 = "亮度伽马 " + GammaManager.formatGamma(current) + "（个人固定）";
        } else if (ClientGammaState.isRestoring()) {
            line2 = "恢复原版亮度 " + GammaManager.formatGamma(current)
                + (transitioning ? " → " + GammaManager.formatGamma(target) : "");
        } else {
            line2 = "亮度伽马 " + GammaManager.formatGamma(current)
                + (transitioning ? " → " + GammaManager.formatGamma(target) + "（过渡中）" : "");
        }
        int x = GammaClientConfig.HUD_OFFSET_X.get();
        int y = GammaClientConfig.HUD_OFFSET_Y.get();
        int w = Math.max(mc.font.width(line1), mc.font.width(line2));
        graphics.fill(x - 4, y - 4, x + w + 4, y + 23, 0x90000000);
        graphics.drawString(mc.font, line1, x, y, 0xFFFFE08A, true);
        graphics.drawString(mc.font, line2, x, y + 11, 0xFFE8F4FF, true);
    }
}
