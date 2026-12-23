package com.gammazone;

import java.util.List;
import java.util.Locale;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * 管理员命令 /gammazone（最低权限等级由配置 requiredPermissionLevel 决定，默认 2=OP）。
 */
public final class GammaCommands {
    private GammaCommands() {
    }

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_IDS = (ctx, builder) -> {
        MinecraftServer server = ctx.getSource().getServer();
        if (server != null) {
            String remaining = builder.getRemainingLowerCase();
            for (GammaRegion r : GammaZoneData.get(server).all()) {
                if (r.id.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                    builder.suggest(r.id);
                }
            }
        }
        return builder.buildFuture();
    };

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // 所有玩家可用：切换本机 HUD（状态显示）开关，仅影响自己的客户端显示
        dispatcher.register(Commands.literal("gammazonehud").executes(GammaCommands::toggleHud));
        dispatcher.register(Commands.literal("gammazone")
            .requires(src -> src.hasPermission(GammaConfig.REQUIRED_PERMISSION_LEVEL.get()))
            .then(Commands.literal("list").executes(GammaCommands::list))
            .then(Commands.literal("here").executes(GammaCommands::here))
            .then(Commands.literal("debug").executes(GammaCommands::debug))
            .then(Commands.literal("info")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(SUGGEST_IDS)
                    .executes(GammaCommands::info)))
            .then(Commands.literal("create")
                .then(Commands.argument("from", BlockPosArgument.blockPos())
                    .then(Commands.argument("to", BlockPosArgument.blockPos())
                        .executes(GammaCommands::createDefault)
                        .then(Commands.argument("gamma", FloatArgumentType.floatArg(-1000.0F, 1000.0F))
                            .executes(GammaCommands::createGamma)
                            .then(Commands.argument("priority", IntegerArgumentType.integer())
                                .executes(GammaCommands::createGammaPriority))))))
            .then(Commands.literal("remove")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(SUGGEST_IDS)
                    .executes(GammaCommands::remove)))
            .then(Commands.literal("setgamma")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(SUGGEST_IDS)
                    .then(Commands.argument("value", FloatArgumentType.floatArg(-1000.0F, 1000.0F))
                        .executes(GammaCommands::setGamma))))
            .then(Commands.literal("setpriority")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(SUGGEST_IDS)
                    .then(Commands.argument("value", IntegerArgumentType.integer())
                        .executes(GammaCommands::setPriority))))
            .then(Commands.literal("set")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(SUGGEST_IDS)
                    .then(Commands.literal("smooth")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "smooth", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "smooth", false))))
                    .then(Commands.literal("speed")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(
                                (float) GammaConfig.MIN_SMOOTH_SPEED, (float) GammaConfig.MAX_SMOOTH_SPEED))
                            .executes(GammaCommands::setSpeed)))
                    .then(Commands.literal("fullheight")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "fullheight", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "fullheight", false))))
                    .then(Commands.literal("announce")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "announce", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "announce", false))))
                    .then(Commands.literal("leaveannounce")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "leaveannounce", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "leaveannounce", false))))
                    .then(Commands.literal("visibleboost")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "visibleboost", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "visibleboost", false))))
                    .then(Commands.literal("nospawn")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "nospawn", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "nospawn", false))))
                    .then(Commands.literal("lightlevel")
                        .then(Commands.argument("value", IntegerArgumentType.integer(0, 15))
                            .executes(GammaCommands::setLightLevel)))
                    .then(Commands.literal("colorexposure")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(-1.0F, 1.0F))
                            .executes(ctx -> setColor(ctx, "exposure"))))
                    .then(Commands.literal("colorcontrast")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.5F, 1.5F))
                            .executes(ctx -> setColor(ctx, "contrast"))))
                    .then(Commands.literal("colorsaturation")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.0F, 2.0F))
                            .executes(ctx -> setColor(ctx, "saturation"))))
                    .then(Commands.literal("colorvibrance")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(0.0F, 1.0F))
                            .executes(ctx -> setColor(ctx, "vibrance"))))
                    .then(Commands.literal("colortemp")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(-1.0F, 1.0F))
                            .executes(ctx -> setColor(ctx, "temp"))))
                    .then(Commands.literal("ai")
                        .then(Commands.literal("开").executes(ctx -> setToggle(ctx, "ai", true)))
                        .then(Commands.literal("关").executes(ctx -> setToggle(ctx, "ai", false))))
                    .then(Commands.literal("enterfont")
                        .then(Commands.argument("font", StringArgumentType.word())
                            .executes(GammaCommands::setEnterFont)))
                    .then(Commands.literal("enterpos")
                        .then(Commands.argument("pos", StringArgumentType.word())
                            .suggests((ctx, b) -> {
                                for (String s : new String[]{"tl", "tc", "tr", "ml", "center", "mr", "bl", "bc", "br"}) {
                                    b.suggest(s);
                                }
                                return b.buildFuture();
                            })
                            .executes(GammaCommands::setEnterPos)))
                    .then(Commands.literal("enterscale")
                        .then(Commands.argument("value", FloatArgumentType.floatArg(GammaRegion.ENTER_SCALE_MIN, GammaRegion.ENTER_SCALE_MAX))
                            .executes(GammaCommands::setEnterScale)))
                    .then(Commands.literal("enteroffset")
                        .then(Commands.argument("x", IntegerArgumentType.integer(-GammaRegion.ENTER_OFFSET_LIMIT, GammaRegion.ENTER_OFFSET_LIMIT))
                            .then(Commands.argument("y", IntegerArgumentType.integer(-GammaRegion.ENTER_OFFSET_LIMIT, GammaRegion.ENTER_OFFSET_LIMIT))
                                .executes(GammaCommands::setEnterOffset))))
                    .then(Commands.literal("enterfade")
                        .then(Commands.argument("fadeIn", FloatArgumentType.floatArg(0.0F, GammaRegion.ENTER_FADE_MAX))
                            .then(Commands.argument("stay", FloatArgumentType.floatArg(GammaRegion.ENTER_STAY_MIN, GammaRegion.ENTER_STAY_MAX))
                                .then(Commands.argument("fadeOut", FloatArgumentType.floatArg(0.0F, GammaRegion.ENTER_FADE_MAX))
                                    .executes(GammaCommands::setEnterFade)))))
                    .then(Commands.literal("entersh")
                        .then(Commands.literal("开").executes(ctx -> setEnterFlag(ctx, "shadow", true)))
                        .then(Commands.literal("关").executes(ctx -> setEnterFlag(ctx, "shadow", false))))
                    .then(Commands.literal("enterbold")
                        .then(Commands.literal("开").executes(ctx -> setEnterFlag(ctx, "bold", true)))
                        .then(Commands.literal("关").executes(ctx -> setEnterFlag(ctx, "bold", false))))
                    .then(Commands.literal("enteritalic")
                        .then(Commands.literal("开").executes(ctx -> setEnterFlag(ctx, "italic", true)))
                        .then(Commands.literal("关").executes(ctx -> setEnterFlag(ctx, "italic", false))))
                    .then(Commands.literal("enterbackground")
                        .then(Commands.literal("开").executes(ctx -> setEnterFlag(ctx, "background", true)))
                        .then(Commands.literal("关").executes(ctx -> setEnterFlag(ctx, "background", false))))
                    .then(Commands.literal("shape")
                        .then(Commands.literal("box").executes(ctx -> setShape(ctx, GammaRegion.Shape.BOX)))
                        .then(Commands.literal("sphere").executes(ctx -> setShape(ctx, GammaRegion.Shape.SPHERE)))
                        .then(Commands.literal("cylinder").executes(ctx -> setShape(ctx, GammaRegion.Shape.CYLINDER))))
                    .then(Commands.literal("entertext")
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                            .executes(GammaCommands::setEnterText)))
                    .then(Commands.literal("entercommand")
                        .then(Commands.argument("command", StringArgumentType.greedyString())
                            .executes(ctx -> setTrigger(ctx, "entercommand"))))
                    .then(Commands.literal("leavecommand")
                        .then(Commands.argument("command", StringArgumentType.greedyString())
                            .executes(ctx -> setTrigger(ctx, "leavecommand"))))))
            .then(Commands.literal("rename")
                .then(Commands.argument("id", StringArgumentType.word()).suggests(SUGGEST_IDS)
                    .then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(GammaCommands::rename))))
            .then(Commands.literal("clear")
                .then(Commands.literal("confirm").executes(GammaCommands::clear)))
        );
    }

    private static String onOff(boolean value) {
        return value ? "开" : "关";
    }

    private static String describeColor(GammaRegion r) {
        if (!r.aiEnhance && Math.abs(r.colorExposure) < 1.0E-3F && Math.abs(r.colorContrast - 1.0F) < 1.0E-3F
            && Math.abs(r.colorSaturation - 1.0F) < 1.0E-3F && Math.abs(r.colorVibrance) < 1.0E-3F
            && Math.abs(r.colorTemp) < 1.0E-3F) {
            return "关";
        }
        StringBuilder s = new StringBuilder();
        if (r.aiEnhance) s.append("AI开 ");
        if (Math.abs(r.colorExposure) >= 1.0E-3F) s.append("曝光").append(GammaManager.formatGamma(r.colorExposure)).append(" ");
        if (Math.abs(r.colorContrast - 1.0F) >= 1.0E-3F) s.append("对比").append(GammaManager.formatGamma(r.colorContrast)).append(" ");
        if (Math.abs(r.colorSaturation - 1.0F) >= 1.0E-3F) s.append("饱和").append(GammaManager.formatGamma(r.colorSaturation)).append(" ");
        if (Math.abs(r.colorVibrance) >= 1.0E-3F) s.append("鲜艳").append(GammaManager.formatGamma(r.colorVibrance)).append(" ");
        if (Math.abs(r.colorTemp) >= 1.0E-3F) s.append("色温").append(GammaManager.formatGamma(r.colorTemp)).append(" ");
        return s.toString().trim();
    }

    private static Component describe(GammaRegion r, String prefix) {
        StringBuilder sb = new StringBuilder();
        sb.append(prefix).append("§e").append(r.displayName())
            .append(" §7| §r区域 ").append(r.boundsString())
            .append(" §7| §r尺寸 ").append(r.sizeString())
            .append(" §7| §r形状 ").append(r.shape.label)
            .append(" §7| §r伽马 §a").append(GammaManager.formatGamma(r.gamma))
            .append(" §7| §r优先级 ").append(r.priority)
            .append(" §7| §r平滑 ").append(r.smooth ? "开(" + GammaManager.formatGamma(r.smoothSpeed) + "/秒)" : "关")
            .append(" §7| §r全高 ").append(onOff(r.fullHeight))
            .append(" §7| §r进入提示 ").append(onOff(r.announce))
            .append(" §7| §r离开提示 ").append(onOff(r.leaveAnnounce))
            .append(" §7| §r视野提亮 ").append(onOff(r.visibleBoost))
            .append(" §7| §r防刷怪 ").append(onOff(r.noSpawn))
            .append(" §7| §r虚拟补光 ").append(r.lightLevel <= 0
                ? "自动(" + Math.max(1, Math.min(15, Math.round((r.gamma - 1.0F) * 4.0F))) + ")"
                : String.valueOf(r.lightLevel))
            .append(" §7| §r色彩 ").append(describeColor(r));
        if (!r.enterText.isEmpty() || !r.enterCommand.isEmpty() || !r.leaveCommand.isEmpty()) {
            sb.append(" §7| §r自定义：");
            if (!r.enterText.isEmpty()) {
                sb.append("进入文字 ");
            }
            if (!r.enterCommand.isEmpty()) {
                sb.append("进入命令 ");
            }
            if (!r.leaveCommand.isEmpty()) {
                sb.append("离开命令");
            }
        }
        return Component.literal(sb.toString());
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        ResourceLocation dim = src.getLevel().dimension().location();
        List<GammaRegion> list = GammaZoneData.get(server).inDimension(dim);
        if (list.isEmpty()) {
            src.sendSuccess(() -> Component.literal("当前维度（" + dim + "）没有伽马片区"), false);
            return 0;
        }
        list.sort(GammaZoneData.EFFECTIVE_ORDER);
        final int total = list.size();
        src.sendSuccess(() -> Component.literal("当前维度（" + dim + "）共有 " + total + " 个伽马片区，按生效优先级排序："), false);
        int shown = 0;
        for (GammaRegion r : list) {
            if (shown >= 50) {
                break;
            }
            shown++;
            src.sendSuccess(() -> describe(r, " "), false);
        }
        if (total > shown) {
            final int rest = total - shown;
            src.sendSuccess(() -> Component.literal(" …… 其余 " + rest + " 个已省略，可用 /gammazone info <id> 查看"), false);
        }
        return total;
    }

    private static int here(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        BlockPos pos = blockPosOf(src);
        List<GammaRegion> list = GammaZoneData.get(server).containing(level.dimension().location(), pos);
        if (list.isEmpty()) {
            src.sendSuccess(() -> Component.literal("当前位置 " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + " 不在任何伽马片区内"), false);
            return 0;
        }
        GammaRegion first = list.get(0);
        src.sendSuccess(() -> Component.literal("当前位置 " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()
            + " 位于 " + list.size() + " 个片区内，生效的是 " + first.displayName()
            + "（伽马 " + GammaManager.formatGamma(first.gamma) + "）："), false);
        for (GammaRegion r : list) {
            src.sendSuccess(() -> describe(r, " "), false);
        }
        return list.size();
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = GammaZoneData.get(src.getServer()).get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        src.sendSuccess(() -> describe(r, "").copy().append(Component.literal(" §7| §r维度 " + r.dimension)), false);
        if (!r.enterText.isEmpty()) {
            src.sendSuccess(() -> Component.literal(" §7进入提示文字: §r" + r.enterText), false);
        }
        if (!r.enterCommand.isEmpty()) {
            src.sendSuccess(() -> Component.literal(" §7进入命令: §r" + r.enterCommand), false);
        }
        if (!r.leaveCommand.isEmpty()) {
            src.sendSuccess(() -> Component.literal(" §7离开命令: §r" + r.leaveCommand), false);
        }
        src.sendSuccess(() -> Component.literal(" §7进入提示样式: §r字体="
            + (r.enterFont.isEmpty() ? "默认" : r.enterFont)
            + " 位置=" + GammaRegion.PromptAnchor.byOrdinal(r.enterAnchor).label
            + " 偏移=" + r.enterOffsetX + "," + r.enterOffsetY
            + " 缩放=" + GammaManager.formatGamma(r.enterScale)
            + " 粗体=" + onOff(r.enterBold) + " 斜体=" + onOff(r.enterItalic)
            + " 阴影=" + onOff(r.enterShadow) + " 背景=" + onOff(r.enterBackground)
            + " 淡入/停留/淡出=" + GammaManager.formatGamma(r.enterFadeIn) + "/"
            + GammaManager.formatGamma(r.enterStay) + "/" + GammaManager.formatGamma(r.enterFadeOut) + " 秒"), false);
        return 1;
    }

    private static int debug(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (!(src.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp)) {
            src.sendFailure(Component.literal("该命令只能由玩家执行"));
            return 0;
        }
        GammaRegion here = GammaManager.getRegionAt(sp);
        String msg = "§b[伽马片区诊断] §r玩家 " + sp.getGameProfile().getName()
            + " §7| §r服务端识别为模组客户端：" + onOff(GammaManager.isModdedClient(sp))
            + " §7| §r通道 gamma_state=" + onOff(GammaManager.hasClientChannel(sp, GammaNetwork.GammaStatePayload.TYPE))
            + " zone_hint=" + onOff(GammaManager.hasClientChannel(sp, GammaNetwork.ZoneHintPayload.TYPE))
            + " boost_zones=" + onOff(GammaManager.hasClientChannel(sp, GammaNetwork.BoostZonesPayload.TYPE))
            + " §7| §r夜视回退开关=" + onOff(GammaConfig.NIGHT_VISION_FALLBACK.get())
            + " 已施加=" + onOff(GammaManager.isFallbackApplied(sp))
            + " §7| §r所在片区=" + (here == null ? "无" : here.displayName());
        src.sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static int createDefault(CommandContext<CommandSourceStack> ctx) {
        return create(ctx, null, null);
    }

    private static int createGamma(CommandContext<CommandSourceStack> ctx) {
        return create(ctx, FloatArgumentType.getFloat(ctx, "gamma"), null);
    }

    private static int createGammaPriority(CommandContext<CommandSourceStack> ctx) {
        return create(ctx, FloatArgumentType.getFloat(ctx, "gamma"), IntegerArgumentType.getInteger(ctx, "priority"));
    }

    private static int create(CommandContext<CommandSourceStack> ctx, Float gammaArg, Integer priorityArg) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        ServerLevel level = src.getLevel();
        BlockPos a = BlockPosArgument.getBlockPos(ctx, "from");
        BlockPos b = BlockPosArgument.getBlockPos(ctx, "to");

        double minGamma = GammaConfig.minGamma();
        double maxGamma = GammaConfig.maxGamma();
        double requested = gammaArg != null ? gammaArg.doubleValue() : GammaConfig.DEFAULT_GAMMA.get();
        if (requested < minGamma || requested > maxGamma) {
            double shown = requested;
            src.sendFailure(Component.literal("伽马值 " + GammaManager.formatGamma((float) shown) + " 超出允许范围 ["
                + GammaManager.formatGamma((float) minGamma) + ", " + GammaManager.formatGamma((float) maxGamma)
                + "]（可在 config/gammazone-common.toml 调整）"));
            return 0;
        }
        float gamma = (float) requested;
        int priority = priorityArg != null ? priorityArg : 0;

        GammaZoneData data = GammaZoneData.get(server);
        BlockPos[] cand = GammaManager.candidateBounds(level, a, b);
        GammaRegion identical = data.findIdentical(level.dimension().location(), cand[0], cand[1]);
        if (identical != null) {
            src.sendFailure(Component.literal("已存在完全相同的片区 " + identical.displayName() + " [" + identical.id
                + "] " + identical.boundsString() + "，不能重复创建"));
            return 0;
        }
        int maxZones = GammaConfig.MAX_ZONES.get();
        if (data.size() >= maxZones) {
            src.sendFailure(Component.literal("片区数量已达上限 " + maxZones + "，请先删除不用的片区"));
            return 0;
        }

        GammaRegion region = data.add(level.dimension().location(), a, b, gamma, priority, null);
        GammaManager.applyCreationDefaults(region, level);
        data.setDirty();
        GammaManager.refreshAll(server);

        final String dimStr = level.dimension().location().toString();
        src.sendSuccess(() -> Component.literal("已创建伽马片区 " + region.displayName()
            + "（维度 " + dimStr + "） " + region.boundsString()
            + " 尺寸 " + region.sizeString()
            + " 伽马 " + GammaManager.formatGamma(gamma)
            + " 优先级 " + priority
            + " 平滑 " + (region.smooth ? "开(" + GammaManager.formatGamma(region.smoothSpeed) + "/秒)" : "关")
            + " 形状 " + region.shape.label
            + " 全高 " + onOff(region.fullHeight)), true);
        return 1;
    }

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        data.remove(id);
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("已删除片区 " + r.displayName() + " " + r.boundsString()), true);
        return 1;
    }

    private static int setGamma(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        float value = FloatArgumentType.getFloat(ctx, "value");
        double minGamma = GammaConfig.minGamma();
        double maxGamma = GammaConfig.maxGamma();
        if (value < minGamma || value > maxGamma) {
            src.sendFailure(Component.literal("伽马值 " + GammaManager.formatGamma(value) + " 超出允许范围 ["
                + GammaManager.formatGamma((float) minGamma) + ", " + GammaManager.formatGamma((float) maxGamma) + "]"));
            return 0;
        }
        float old = r.gamma;
        r.gamma = value;
        data.setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 伽马 " + GammaManager.formatGamma(old)
            + " → " + GammaManager.formatGamma(value)), true);
        return 1;
    }

    private static int setPriority(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        int value = IntegerArgumentType.getInteger(ctx, "value");
        int old = r.priority;
        r.priority = value;
        data.setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 优先级 " + old + " → " + value), true);
        return 1;
    }

    private static int setSpeed(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        float value = FloatArgumentType.getFloat(ctx, "value");
        float old = r.smoothSpeed;
        r.smoothSpeed = GammaConfig.clampSmoothSpeed(value);
        data.setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 平滑过渡速率 "
            + GammaManager.formatGamma(old) + " → " + GammaManager.formatGamma(r.smoothSpeed) + " /秒"), true);
        return 1;
    }

    private static int setShape(CommandContext<CommandSourceStack> ctx, GammaRegion.Shape shape) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        r.shape = shape;
        data.setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 形状已设为 " + shape.label), true);
        return 1;
    }

    private static int setEnterText(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        String raw = StringArgumentType.getString(ctx, "text").trim();
        if (raw.equals("无") || raw.equals("清除") || raw.equals("-")) {
            r.enterText = "";
        } else {
            r.enterText = GammaManager.sanitizeText(raw, 64);
        }
        data.setDirty();
        GammaManager.refreshAll(server);
        final String shown = r.enterText.isEmpty() ? "（已清除，使用默认提示）" : "：" + r.enterText;
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 进入提示文字" + shown), true);
        return 1;
    }

    private static int setTrigger(CommandContext<CommandSourceStack> ctx, String which) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        String raw = StringArgumentType.getString(ctx, "command").trim();
        boolean clear = raw.equals("无") || raw.equals("清除") || raw.equals("-");
        String value = clear ? "" : GammaManager.sanitizeText(raw, 256);
        if (value.startsWith("/")) {
            value = value.substring(1);
        }
        boolean enter = which.equals("entercommand");
        if (enter) {
            r.enterCommand = value;
        } else {
            r.leaveCommand = value;
        }
        data.setDirty();
        String label = enter ? "进入命令" : "离开命令";
        final String shown = value.isEmpty() ? "（已清除）" : "：" + value;
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " " + label + shown), true);
        return 1;
    }

    private static int setToggle(CommandContext<CommandSourceStack> ctx, String what, boolean on) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        String msg;
        switch (what) {
            case "smooth" -> {
                r.smooth = on;
                msg = "片区 " + r.displayName() + " 平滑过渡：" + onOff(on);
            }
            case "announce" -> {
                r.announce = on;
                msg = "片区 " + r.displayName() + " 进入提示文字：" + onOff(on);
            }
            case "leaveannounce" -> {
                r.leaveAnnounce = on;
                msg = "片区 " + r.displayName() + " 离开提示文字：" + onOff(on);
            }
            case "visibleboost" -> {
                r.visibleBoost = on;
                msg = "片区 " + r.displayName() + " 视野外可见时同步提亮：" + onOff(on);
            }
            case "nospawn" -> {
                r.noSpawn = on;
                msg = "片区 " + r.displayName() + " 防刷怪：" + onOff(on);
            }
            case "ai" -> {
                r.aiEnhance = on;
                msg = "片区 " + r.displayName() + " AI 自动亮度与色彩：" + onOff(on);
            }
            case "fullheight" -> {
                if (r.fullHeight == on) {
                    final String already = "片区 " + r.displayName() + " 选取全部高度已是 " + onOff(on) + "，范围 " + r.boundsString();
                    src.sendSuccess(() -> Component.literal(already), false);
                    return 1;
                }
                int[] range = GammaManager.buildHeightRange(server, r.dimension);
                if (range == null) {
                    src.sendFailure(Component.literal("片区所在维度未加载，无法切换全高"));
                    return 0;
                }
                r.setFullHeight(on, range[0], range[1]);
                msg = "片区 " + r.displayName() + " 选取 XZ 矩形全部高度：" + onOff(on)
                    + "，当前范围 " + r.boundsString() + " 尺寸 " + r.sizeString();
            }
            default -> {
                return 0;
            }
        }
        data.setDirty();
        GammaManager.refreshAll(server);
        final String out = msg;
        src.sendSuccess(() -> Component.literal(out), true);
        return 1;
    }

    private static GammaRegion editableZone(CommandSourceStack src, CommandContext<CommandSourceStack> ctx, MinecraftServer server) {
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = GammaZoneData.get(server).get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
        }
        return r;
    }

    private static int setLightLevel(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        int v = GammaRegion.clampLightLevel(IntegerArgumentType.getInteger(ctx, "value"));
        r.lightLevel = v;
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        final String shown = v <= 0 ? "自动（按伽马换算）" : String.valueOf(v);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 虚拟补光等级：" + shown), true);
        return 1;
    }

    private static int setColor(CommandContext<CommandSourceStack> ctx, String what) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        float v = FloatArgumentType.getFloat(ctx, "value");
        String label;
        float shown;
        switch (what) {
            case "exposure" -> {
                r.colorExposure = GammaRegion.clampColorExposure(v);
                label = "曝光补偿(EV)";
                shown = r.colorExposure;
            }
            case "contrast" -> {
                r.colorContrast = GammaRegion.clampColorContrast(v);
                label = "对比度";
                shown = r.colorContrast;
            }
            case "saturation" -> {
                r.colorSaturation = GammaRegion.clampColorSaturation(v);
                label = "饱和度";
                shown = r.colorSaturation;
            }
            case "vibrance" -> {
                r.colorVibrance = GammaRegion.clampColorVibrance(v);
                label = "鲜艳度";
                shown = r.colorVibrance;
            }
            case "temp" -> {
                r.colorTemp = GammaRegion.clampColorTemp(v);
                label = "色温(-冷/+暖)";
                shown = r.colorTemp;
            }
            default -> {
                return 0;
            }
        }
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        final String msg = "片区 " + r.displayName() + " " + label + "：" + GammaManager.formatGamma(shown);
        src.sendSuccess(() -> Component.literal(msg), true);
        return 1;
    }

    private static int setEnterFont(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        String raw = StringArgumentType.getString(ctx, "font").trim();
        String font;
        if (raw.equals("默认") || raw.equals("default") || raw.equals("-") || raw.equals("无")) {
            font = "";
        } else {
            font = GammaRegion.normalizeFontId(raw);
            if (font.isEmpty()) {
                src.sendFailure(Component.literal("字体 ID 格式不正确，应为 命名空间:字体名（例如 server:my_font），需客户端已加载该字体"));
                return 0;
            }
        }
        r.enterFont = font;
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        final String shown = font.isEmpty() ? "（默认字体）" : "：" + font;
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 进入提示字体" + shown), true);
        return 1;
    }

    private static int setEnterPos(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        String key = StringArgumentType.getString(ctx, "pos").toLowerCase(Locale.ROOT);
        int anchor;
        switch (key) {
            case "tl", "top_left" -> anchor = 0;
            case "tc", "top_center" -> anchor = 1;
            case "tr", "top_right" -> anchor = 2;
            case "ml", "middle_left" -> anchor = 3;
            case "center", "c" -> anchor = 4;
            case "mr", "middle_right" -> anchor = 5;
            case "bl", "bottom_left" -> anchor = 6;
            case "bc", "bottom_center" -> anchor = 7;
            case "br", "bottom_right" -> anchor = 8;
            default -> {
                src.sendFailure(Component.literal("未知位置，可用：tl tc tr ml center mr bl bc br"));
                return 0;
            }
        }
        r.enterAnchor = anchor;
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        final String label = GammaRegion.PromptAnchor.byOrdinal(anchor).label;
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 进入提示位置：" + label), true);
        return 1;
    }

    private static int setEnterScale(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        float v = GammaRegion.clampEnterScale(FloatArgumentType.getFloat(ctx, "value"));
        r.enterScale = v;
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 进入提示缩放："
            + GammaManager.formatGamma(v) + " 倍"), true);
        return 1;
    }

    private static int setEnterOffset(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        int x = GammaRegion.clampEnterOffset(IntegerArgumentType.getInteger(ctx, "x"));
        int y = GammaRegion.clampEnterOffset(IntegerArgumentType.getInteger(ctx, "y"));
        r.enterOffsetX = x;
        r.enterOffsetY = y;
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 进入提示偏移：" + x + ", " + y), true);
        return 1;
    }

    private static int setEnterFade(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        float fi = GammaRegion.clampEnterFade(FloatArgumentType.getFloat(ctx, "fadeIn"));
        float stay = GammaRegion.clampEnterStay(FloatArgumentType.getFloat(ctx, "stay"));
        float fo = GammaRegion.clampEnterFade(FloatArgumentType.getFloat(ctx, "fadeOut"));
        r.enterFadeIn = fi;
        r.enterStay = stay;
        r.enterFadeOut = fo;
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.displayName() + " 进入提示时长（淡入/停留/淡出）："
            + GammaManager.formatGamma(fi) + " / " + GammaManager.formatGamma(stay) + " / "
            + GammaManager.formatGamma(fo) + " 秒"), true);
        return 1;
    }

    private static int setEnterFlag(CommandContext<CommandSourceStack> ctx, String flag, boolean on) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaRegion r = editableZone(src, ctx, server);
        if (r == null) {
            return 0;
        }
        String label;
        switch (flag) {
            case "shadow" -> {
                r.enterShadow = on;
                label = "阴影";
            }
            case "bold" -> {
                r.enterBold = on;
                label = "粗体";
            }
            case "italic" -> {
                r.enterItalic = on;
                label = "斜体";
            }
            case "background" -> {
                r.enterBackground = on;
                label = "背景条";
            }
            default -> {
                return 0;
            }
        }
        GammaZoneData.get(server).setDirty();
        GammaManager.refreshAll(server);
        final String out = "片区 " + r.displayName() + " 进入提示" + label + "：" + onOff(on);
        src.sendSuccess(() -> Component.literal(out), true);
        return 1;
    }

    private static int rename(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        GammaZoneData data = GammaZoneData.get(server);
        String id = StringArgumentType.getString(ctx, "id").toLowerCase(Locale.ROOT);
        GammaRegion r = data.get(id);
        if (r == null) {
            src.sendFailure(Component.literal("未找到片区: " + id));
            return 0;
        }
        String name = StringArgumentType.getString(ctx, "name").trim();
        if (name.isEmpty()) {
            src.sendFailure(Component.literal("名称不能为空"));
            return 0;
        }
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        r.name = name;
        data.setDirty();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("片区 " + r.id + " 已重命名为 " + r.displayName()), true);
        return 1;
    }

    private static int clear(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        MinecraftServer server = src.getServer();
        int removed = GammaZoneData.get(server).clearAll();
        GammaManager.refreshAll(server);
        src.sendSuccess(() -> Component.literal("已清空全部 " + removed + " 个伽马片区"), true);
        return removed;
    }

    private static int toggleHud(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        if (src.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
            if (GammaManager.hasClientChannel(sp, GammaNetwork.ToggleHudPayload.TYPE)) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, new GammaNetwork.ToggleHudPayload());
            } else {
                src.sendFailure(Component.literal("切换 HUD 需要客户端安装伽马片区模组"));
                return 0;
            }
            return 1;
        }
        src.sendFailure(Component.literal("该命令只能由玩家执行"));
        return 0;
    }

    private static BlockPos blockPosOf(CommandSourceStack src) {
        double x = src.getPosition().x;
        double y = src.getPosition().y;
        double z = src.getPosition().z;
        return BlockPos.containing(x, y, z);
    }
}
