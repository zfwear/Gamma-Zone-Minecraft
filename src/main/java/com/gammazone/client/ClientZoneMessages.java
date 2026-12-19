package com.gammazone.client;

import com.gammazone.GammaClientConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * 客户端动作栏提示（进入/离开片区等）：是否显示由本机配置 showEntryMessages 决定。
 */
public final class ClientZoneMessages {
    private ClientZoneMessages() {
    }

    public static void show(String text) {
        if (text == null || text.isEmpty() || GammaClientConfig.DISABLE_MOD.get()
            || !GammaClientConfig.SHOW_ENTRY_MESSAGES.get()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal(text), true);
        }
    }
}
