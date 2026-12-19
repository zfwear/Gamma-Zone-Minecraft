package com.gammazone.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * 客户端注册：让"模组"菜单里 Gamma Zone 的"配置"按钮打开 {@link GammaModConfigScreen}。
 * 仅在物理客户端调用（GammaZoneMod 中已按 Dist.CLIENT 判断），专用服务端不会加载。
 */
public final class ClientConfigRegistration {
    private ClientConfigRegistration() {
    }

    public static void register(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
            (IConfigScreenFactory) (modContainer, parent) -> new GammaModConfigScreen(parent));
    }
}
