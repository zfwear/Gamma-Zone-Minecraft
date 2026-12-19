package com.gammazone;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.gammazone.GammaNetwork.GammaStatePayload;
import com.gammazone.GammaNetwork.NearbyZonesPayload;
import com.gammazone.GammaNetwork.OpenZoneSettingsPayload;
import com.gammazone.GammaNetwork.ZoneBox;
import com.gammazone.GammaNetwork.ZoneEntry;
import com.gammazone.GammaNetwork.ZoneHintPayload;
import com.gammazone.GammaNetwork.ZoneListPayload;
import com.mojang.logging.LogUtils;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * 服务端运行时核心：每 tick 判定玩家所在片区，向客户端同步目标伽马值、过渡参数与片区名称，
 * 为未安装模组的客户端维护夜视回退效果，处理权限校验、进出触发命令、片区设置/管理界面、
 * 以及手持道具时的附近片区线框同步。
 */
public final class GammaManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int OVERLAY_INTERVAL_TICKS = 10;
    private static final int MAX_OVERLAY_ZONES = 4;

    private static final Map<UUID, PlayerState> STATES = new HashMap<>();
    private static final Set<UUID> MODDED_CLIENTS = new HashSet<>();
    private static int overlayTimer = 0;

    private static final class PlayerState {
        boolean sentOnce;
        boolean lastSentActive;
        float lastSentGamma;
        boolean lastSentSmooth;
        float lastSentSpeed;
        String lastSentZone = "";
        String lastRegionId;
        boolean lastRegionAnnounce;
        String lastOverlaySig = "";
        boolean fallbackApplied;
    }

    private GammaManager() {
    }

    public static void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            evaluate(player, false);
        }
        if (++overlayTimer >= OVERLAY_INTERVAL_TICKS) {
            overlayTimer = 0;
            sendZoneOverlays(server);
        }
    }

    public static void refreshAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            evaluate(player, false);
        }
    }

    // ------------------------------------------------------------------ 权限

    /**
     * 是否有权管理片区（使用全部片区道具、打开设置/管理界面、修改设置）。
     * 权限等级由配置 requiredPermissionLevel 决定（默认 2=OP）；单人主机在 allowSingleplayerHost 开启时始终允许。
     */
    public static boolean canManage(Player player) {
        if (!(player instanceof ServerPlayer sp)) {
            return false;
        }
        int required = GammaConfig.REQUIRED_PERMISSION_LEVEL.get();
        if (required <= 0) {
            return true;
        }
        MinecraftServer server = sp.getServer();
        if (server == null) {
            return false;
        }
        if (server.getProfilePermissions(sp.getGameProfile()) >= required) {
            return true;
        }
        return GammaConfig.ALLOW_SINGLEPLAYER_HOST.get() && server.isSingleplayer()
            && server.isSingleplayerOwner(sp.getGameProfile());
    }

    public static boolean isZoneTool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item == ModItems.ZONE_RULER.get() || item == ModItems.GAMMA_CORE.get() || item == ModItems.GAMMA_TUNER.get()
            || item == ModItems.ZONE_ERASER.get() || item == ModItems.ZONE_PROBE.get() || item == ModItems.ZONE_MANAGER.get();
    }

    public static boolean isHoldingZoneTool(Player player) {
        return isZoneTool(player.getMainHandItem()) || isZoneTool(player.getOffhandItem());
    }

    // ------------------------------------------------------------------ 握手 / 下线

    /** 客户端握手：标记为已安装模组，清除可能已施加的回退夜视并立即同步一次状态。 */
    public static void onClientHello(ServerPlayer player) {
        UUID id = player.getUUID();
        MODDED_CLIENTS.add(id);
        PlayerState st = STATES.computeIfAbsent(id, k -> new PlayerState());
        if (st.fallbackApplied) {
            clearFallback(player, st);
        }
        evaluate(player, true);
    }

    public static void onLogout(ServerPlayer player) {
        UUID id = player.getUUID();
        PlayerState st = STATES.remove(id);
        if (st != null && st.fallbackApplied) {
            clearFallback(player, st);
        }
        MODDED_CLIENTS.remove(id);
        SelectionManager.remove(id);
    }

    public static boolean isModdedClient(UUID id) {
        return MODDED_CLIENTS.contains(id);
    }

    /** 调谐 / 清除的目标片区：优先取玩家当前生效片区，否则取附近最近的片区。 */
    public static GammaRegion findRegionForTuning(ServerPlayer player, GammaZoneData data) {
        ResourceLocation dim = player.level().dimension().location();
        BlockPos pos = player.blockPosition();
        GammaRegion here = effectiveAt(data, dim, pos);
        if (here != null) {
            return here;
        }
        for (GammaRegion r : data.nearestList(dim, player.position(), GammaConfig.TUNER_RANGE.get(), 8)) {
            if (!isFilteredOut(r)) {
                return r;
            }
        }
        return null;
    }

    /** 过滤小片区：体积小于配置 minZoneVolume 的片区被忽略（0 表示不过滤）。 */
    public static boolean isFilteredOut(GammaRegion r) {
        int min = GammaConfig.MIN_ZONE_VOLUME.get();
        return min > 0 && r.volume() < min;
    }

    /** 取位置处生效的片区（按生效优先级找第一个未被小片区过滤掉的）。 */
    public static GammaRegion effectiveAt(GammaZoneData data, ResourceLocation dim, BlockPos pos) {
        for (GammaRegion r : data.containing(dim, pos)) {
            if (!isFilteredOut(r)) {
                return r;
            }
        }
        return null;
    }

    /** 纯函数：单次放置尺寸是否在非管理员上限内（任一边长上限为 0 视为禁止）。 */
    public static boolean fitLimit(int dx, int dy, int dz, int maxX, int maxY, int maxZ) {
        return maxX > 0 && maxY > 0 && maxZ > 0 && dx <= maxX && dy <= maxY && dz <= maxZ;
    }

    /** 发送进出提示：装了模组的客户端走可选通道（可被本机 showEntryMessages 关闭），其余走原版动作栏。 */
    public static void sendZoneHint(ServerPlayer player, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (MODDED_CLIENTS.contains(player.getUUID()) && hasClientChannel(player, ZoneHintPayload.TYPE)) {
            PacketDistributor.sendToPlayer(player, new ZoneHintPayload(text));
        } else {
            player.displayClientMessage(Component.literal(text), true);
        }
    }

    // ------------------------------------------------------------------ 每 tick 判定

    public static void evaluate(ServerPlayer player, boolean forceSend) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        GammaZoneData data = GammaZoneData.get(server);
        ResourceLocation dim = player.level().dimension().location();
        GammaRegion region = effectiveAt(data, dim, player.blockPosition());

        UUID id = player.getUUID();
        PlayerState st = STATES.computeIfAbsent(id, k -> new PlayerState());
        boolean modded = MODDED_CLIENTS.contains(id);

        if (modded) {
            boolean active = region != null;
            float gamma = active ? region.gamma : 0.0F;
            boolean smooth = active && region.smooth;
            float speed = active ? region.smoothSpeed : 0.0F;
            String zoneName = active ? region.displayName() : "";
            if (forceSend || !st.sentOnce || st.lastSentActive != active
                || (active && (Math.abs(st.lastSentGamma - gamma) > 1.0E-5F
                    || st.lastSentSmooth != smooth
                    || Math.abs(st.lastSentSpeed - speed) > 1.0E-5F
                    || !Objects.equals(st.lastSentZone, zoneName)))) {
                PacketDistributor.sendToPlayer(player, new GammaStatePayload(gamma, active, smooth, speed, zoneName));
                st.sentOnce = true;
                st.lastSentActive = active;
                st.lastSentGamma = gamma;
                st.lastSentSmooth = smooth;
                st.lastSentSpeed = speed;
                st.lastSentZone = zoneName;
            }
            if (st.fallbackApplied) {
                clearFallback(player, st);
            }
        } else {
            boolean wantFallback = region != null && GammaConfig.NIGHT_VISION_FALLBACK.get();
            if (wantFallback) {
                applyOrRefreshFallback(player, st);
            } else if (st.fallbackApplied) {
                clearFallback(player, st);
            }
        }

        String regionId = region != null ? region.id : null;
        if (!Objects.equals(st.lastRegionId, regionId)) {
            // 离开旧片区的触发命令
            if (st.lastRegionId != null) {
                GammaRegion prev = data.get(st.lastRegionId);
                if (prev != null && !prev.leaveCommand.isEmpty()) {
                    runZoneCommand(server, prev.leaveCommand, player);
                }
            }
            // 进入新片区的触发命令
            if (region != null && !region.enterCommand.isEmpty()) {
                runZoneCommand(server, region.enterCommand, player);
            }
            if (GammaConfig.ANNOUNCE_ZONE_ENTRY.get()) {
                if (region != null) {
                    if (region.announce) {
                        String text;
                        if (!region.enterText.isEmpty()) {
                            text = translateColorCodes(region.enterText)
                                .replace("%player%", player.getGameProfile().getName());
                        } else {
                            text = "§b[伽马片区] §r进入 §e" + region.displayName()
                                + " §7(γ=" + formatGamma(region.gamma) + ")";
                        }
                        sendZoneHint(player, text);
                    }
                } else if (st.lastRegionId != null && st.lastRegionAnnounce) {
                    sendZoneHint(player, "§b[伽马片区] §r离开片区，亮度已恢复");
                }
            }
            st.lastRegionId = regionId;
            st.lastRegionAnnounce = region != null && region.announce;
        }
    }

    /** 把 & 颜色代码转成 §；保留其他字符。 */
    public static String translateColorCodes(String text) {
        char[] c = text.toCharArray();
        for (int i = 0; i < c.length - 1; i++) {
            if (c[i] == '&' && "0123456789AaBbCcDdEeFfKkLlMmNnOoRr".indexOf(c[i + 1]) >= 0) {
                c[i] = '§';
                c[i + 1] = Character.toLowerCase(c[i + 1]);
            }
        }
        return new String(c);
    }

    private static void runZoneCommand(MinecraftServer server, String template, ServerPlayer player) {
        String cmd = template.replace("%player%", player.getGameProfile().getName()).trim();
        if (cmd.startsWith("/")) {
            cmd = cmd.substring(1);
        }
        if (cmd.isEmpty()) {
            return;
        }
        try {
            CommandSourceStack source = server.createCommandSourceStack()
                .withPermission(Math.max(2, GammaConfig.REQUIRED_PERMISSION_LEVEL.get()))
                .withLevel(player.serverLevel())
                .withPosition(player.position())
                .withSuppressedOutput();
            server.getCommands().performPrefixedCommand(source, cmd);
        } catch (Exception e) {
            LOGGER.warn("[gammazone] 执行片区命令失败: {}", cmd, e);
        }
    }

    // ------------------------------------------------------------------ 附近片区线框同步

    private static void sendZoneOverlays(MinecraftServer server) {
        GammaZoneData data = GammaZoneData.get(server);
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            UUID id = sp.getUUID();
            PlayerState st = STATES.computeIfAbsent(id, k -> new PlayerState());
            List<ZoneBox> boxes = new ArrayList<>();
            boolean want = GammaConfig.BOUNDARY_VIEW.get() && MODDED_CLIENTS.contains(id) && canManage(sp)
                && isHoldingZoneTool(sp) && hasClientChannel(sp, NearbyZonesPayload.TYPE);
            if (want) {
                ResourceLocation dim = sp.level().dimension().location();
                double range = GammaConfig.BOUNDARY_VIEW_RANGE.get();
                List<GammaRegion> zones = data.inDimension(dim);
                zones.sort(Comparator.comparingDouble(r -> r.distanceTo(sp.position())));
                for (GammaRegion r : zones) {
                    if (boxes.size() >= MAX_OVERLAY_ZONES) {
                        break;
                    }
                    if (isFilteredOut(r)) {
                        continue;
                    }
                    if (r.distanceTo(sp.position()) <= range) {
                        boxes.add(new ZoneBox(r.min.getX(), r.min.getY(), r.min.getZ(),
                            r.max.getX(), r.max.getY(), r.max.getZ(), r.shape.ordinal()));
                    }
                }
            }
            StringBuilder sig = new StringBuilder();
            for (ZoneBox b : boxes) {
                sig.append(b.minX()).append(',').append(b.minY()).append(',').append(b.minZ()).append(',')
                    .append(b.maxX()).append(',').append(b.maxY()).append(',').append(b.maxZ()).append(',')
                    .append(b.shape()).append(';');
            }
            String sigStr = sig.toString();
            if (!sigStr.equals(st.lastOverlaySig)) {
                st.lastOverlaySig = sigStr;
                if (st.sentOnce) {
                    PacketDistributor.sendToPlayer(sp, new NearbyZonesPayload(boxes));
                }
            }
        }
    }

    // ------------------------------------------------------------------ 公共工具

    /** 玩家当前生效的片区（无则 null）。 */
    public static GammaRegion getRegionAt(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return null;
        }
        return effectiveAt(GammaZoneData.get(server), player.level().dimension().location(), player.blockPosition());
    }

    /** 对方连接是否协商了指定负载通道（未装模组的客户端为 false）。 */
    public static boolean hasClientChannel(ServerPlayer player, CustomPacketPayload.Type<?> type) {
        return player.connection instanceof ICommonPacketListener listener && listener.hasChannel(type);
    }

    /** 返回指定维度当前加载的 ServerLevel 的建筑高度范围 [minY, maxY]，未加载时返回 null。 */
    public static int[] buildHeightRange(MinecraftServer server, ResourceLocation dimension) {
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (level == null) {
            return null;
        }
        return new int[]{level.getMinBuildHeight(), level.getMaxBuildHeight() - 1};
    }

    /**
     * 按配置的默认全高设置返回规范化（min/max）并展开后的候选范围，用于"完全相同片区"重复判定。
     */
    public static BlockPos[] candidateBounds(Level level, BlockPos a, BlockPos b) {
        int minX = Math.min(a.getX(), b.getX());
        int minY = Math.min(a.getY(), b.getY());
        int minZ = Math.min(a.getZ(), b.getZ());
        int maxX = Math.max(a.getX(), b.getX());
        int maxY = Math.max(a.getY(), b.getY());
        int maxZ = Math.max(a.getZ(), b.getZ());
        if (GammaConfig.DEFAULT_FULL_HEIGHT.get()) {
            minY = level.getMinBuildHeight();
            maxY = level.getMaxBuildHeight() - 1;
        }
        return new BlockPos[]{new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ)};
    }

    /** 把配置里的默认片区设置应用到新建片区上（平滑过渡、速率、是否全高）。 */
    public static void applyCreationDefaults(GammaRegion region, Level level) {
        region.smooth = GammaConfig.DEFAULT_SMOOTH.get();
        region.smoothSpeed = GammaConfig.clampSmoothSpeed(GammaConfig.DEFAULT_SMOOTH_SPEED_VALUE.get());
        region.announce = true;
        region.shape = GammaRegion.Shape.BOX;
        region.enterText = "";
        region.enterCommand = "";
        region.leaveCommand = "";
        if (GammaConfig.DEFAULT_FULL_HEIGHT.get()) {
            region.setFullHeight(true, level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        }
    }

    // ------------------------------------------------------------------ 设置界面

    /** 给玩家打开（或刷新）片区设置界面；要求有权限且客户端已协商该通道。 */
    public static void openSettings(ServerPlayer player, GammaRegion region) {
        if (!canManage(player)) {
            player.displayClientMessage(Component.literal("§c[伽马片区] §r权限不足：需要权限等级 "
                + GammaConfig.REQUIRED_PERMISSION_LEVEL.get() + " 才能管理片区"), true);
            return;
        }
        if (!hasClientChannel(player, OpenZoneSettingsPayload.TYPE)) {
            player.displayClientMessage(Component.literal("§c[伽马片区] §r打开设置界面需要客户端安装伽马片区模组"), false);
            return;
        }
        PacketDistributor.sendToPlayer(player, OpenZoneSettingsPayload.from(region));
    }

    /** 处理设置界面发来的单项修改，并把最新片区设置回传给该玩家以刷新界面。 */
    public static void applySettingUpdate(ServerPlayer player, String zoneId, String key, double value, String text) {
        if (!canManage(player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        GammaZoneData data = GammaZoneData.get(server);
        GammaRegion region = data.get(zoneId);
        if (region == null) {
            return;
        }
        boolean changed = false;
        switch (key) {
            case "smooth" -> {
                boolean v = value >= 0.5D;
                if (region.smooth != v) {
                    region.smooth = v;
                    changed = true;
                }
            }
            case "speed" -> {
                float v = GammaConfig.clampSmoothSpeed(value);
                if (Math.abs(region.smoothSpeed - v) > 1.0E-4F) {
                    region.smoothSpeed = v;
                    changed = true;
                }
            }
            case "full_height" -> {
                boolean v = value >= 0.5D;
                if (region.fullHeight != v) {
                    int[] range = buildHeightRange(server, region.dimension);
                    if (range == null) {
                        player.displayClientMessage(Component.literal("§c[伽马片区] §r片区所在维度未加载，无法切换全高"), false);
                    } else {
                        region.setFullHeight(v, range[0], range[1]);
                        changed = true;
                    }
                }
            }
            case "announce" -> {
                boolean v = value >= 0.5D;
                if (region.announce != v) {
                    region.announce = v;
                    changed = true;
                }
            }
            case "shape" -> {
                GammaRegion.Shape v = GammaRegion.Shape.byOrdinal((int) Math.round(value));
                if (region.shape != v) {
                    region.shape = v;
                    changed = true;
                }
            }
            case "enter_text" -> {
                String v = sanitizeText(text, 64);
                if (!region.enterText.equals(v)) {
                    region.enterText = v;
                    changed = true;
                }
            }
            default -> {
                // 未知设置项，忽略
            }
        }
        if (changed) {
            data.setDirty();
            refreshAll(server);
        }
        PacketDistributor.sendToPlayer(player, OpenZoneSettingsPayload.from(region));
    }

    public static String sanitizeText(String s, int max) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && sb.length() < max; i++) {
            char c = s.charAt(i);
            if (c >= ' ' && c != '§') {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ 管理界面

    /** 把当前维度的片区列表发给玩家（同时打开/刷新客户端的片区管理界面）。 */
    public static void sendZoneList(ServerPlayer player) {
        if (!canManage(player)) {
            return;
        }
        if (!hasClientChannel(player, ZoneListPayload.TYPE)) {
            player.displayClientMessage(Component.literal("§c[伽马片区] §r打开管理界面需要客户端安装伽马片区模组"), false);
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ResourceLocation dim = player.level().dimension().location();
        List<GammaRegion> zones = GammaZoneData.get(server).inDimension(dim);
        zones.sort(GammaZoneData.EFFECTIVE_ORDER);
        List<ZoneEntry> entries = new ArrayList<>();
        for (GammaRegion r : zones) {
            if (entries.size() >= ZoneListPayload.MAX_ENTRIES) {
                break;
            }
            entries.add(ZoneEntry.from(r));
        }
        PacketDistributor.sendToPlayer(player, new ZoneListPayload(entries));
    }

    /** 处理管理界面的操作：teleport / delete / copy_here / move_here。 */
    public static void handleManageAction(ServerPlayer player, String zoneId, String action) {
        if (!canManage(player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        GammaZoneData data = GammaZoneData.get(server);
        GammaRegion region = data.get(zoneId);
        if (region == null) {
            feedback(player, "§c[伽马片区] §r该片区已不存在");
            sendZoneList(player);
            return;
        }
        switch (action) {
            case "teleport" -> teleportToRegion(player, region);
            case "delete" -> {
                data.remove(region.id);
                refreshAll(server);
                feedback(player, "§a[伽马片区] §r已删除片区 §e" + region.displayName() + " §7" + region.boundsString());
            }
            case "copy_here" -> {
                int maxZones = GammaConfig.MAX_ZONES.get();
                if (data.size() >= maxZones) {
                    feedback(player, "§c[伽马片区] §r片区数量已达上限 " + maxZones);
                } else {
                    copyRegionHere(player, data, region);
                }
            }
            case "move_here" -> moveRegionHere(player, data, region);
            default -> {
                // 未知操作，忽略
            }
        }
        sendZoneList(player);
    }

    private static void feedback(ServerPlayer player, String message) {
        player.displayClientMessage(Component.literal(message), false);
    }

    private static void teleportToRegion(ServerPlayer sp, GammaRegion region) {
        MinecraftServer server = sp.getServer();
        if (server == null) {
            return;
        }
        ServerLevel target = server.getLevel(ResourceKey.create(Registries.DIMENSION, region.dimension));
        if (target == null) {
            feedback(sp, "§c[伽马片区] §r片区所在维度未加载，无法传送");
            return;
        }
        int x = (int) Math.floor(region.centerX());
        int z = (int) Math.floor(region.centerZ());
        int lo = Math.max(region.min.getY(), target.getMinBuildHeight());
        int hi = Math.min(region.max.getY() + 1, target.getMaxBuildHeight() - 1);
        int y = findSafeY(target, x, z, lo, hi);
        sp.teleportTo(target, x + 0.5D, y, z + 0.5D, sp.getYRot(), sp.getXRot());
        feedback(sp, "§a[伽马片区] §r已传送到片区 §e" + region.displayName() + " §7(" + x + ", " + y + ", " + z + ")");
    }

    private static int findSafeY(ServerLevel level, int x, int z, int minY, int maxY) {
        for (int y = maxY - 1; y >= minY; y--) {
            BlockPos feet = new BlockPos(x, y, z);
            BlockPos head = feet.above();
            BlockState fs = level.getBlockState(feet);
            BlockState hs = level.getBlockState(head);
            if (fs.getCollisionShape(level, feet).isEmpty() && hs.getCollisionShape(level, head).isEmpty()
                && fs.getFluidState().isEmpty() && hs.getFluidState().isEmpty()) {
                return y;
            }
        }
        return Math.floorDiv(minY + maxY, 2);
    }

    private static void copyRegionHere(ServerPlayer sp, GammaZoneData data, GammaRegion src) {
        MinecraftServer server = sp.getServer();
        if (server == null) {
            return;
        }
        ServerLevel level = sp.serverLevel();
        int dx = src.sizeX();
        int dz = src.sizeZ();
        BlockPos c = sp.blockPosition();
        int minX = c.getX() - dx / 2;
        int minZ = c.getZ() - dz / 2;
        int[] yRange = centeredY(level, src, c.getY());
        BlockPos a = new BlockPos(minX, yRange[0], minZ);
        BlockPos b = new BlockPos(minX + dx - 1, yRange[1], minZ + dz - 1);
        GammaRegion same = data.findIdentical(level.dimension().location(), a, b);
        if (same != null) {
            feedback(sp, "§c[伽马片区] §r当前位置已有完全相同的片区 §e" + same.displayName() + " §c，不能重复复制");
            return;
        }
        GammaRegion copy = data.add(level.dimension().location(), a, b, src.gamma, src.priority, src.name + " 副本");
        src.copySettingsTo(copy);
        if (src.fullHeight) {
            copy.fullHeight = true;
            copy.baseMinY = src.baseMinY;
            copy.baseMaxY = src.baseMaxY;
        } else {
            copy.fullHeight = false;
            copy.baseMinY = copy.min.getY();
            copy.baseMaxY = copy.max.getY();
        }
        data.setDirty();
        refreshAll(server);
        feedback(sp, "§a[伽马片区] §r已复制 " + src.displayName() + " 到当前位置 → 新片区 §e"
            + copy.displayName() + " §7" + copy.boundsString());
    }

    private static void moveRegionHere(ServerPlayer sp, GammaZoneData data, GammaRegion region) {
        MinecraftServer server = sp.getServer();
        if (server == null) {
            return;
        }
        ServerLevel level = sp.serverLevel();
        int dx = region.sizeX();
        int dz = region.sizeZ();
        BlockPos c = sp.blockPosition();
        int minX = c.getX() - dx / 2;
        int minZ = c.getZ() - dz / 2;
        int[] yRange = centeredY(level, region, c.getY());
        ResourceLocation targetDim = level.dimension().location();
        BlockPos newMin = new BlockPos(minX, yRange[0], minZ);
        BlockPos newMax = new BlockPos(minX + dx - 1, yRange[1], minZ + dz - 1);
        for (GammaRegion other : data.all()) {
            if (other != region && other.dimension.equals(targetDim) && other.min.equals(newMin) && other.max.equals(newMax)) {
                feedback(sp, "§c[伽马片区] §r目标位置已有完全相同的片区 §e" + other.displayName() + " §c，无法移动");
                return;
            }
        }
        region.dimension = targetDim;
        region.min = newMin;
        region.max = newMax;
        if (!region.fullHeight) {
            region.baseMinY = region.min.getY();
            region.baseMaxY = region.max.getY();
        }
        data.setDirty();
        refreshAll(server);
        feedback(sp, "§a[伽马片区] §r已移动 " + region.displayName() + " 到当前位置 §7" + region.boundsString());
    }

    /** 计算以 centerY 为中心的 Y 范围；全高片区直接使用维度建筑高度上下限。 */
    private static int[] centeredY(ServerLevel level, GammaRegion ref, int centerY) {
        int worldMin = level.getMinBuildHeight();
        int worldMax = level.getMaxBuildHeight() - 1;
        if (ref.fullHeight) {
            return new int[]{worldMin, worldMax};
        }
        int h = Math.min(ref.sizeY(), worldMax - worldMin + 1);
        int minY = centerY - h / 2;
        minY = Math.max(worldMin, Math.min(worldMax - h + 1, minY));
        return new int[]{minY, minY + h - 1};
    }

    // ------------------------------------------------------------------ 夜视回退 / 格式化

    private static void applyOrRefreshFallback(ServerPlayer player, PlayerState st) {
        MobEffectInstance cur = player.getEffect(MobEffects.NIGHT_VISION);
        if (!st.fallbackApplied) {
            if (cur != null) {
                // 玩家自带夜视（药水或其他插件给予）：不接管，也不在离开时清除
                return;
            }
            st.fallbackApplied = true;
        }
        if (cur == null || cur.getDuration() < 200) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0, true, false, false));
        }
    }

    private static void clearFallback(ServerPlayer player, PlayerState st) {
        MobEffectInstance cur = player.getEffect(MobEffects.NIGHT_VISION);
        if (cur != null && cur.isAmbient() && !cur.isVisible()) {
            player.removeEffect(MobEffects.NIGHT_VISION);
        }
        st.fallbackApplied = false;
    }

    public static String formatGamma(float value) {
        BigDecimal bd = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.toPlainString();
    }
}
