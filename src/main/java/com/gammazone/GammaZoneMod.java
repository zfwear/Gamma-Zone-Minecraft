package com.gammazone;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * 伽马片区 (Gamma Zone) 模组入口。
 *
 * <p>服务端负责片区的创建、持久化、进出判定与同步；客户端安装同一 jar 时通过可选通道接收
 * 目标伽马值并改写光照贴图用的 gamma；未安装模组的客户端可用夜视作为回退。</p>
 */
@Mod(GammaZoneMod.MODID)
public class GammaZoneMod {
    public static final String MODID = "gammazone";

    public GammaZoneMod(IEventBus modEventBus, ModContainer modContainer) {
        ModItems.ITEMS.register(modEventBus);
        ModTabs.TABS.register(modEventBus);
        modEventBus.addListener(GammaNetwork::register);
        modContainer.registerConfig(ModConfig.Type.COMMON, GammaConfig.SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT, GammaClientConfig.SPEC);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            // 注册"模组"菜单里的配置界面入口；专用服务端不加载客户端界面类
            com.gammazone.client.ClientConfigRegistration.register(modContainer);
        }
    }
}
