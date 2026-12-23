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
 *   <li>C2S client_hello：客户端握手（客户端也会周期重试，直到收到服务端状态）。</li>
 *   <li>S2C gamma_state：玩家所在片区的目标伽马、激活状态、平滑过渡参数与当前片区显示名。</li>
 *   <li>S2C open_zone_settings / C2S update_zone_setting：片区设置界面的数据与修改。</li>
 *   <li>S2C nearby_zones：附近片区线框数据（手持片区道具且有权限时下发）。</li>
 *   <li>S2C zone_list / C2S zone_manage_action：片区管理界面（列表、传送、复制到此、移到此、删除）。</li>
 *   <li>S2C zone_hint：进入/离开提示文字及该片区的提示样式（字体、位置、大小、淡入淡出等）。</li>
 *   <li>S2C boost_zones：开启了“视野外可见提亮”的附近片区列表，客户端根据镜头视锥判断是否可见。</li>
 * </ul>
 */
public final class GammaNetwork {
    /** 网络协议版本：负载结构变化时递增。 */
    public static final String PROTOCOL_VERSION = "10";

    private GammaNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION).optional();
        registrar.playToServer(ClientHelloPayload.TYPE, ClientHelloPayload.STREAM_CODEC, GammaNetwork::onHello);
        registrar.playToClient(GammaStatePayload.TYPE, GammaStatePayload.STREAM_CODEC, GammaNetwork::onGammaState);
        registrar.playToClient(OpenZoneSettingsPayload.TYPE, OpenZoneSettingsPayload.STREAM_CODEC, GammaNetwork::onOpenSettings);
        registrar.playToServer(UpdateZoneSettingPayload.TYPE, UpdateZoneSettingPayload.STREAM_CODEC, GammaNetwork::onUpdateSetting);
        registrar.playToClient(NearbyZonesPayload.TYPE, NearbyZonesPayload.STREAM_CODEC, GammaNetwork::onNearbyZones);
        registrar.playToClient(ZoneListPayload.TYPE, ZoneListPayload.STREAM_CODEC, GammaNetwork::onZoneList);
        registrar.playToServer(ZoneManageActionPayload.TYPE, ZoneManageActionPayload.STREAM_CODEC, GammaNetwork::onManageAction);
        registrar.playToClient(ToggleHudPayload.TYPE, ToggleHudPayload.STREAM_CODEC, GammaNetwork::onToggleHud);
        registrar.playToClient(ZoneHintPayload.TYPE, ZoneHintPayload.STREAM_CODEC, GammaNetwork::onZoneHint);
        registrar.playToClient(BoostZonesPayload.TYPE, BoostZonesPayload.STREAM_CODEC, GammaNetwork::onBoostZones);
        registrar.playToServer(GammaAckPayload.TYPE, GammaAckPayload.STREAM_CODEC, GammaNetwork::onAck);
    }

    private static void onAck(GammaAckPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.player() instanceof ServerPlayer player) {
                    GammaManager.onClientAck(player, payload.active(), payload.visualApplied(), payload.disabledMod());
                }
            } catch (Throwable ignored) {
                // 单个回执异常不影响服务端 tick
            }
        });
    }

    private static void onZoneHint(ZoneHintPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ClientZoneMessages.show(payload);
                }
            } catch (Throwable ignored) {
                // 提示处理异常不影响客户端
            }
        });
    }

    private static void onBoostZones(BoostZonesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ClientGammaState.setBoostZones(payload.zones());
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onToggleHud(ToggleHudPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ClientHudLayer.toggleByPlayer();
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onHello(ClientHelloPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.player() instanceof ServerPlayer player) {
                    // 能收到 hello 本身说明客户端装着本模组，不再额外依赖通道二次检查
                    GammaManager.onClientHello(player);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onGammaState(GammaStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ClientGammaState.apply(
                        payload.gamma(), payload.active(), payload.smooth(), payload.smoothSpeed(), payload.zoneName(),
                        payload.shape(), payload.minX(), payload.minY(), payload.minZ(),
                        payload.maxX(), payload.maxY(), payload.maxZ(), payload.lightLevel(),
                        payload.colorExposure(), payload.colorContrast(), payload.colorSaturation(),
                        payload.colorVibrance(), payload.colorTemp(), payload.aiEnhance());
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onOpenSettings(OpenZoneSettingsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ZoneSettingsScreen.open(payload);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onUpdateSetting(UpdateZoneSettingPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.player() instanceof ServerPlayer player) {
                    GammaManager.applySettingUpdate(player, payload.zoneId(), payload.key(), payload.value(), payload.text());
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onNearbyZones(NearbyZonesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ClientZoneOverlay.setBoxes(payload.boxes());
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onZoneList(ZoneListPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.flow() == PacketFlow.CLIENTBOUND) {
                    com.gammazone.client.ZoneManagerScreen.open(payload.entries());
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static void onManageAction(ZoneManageActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            try {
                if (context.player() instanceof ServerPlayer player) {
                    GammaManager.handleManageAction(player, payload.zoneId(), payload.action());
                }
            } catch (Throwable ignored) {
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

    /** 进入提示样式（每片区保存一份，随网络负载发送给客户端渲染）。 */
    public record PromptStyle(String font, int anchor, int offsetX, int offsetY, float scale,
                              boolean shadow, boolean bold, boolean italic, boolean background,
                              float fadeIn, float stay, float fadeOut) {
        public static PromptStyle defaults() {
            return new PromptStyle("", GammaRegion.PromptAnchor.TOP_CENTER.ordinal(), 0,
                GammaRegion.DEFAULT_ENTER_OFFSET_Y, GammaRegion.DEFAULT_ENTER_SCALE,
                true, false, false, true,
                GammaRegion.DEFAULT_ENTER_FADE_IN, GammaRegion.DEFAULT_ENTER_STAY, GammaRegion.DEFAULT_ENTER_FADE_OUT);
        }

        public static PromptStyle from(GammaRegion r) {
            return new PromptStyle(r.enterFont, r.enterAnchor, r.enterOffsetX, r.enterOffsetY, r.enterScale,
                r.enterShadow, r.enterBold, r.enterItalic, r.enterBackground,
                r.enterFadeIn, r.enterStay, r.enterFadeOut);
        }

        /** 清洗并钳制所有字段，避免客户端/存档里的越界数据。 */
        public PromptStyle sanitized() {
            return new PromptStyle(GammaRegion.normalizeFontId(font == null ? "" : font),
                GammaRegion.PromptAnchor.clampOrdinal(anchor),
                GammaRegion.clampEnterOffset(offsetX), GammaRegion.clampEnterOffset(offsetY),
                GammaRegion.clampEnterScale(scale), shadow, bold, italic, background,
                GammaRegion.clampEnterFade(fadeIn), GammaRegion.clampEnterStay(stay), GammaRegion.clampEnterFade(fadeOut));
        }

        public void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(font == null ? "" : font, 128);
            buf.writeVarInt(anchor);
            buf.writeVarInt(offsetX);
            buf.writeVarInt(offsetY);
            buf.writeFloat(scale);
            buf.writeBoolean(shadow);
            buf.writeBoolean(bold);
            buf.writeBoolean(italic);
            buf.writeBoolean(background);
            buf.writeFloat(fadeIn);
            buf.writeFloat(stay);
            buf.writeFloat(fadeOut);
        }

        public static PromptStyle read(RegistryFriendlyByteBuf buf) {
            return new PromptStyle(buf.readUtf(128), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                buf.readFloat(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(),
                buf.readFloat(), buf.readFloat(), buf.readFloat());
        }
    }

    /**
     * S2C：进入/离开提示（由客户端按该片区的 PromptStyle 渲染成自定义提示层）。
     * 只发给装了模组的客户端；未装模组的客户端仍走原版动作栏消息。
     */
    public record ZoneHintPayload(String text, boolean leave, PromptStyle style) implements CustomPacketPayload {
        public static final Type<ZoneHintPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "zone_hint"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneHintPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public ZoneHintPayload decode(RegistryFriendlyByteBuf buf) {
                    return new ZoneHintPayload(buf.readUtf(512), buf.readBoolean(), PromptStyle.read(buf));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, ZoneHintPayload p) {
                    buf.writeUtf(p.text() == null ? "" : p.text(), 512);
                    buf.writeBoolean(p.leave());
                    (p.style() == null ? PromptStyle.defaults() : p.style()).write(buf);
                }
            };

        public ZoneHintPayload sanitized() {
            return new ZoneHintPayload(text == null ? "" : text, leave,
                (style == null ? PromptStyle.defaults() : style).sanitized());
        }

        @Override
        public Type<ZoneHintPayload> type() {
            return TYPE;
        }
    }

    /**
     * C2S：客户端渲染回执。客户端每 0.5 秒上报一次：
     * active = 本机伽马覆盖是否处于激活状态；visualApplied = 最近 1.5 秒内是否真的通过光照贴图或光影叠层渲染过覆盖值；
     * disabledMod = 玩家是否在客户端配置里禁用了整个模组。服务端据此判断是否需要给该玩家加隐藏夜视保底。
     */
    public record GammaAckPayload(boolean active, boolean visualApplied, boolean disabledMod) implements CustomPacketPayload {
        public static final Type<GammaAckPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "gamma_ack"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GammaAckPayload> STREAM_CODEC =
            StreamCodec.composite(
                ByteBufCodecs.BOOL, GammaAckPayload::active,
                ByteBufCodecs.BOOL, GammaAckPayload::visualApplied,
                ByteBufCodecs.BOOL, GammaAckPayload::disabledMod,
                GammaAckPayload::new);

        @Override
        public Type<GammaAckPayload> type() {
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

    /** 所在片区状态（含形状与范围，客户端用来做片区内的客户端侧虚拟补光）。 */
    public record GammaStatePayload(float gamma, boolean active, boolean smooth, float smoothSpeed, String zoneName,
                                    int shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                                    int lightLevel, float colorExposure, float colorContrast, float colorSaturation,
                                    float colorVibrance, float colorTemp, boolean aiEnhance)
        implements CustomPacketPayload {
        public static final Type<GammaStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "gamma_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GammaStatePayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public GammaStatePayload decode(RegistryFriendlyByteBuf buf) {
                    return new GammaStatePayload(buf.readFloat(), buf.readBoolean(), buf.readBoolean(), buf.readFloat(),
                        buf.readUtf(256), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readBoolean());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, GammaStatePayload p) {
                    buf.writeFloat(p.gamma());
                    buf.writeBoolean(p.active());
                    buf.writeBoolean(p.smooth());
                    buf.writeFloat(p.smoothSpeed());
                    buf.writeUtf(p.zoneName() == null ? "" : p.zoneName(), 256);
                    buf.writeVarInt(p.shape());
                    buf.writeVarInt(p.minX());
                    buf.writeVarInt(p.minY());
                    buf.writeVarInt(p.minZ());
                    buf.writeVarInt(p.maxX());
                    buf.writeVarInt(p.maxY());
                    buf.writeVarInt(p.maxZ());
                    buf.writeVarInt(p.lightLevel());
                    buf.writeFloat(p.colorExposure());
                    buf.writeFloat(p.colorContrast());
                    buf.writeFloat(p.colorSaturation());
                    buf.writeFloat(p.colorVibrance());
                    buf.writeFloat(p.colorTemp());
                    buf.writeBoolean(p.aiEnhance());
                }
            };

        public GammaStatePayload(float gamma, boolean active, boolean smooth, float smoothSpeed, String zoneName) {
            this(gamma, active, smooth, smoothSpeed, zoneName, 0, 0, 0, 0, 0, 0, 0, 0, 0.0F, 1.0F, 1.0F, 0.0F, 0.0F, false);
        }

        public GammaStatePayload(float gamma, boolean active, boolean smooth, float smoothSpeed, String zoneName,
                                 int shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this(gamma, active, smooth, smoothSpeed, zoneName, shape, minX, minY, minZ, maxX, maxY, maxZ, 0, 0.0F, 1.0F, 1.0F, 0.0F, 0.0F, false);
        }

        public GammaStatePayload(float gamma, boolean active, boolean smooth, float smoothSpeed, String zoneName,
                                 int shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int lightLevel) {
            this(gamma, active, smooth, smoothSpeed, zoneName, shape, minX, minY, minZ, maxX, maxY, maxZ, lightLevel, 0.0F, 1.0F, 1.0F, 0.0F, 0.0F, false);
        }

        @Override
        public Type<GammaStatePayload> type() {
            return TYPE;
        }
    }

    public record OpenZoneSettingsPayload(String zoneId, String displayName, float gamma,
                                          boolean smooth, float smoothSpeed, boolean fullHeight,
                                          boolean announce, boolean leaveAnnounce, boolean visibleBoost, boolean noSpawn,
                                          int lightLevel, float colorExposure, float colorContrast,
                                          float colorSaturation, float colorVibrance, float colorTemp, boolean aiEnhance,
                                          int shape, String enterText, PromptStyle style,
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
                    boolean leaveAnnounce = buf.readBoolean();
                    boolean visibleBoost = buf.readBoolean();
                    boolean noSpawn = buf.readBoolean();
                    int lightLevel = buf.readVarInt();
                    float colorExposure = buf.readFloat();
                    float colorContrast = buf.readFloat();
                    float colorSaturation = buf.readFloat();
                    float colorVibrance = buf.readFloat();
                    float colorTemp = buf.readFloat();
                    boolean aiEnhance = buf.readBoolean();
                    int shape = buf.readVarInt();
                    String enterText = buf.readUtf(256);
                    PromptStyle style = PromptStyle.read(buf);
                    int minX = buf.readVarInt();
                    int minY = buf.readVarInt();
                    int minZ = buf.readVarInt();
                    int maxX = buf.readVarInt();
                    int maxY = buf.readVarInt();
                    int maxZ = buf.readVarInt();
                    return new OpenZoneSettingsPayload(zoneId, displayName, gamma, smooth, smoothSpeed, fullHeight,
                        announce, leaveAnnounce, visibleBoost, noSpawn, lightLevel,
                        colorExposure, colorContrast, colorSaturation, colorVibrance, colorTemp, aiEnhance,
                        shape, enterText, style, minX, minY, minZ, maxX, maxY, maxZ);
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
                    buf.writeBoolean(p.leaveAnnounce());
                    buf.writeBoolean(p.visibleBoost());
                    buf.writeBoolean(p.noSpawn());
                    buf.writeVarInt(p.lightLevel());
                    buf.writeFloat(p.colorExposure());
                    buf.writeFloat(p.colorContrast());
                    buf.writeFloat(p.colorSaturation());
                    buf.writeFloat(p.colorVibrance());
                    buf.writeFloat(p.colorTemp());
                    buf.writeBoolean(p.aiEnhance());
                    buf.writeVarInt(p.shape());
                    buf.writeUtf(p.enterText() == null ? "" : p.enterText(), 256);
                    (p.style() == null ? PromptStyle.defaults() : p.style()).write(buf);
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
                r.fullHeight, r.announce, r.leaveAnnounce, r.visibleBoost, r.noSpawn, r.lightLevel,
                r.colorExposure, r.colorContrast, r.colorSaturation, r.colorVibrance, r.colorTemp, r.aiEnhance,
                r.shape.ordinal(), r.enterText, PromptStyle.from(r),
                r.min.getX(), r.min.getY(), r.min.getZ(), r.max.getX(), r.max.getY(), r.max.getZ());
        }

        public OpenZoneSettingsPayload sanitized() {
            return new OpenZoneSettingsPayload(zoneId, displayName, gamma, smooth, smoothSpeed, fullHeight,
                announce, leaveAnnounce, visibleBoost, noSpawn, GammaRegion.clampLightLevel(lightLevel),
                GammaRegion.clampColorExposure(colorExposure), GammaRegion.clampColorContrast(colorContrast),
                GammaRegion.clampColorSaturation(colorSaturation), GammaRegion.clampColorVibrance(colorVibrance),
                GammaRegion.clampColorTemp(colorTemp), aiEnhance,
                shape, enterText == null ? "" : enterText,
                (style == null ? PromptStyle.defaults() : style).sanitized(), minX, minY, minZ, maxX, maxY, maxZ);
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

    /** 开启“视野外可见提亮”的片区（客户端每 tick 用镜头视锥判断是否在视野内）。 */
    public record BoostZone(String zoneId, String displayName, float gamma, boolean smooth, float smoothSpeed,
                            int priority, int shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                            int lightLevel) {
        public BoostZone(String zoneId, String displayName, float gamma, boolean smooth, float smoothSpeed,
                         int priority, int shape, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this(zoneId, displayName, gamma, smooth, smoothSpeed, priority, shape,
                minX, minY, minZ, maxX, maxY, maxZ, 0);
        }

        public static BoostZone from(GammaRegion r) {
            return new BoostZone(r.id, r.displayName(), r.gamma, r.smooth, r.smoothSpeed, r.priority,
                r.shape.ordinal(), r.min.getX(), r.min.getY(), r.min.getZ(), r.max.getX(), r.max.getY(), r.max.getZ(),
                r.lightLevel);
        }
    }

    public record BoostZonesPayload(List<BoostZone> zones) implements CustomPacketPayload {
        public static final int MAX_ZONES = 12;
        public static final Type<BoostZonesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GammaZoneMod.MODID, "boost_zones"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BoostZonesPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public BoostZonesPayload decode(RegistryFriendlyByteBuf buf) {
                    int n = buf.readVarInt();
                    List<BoostZone> list = new ArrayList<>(Math.min(n, MAX_ZONES));
                    for (int i = 0; i < n; i++) {
                        list.add(new BoostZone(buf.readUtf(256), buf.readUtf(512), buf.readFloat(),
                            buf.readBoolean(), buf.readFloat(), buf.readVarInt(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                            buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
                    }
                    return new BoostZonesPayload(list);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, BoostZonesPayload p) {
                    int n = Math.min(p.zones().size(), MAX_ZONES);
                    buf.writeVarInt(n);
                    for (int i = 0; i < n; i++) {
                        BoostZone z = p.zones().get(i);
                        buf.writeUtf(z.zoneId() == null ? "" : z.zoneId(), 256);
                        buf.writeUtf(z.displayName() == null ? "" : z.displayName(), 512);
                        buf.writeFloat(z.gamma());
                        buf.writeBoolean(z.smooth());
                        buf.writeFloat(z.smoothSpeed());
                        buf.writeVarInt(z.priority());
                        buf.writeVarInt(z.shape());
                        buf.writeVarInt(z.minX());
                        buf.writeVarInt(z.minY());
                        buf.writeVarInt(z.minZ());
                        buf.writeVarInt(z.maxX());
                        buf.writeVarInt(z.maxY());
                        buf.writeVarInt(z.maxZ());
                        buf.writeVarInt(z.lightLevel());
                    }
                }
            };

        @Override
        public Type<BoostZonesPayload> type() {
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
