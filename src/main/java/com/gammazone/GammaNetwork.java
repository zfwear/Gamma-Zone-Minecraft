package com.gammazone;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 可选网络通道（optional）：未安装本模组的客户端也能正常进入服务器。所有发送都先确认对方协商了对应通道。
 *
 * <ul>
 *   <li>C2S client_hello：客户端握手。</li>
 *   <li>S2C gamma_state：目标伽马、激活状态、平滑过渡参数与当前片区显示名。</li>
 *   <li>S2C open_zone_settings / C2S update_zone_setting：片区设置界面的数据与修改。</li>
 *   <li>S2C nearby_zones：附近片区线框数据（手持片区道具且有权限时下发）。</li>
 *   <li>S2C zone_list / C2S zone_manage_action：片区管理界面（列表、传送、复制到此、移到此、删除）。</li>
 * </ul>
 */
public final class GammaNetwork {
    private GammaNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("5").optional();
        registrar.playToServer(ClientHelloPayload.TYPE, ClientHelloPayload.STREAM_CODEC, GammaNetwork::onHello);
        registrar.playToClient(GammaStatePayload.TYPE, GammaStatePayload.STREAM_CODEC, GammaNetwork::onGammaState);
        registrar.playToClient(OpenZoneSettingsPayload.TYPE, OpenZoneSettingsPayload.STREAM_CODEC, GammaNetwork::onOpenSettings);
        registrar.playToServer(UpdateZoneSettingPayload.TYPE, UpdateZoneSettingPayload.STREAM_CODEC, GammaNetwork::onUpdateSetting);
        registrar.playToClient(NearbyZonesPayload.TYPE, NearbyZonesPayload.STREAM_CODEC, GammaNetwork::onNearbyZones);
        registrar.playToClient(ZoneListPayload.TYPE, ZoneListPayload.STREAM_CODEC, GammaNetwork::onZoneList);
        registrar.playToServer(ZoneManageActionPayload.TYPE, ZoneManageActionPayload.STREAM_CODEC, GammaNetwork::onManageAction);
        registrar.playToClient(ToggleHudPayload.TYPE, ToggleHudPayload.STREAM_CODEC, GammaNetwork::onToggleHud);
        registrar.playToClient(ZoneHintPayload.TYPE, ZoneHintPayload.STREAM_CODEC, GammaNetwork::onZoneHint);
    }

    private static void onZoneHint(ZoneHintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.flow() == PacketFlow.CLIENTBOUND) {
                com.gammazone.client.ClientZoneMessages.show(payload.text());
            }
        });
    }

    private static void onToggleHud(ToggleHudPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.flow() == PacketFlow.CLIENTBOUND) {
                com.gammazone.client.ClientHudLayer.toggleByPlayer();
            }
        });
    }

    private static void onHello(ClientHelloPayload payload, IPayloadContext context) {
        boolean canReceiveState = context.listener().hasChannel(GammaStatePayload.TYPE);
        context.enqueueWork(() -> {
            if (canReceiveState && context.player() instanceof ServerPlayer player) {
                GammaManager.onClientHello(player);
            }
        });
    }

    private static void onGammaState(GammaStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.flow() == PacketFlow.CLIENTBOUND) {
                com.gammazone.client.ClientGammaState.apply(
                    payload.gamma(), payload.active(), payload.smooth(), payload.smoothSpeed(), payload.zoneName());
            }
        });
    }

    private static void onOpenSettings(OpenZoneSettingsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.flow() == PacketFlow.CLIENTBOUND) {
                com.gammazone.client.ZoneSettingsScreen.open(payload);
            }
        });
    }

    private static void onUpdateSetting(UpdateZoneSettingPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                GammaManager.applySettingUpdate(player, payload.zoneId(), payload.key(), payload.value(), payload.text());
            }
        });
    }

    private static void onNearbyZones(NearbyZonesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.flow() == PacketFlow.CLIENTBOUND) {
                com.gammazone.client.ClientZoneOverlay.setBoxes(payload.boxes());
            }
        });
    }

    private static void onZoneList(ZoneListPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.flow() == PacketFlow.CLIENTBOUND) {
                com.gammazone.client.ZoneManagerScreen.open(payload.entries());
            }
        });
    }

    private static void onManageAction(ZoneManageActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                GammaManager.handleManageAction(player, payload.zoneId(), payload.action());
            }
        });
    }

    // ------------------------------------------------------------------ 负载定义

    public record ClientHelloPayload() implements CustomPacketPayload {
        public static final Type<ClientHelloPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "client_hello"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ClientHelloPayload> STREAM_CODEC =
            StreamCodec.unit(new ClientHelloPayload());

        @Override
        public Type<ClientHelloPayload> type() {
            return TYPE;
        }
    }

    /**
     * S2C：片区进出提示文字（动作栏）。只发给装了模组的客户端，由客户端根据自己的
     * showEntryMessages 设置决定是否显示；未装模组的客户端仍走原版动作栏消息。
     */
    public record ZoneHintPayload(String text) implements CustomPacketPayload {
        public static final Type<ZoneHintPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_hint"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneHintPayload> STREAM_CODEC =
            StreamCodec.composite(
                ByteBufCodecs.stringUtf8(512), ZoneHintPayload::text,
                ZoneHintPayload::new);

        @Override
        public Type<ZoneHintPayload> type() {
            return TYPE;
        }
    }

    /** S2C：让客户端切换本机 HUD（状态显示）开关并保存到客户端配置。 */
    public record ToggleHudPayload() implements CustomPacketPayload {
        public static final Type<ToggleHudPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "toggle_hud"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ToggleHudPayload> STREAM_CODEC =
            StreamCodec.unit(new ToggleHudPayload());

        @Override
        public Type<ToggleHudPayload> type() {
            return TYPE;
        }
    }

    public record GammaStatePayload(float gamma, boolean active, boolean smooth, float smoothSpeed, String zoneName)
        implements CustomPacketPayload {
        public static final Type<GammaStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "gamma_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GammaStatePayload> STREAM_CODEC =
            StreamCodec.composite(
                ByteBufCodecs.FLOAT, GammaStatePayload::gamma,
                ByteBufCodecs.BOOL, GammaStatePayload::active,
                ByteBufCodecs.BOOL, GammaStatePayload::smooth,
                ByteBufCodecs.FLOAT, GammaStatePayload::smoothSpeed,
                ByteBufCodecs.stringUtf8(256), GammaStatePayload::zoneName,
                GammaStatePayload::new);

        @Override
        public Type<GammaStatePayload> type() {
            return TYPE;
        }
    }

    public record OpenZoneSettingsPayload(String zoneId, String displayName, float gamma,
                                          boolean smooth, float smoothSpeed, boolean fullHeight, boolean announce,
                                          int shape, String enterText,
                                          int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
        implements CustomPacketPayload {
        public static final Type<OpenZoneSettingsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "open_zone_settings"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenZoneSettingsPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public OpenZoneSettingsPayload decode(RegistryFriendlyByteBuf buf) {
                    String zoneId = buf.readUtf(256);
                    String displayName = buf.readUtf(512);
                    float gamma = buf.readFloat();
                    boolean smooth = buf.readBoolean();
                    float smoothSpeed = buf.readFloat();
                    boolean fullHeight = buf.readBoolean();
                    boolean announce = buf.readBoolean();
                    int shape = buf.readVarInt();
                    String enterText = buf.readUtf(256);
                    int minX = buf.readVarInt();
                    int minY = buf.readVarInt();
                    int minZ = buf.readVarInt();
                    int maxX = buf.readVarInt();
                    int maxY = buf.readVarInt();
                    int maxZ = buf.readVarInt();
                    return new OpenZoneSettingsPayload(zoneId, displayName, gamma, smooth, smoothSpeed, fullHeight, announce,
                        shape, enterText, minX, minY, minZ, maxX, maxY, maxZ);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, OpenZoneSettingsPayload p) {
                    buf.writeUtf(p.zoneId(), 256);
                    buf.writeUtf(p.displayName(), 512);
                    buf.writeFloat(p.gamma());
                    buf.writeBoolean(p.smooth());
                    buf.writeFloat(p.smoothSpeed());
                    buf.writeBoolean(p.fullHeight());
                    buf.writeBoolean(p.announce());
                    buf.writeVarInt(p.shape());
                    buf.writeUtf(p.enterText(), 256);
                    buf.writeVarInt(p.minX());
                    buf.writeVarInt(p.minY());
                    buf.writeVarInt(p.minZ());
                    buf.writeVarInt(p.maxX());
                    buf.writeVarInt(p.maxY());
                    buf.writeVarInt(p.maxZ());
                }
            };

        public static OpenZoneSettingsPayload from(GammaRegion r) {
            return new OpenZoneSettingsPayload(r.id, r.displayName(), r.gamma, r.smooth, r.smoothSpeed,
                r.fullHeight, r.announce, r.shape.ordinal(), r.enterText,
                r.min.getX(), r.min.getY(), r.min.getZ(), r.max.getX(), r.max.getY(), r.max.getZ());
        }

        @Override
        public Type<OpenZoneSettingsPayload> type() {
            return TYPE;
        }
    }

    public record UpdateZoneSettingPayload(String zoneId, String key, double value, String text) implements CustomPacketPayload {
        public static final Type<UpdateZoneSettingPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "update_zone_setting"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UpdateZoneSettingPayload> STREAM_CODEC =
            StreamCodec.composite(
                ByteBufCodecs.stringUtf8(128), UpdateZoneSettingPayload::zoneId,
                ByteBufCodecs.stringUtf8(64), UpdateZoneSettingPayload::key,
                ByteBufCodecs.DOUBLE, UpdateZoneSettingPayload::value,
                ByteBufCodecs.stringUtf8(512), UpdateZoneSettingPayload::text,
                UpdateZoneSettingPayload::new);

        public UpdateZoneSettingPayload(String zoneId, String key, double value) {
            this(zoneId, key, value, "");
        }

        @Override
        public Type<UpdateZoneSettingPayload> type() {
            return TYPE;
        }
    }

    public record ZoneBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int shape) {
    }

    public record NearbyZonesPayload(List<ZoneBox> boxes) implements CustomPacketPayload {
        public static final Type<NearbyZonesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "nearby_zones"));
        public static final StreamCodec<RegistryFriendlyByteBuf, NearbyZonesPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public NearbyZonesPayload decode(RegistryFriendlyByteBuf buf) {
                    int n = buf.readVarInt();
                    List<ZoneBox> list = new ArrayList<>(Math.min(n, 16));
                    for (int i = 0; i < n; i++) {
                        list.add(new ZoneBox(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
                    }
                    return new NearbyZonesPayload(list);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, NearbyZonesPayload p) {
                    buf.writeVarInt(p.boxes().size());
                    for (ZoneBox b : p.boxes()) {
                        buf.writeVarInt(b.minX());
                        buf.writeVarInt(b.minY());
                        buf.writeVarInt(b.minZ());
                        buf.writeVarInt(b.maxX());
                        buf.writeVarInt(b.maxY());
                        buf.writeVarInt(b.maxZ());
                        buf.writeVarInt(b.shape());
                    }
                }
            };

        @Override
        public Type<NearbyZonesPayload> type() {
            return TYPE;
        }
    }

    public record ZoneEntry(String zoneId, String displayName, float gamma, int shape, boolean fullHeight,
                            int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public static ZoneEntry from(GammaRegion r) {
            return new ZoneEntry(r.id, r.displayName(), r.gamma, r.shape.ordinal(), r.fullHeight,
                r.min.getX(), r.min.getY(), r.min.getZ(), r.max.getX(), r.max.getY(), r.max.getZ());
        }
    }

    public record ZoneListPayload(List<ZoneEntry> entries) implements CustomPacketPayload {
        public static final int MAX_ENTRIES = 100;
        public static final Type<ZoneListPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_list"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneListPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public ZoneListPayload decode(RegistryFriendlyByteBuf buf) {
                    int n = buf.readVarInt();
                    List<ZoneEntry> list = new ArrayList<>(Math.min(n, MAX_ENTRIES));
                    for (int i = 0; i < n; i++) {
                        list.add(new ZoneEntry(buf.readUtf(256), buf.readUtf(512), buf.readFloat(), buf.readVarInt(),
                            buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
                    }
                    return new ZoneListPayload(list);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, ZoneListPayload p) {
                    int n = Math.min(p.entries().size(), MAX_ENTRIES);
                    buf.writeVarInt(n);
                    for (int i = 0; i < n; i++) {
                        ZoneEntry e = p.entries().get(i);
                        buf.writeUtf(e.zoneId(), 256);
                        buf.writeUtf(e.displayName(), 512);
                        buf.writeFloat(e.gamma());
                        buf.writeVarInt(e.shape());
                        buf.writeBoolean(e.fullHeight());
                        buf.writeVarInt(e.minX());
                        buf.writeVarInt(e.minY());
                        buf.writeVarInt(e.minZ());
                        buf.writeVarInt(e.maxX());
                        buf.writeVarInt(e.maxY());
                        buf.writeVarInt(e.maxZ());
                    }
                }
            };

        @Override
        public Type<ZoneListPayload> type() {
            return TYPE;
        }
    }

    public record ZoneManageActionPayload(String zoneId, String action) implements CustomPacketPayload {
        public static final Type<ZoneManageActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_manage_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneManageActionPayload> STREAM_CODEC =
            StreamCodec.composite(
                ByteBufCodecs.stringUtf8(128), ZoneManageActionPayload::zoneId,
                ByteBufCodecs.stringUtf8(32), ZoneManageActionPayload::action,
                ZoneManageActionPayload::new);

        @Override
        public Type<ZoneManageActionPayload> type() {
            return TYPE;
        }
    }
}
