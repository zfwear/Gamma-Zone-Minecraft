package com.gammazone;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 服务端 / 双端通用（GAME 总线）事件：注册命令、每 tick 判定片区、玩家下线清理、防刷怪拦截。
 */
@EventBusSubscriber(modid = GammaZoneMod.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class ServerEvents {
    private ServerEvents() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        GammaCommands.register(event.getDispatcher());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        GammaManager.tick(event.getServer());
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            GammaManager.onLogout(player);
        }
    }

    /**
     * 防刷怪：实体刷怪位置落在开启了“防刷怪”的生效片区内时拦截生成。
     * 繁殖、刷怪蛋/桶、命令、发射器、模组主动召唤等玩家主动来源不拦截。
     */
    @SubscribeEvent
    public static void onMobSpawnPosition(MobSpawnEvent.PositionCheck event) {
        if (event.getResult() == MobSpawnEvent.PositionCheck.Result.FAIL) {
            return;
        }
        MobSpawnType type = event.getSpawnType();
        if (type == null) {
            return;
        }
        switch (type) {
            case BREEDING, BUCKET, COMMAND, MOB_SUMMONED, DISPENSER, EVENT, CONVERSION -> {
                return;
            }
            default -> {
                // 自然生成、区块生成、刷怪笼、结构、巡逻、增援、袭击触发等：继续检查片区
            }
        }
        try {
            if (!(event.getLevel() instanceof ServerLevel level)) {
                return;
            }
            MinecraftServer server = level.getServer();
            if (server == null) {
                return;
            }
            ResourceLocation dim = level.dimension().location();
            if (GammaManager.isNoSpawnAt(GammaZoneData.get(server), dim, event.getX(), event.getY(), event.getZ())) {
                event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            }
        } catch (Throwable ignored) {
            // 防刷怪判断异常不影响正常刷怪事件
        }
    }
}
