package com.gammazone.client;

import com.gammazone.GammaNetwork;
import com.gammazone.GammaZoneMod;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 客户端事件（仅在物理客户端加载）：进服握手、每 tick 推进平滑过渡、渲染片区边界线框、退服时清除状态。
 */
@EventBusSubscriber(modid = GammaZoneMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class ClientEvents {
    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientPacketListener listener = event.getPlayer().connection;
        if (listener == null) {
            return;
        }
        // 只有服务端也协商了本模组的可选通道时才握手；连接未安装本模组的服务器时保持静默，避免发送非法负载
        if (listener instanceof ICommonPacketListener ext
            && ext.hasChannel(GammaNetwork.ClientHelloPayload.TYPE)) {
            PacketDistributor.sendToServer(new GammaNetwork.ClientHelloPayload());
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ClientGammaState.tick();
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        ClientZoneOverlay.render(event);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientGammaState.reset();
        ClientZoneOverlay.clear();
    }
}
