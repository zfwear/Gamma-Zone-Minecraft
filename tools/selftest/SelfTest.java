import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaNetwork;
import com.gammazone.GammaRegion;
import com.gammazone.GammaZoneData;
import com.gammazone.SelectionManager;
import com.gammazone.client.ShaderBrightnessOverlay;
import com.gammazone.client.ShaderCompat;

import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 离线自测：不启动游戏，直接用运行库验证片区存储、NBT 往返与生效判定逻辑。
 * 运行方式见 gamma-zone/tools/run_selftest.ps1
 */
public final class SelfTest {
    private static int passed = 0;

    private static void check(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError("FAILED: " + name);
        }
        passed++;
        System.out.println("PASS  " + name);
    }

    public static void main(String[] args) {
        ResourceLocation overworld = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
        ResourceLocation nether = ResourceLocation.fromNamespaceAndPath("minecraft", "the_nether");
        GammaZoneData data = new GammaZoneData();

        // --- 创建与规范化 ---
        GammaRegion a = data.add(overworld, new BlockPos(10, 80, 10), new BlockPos(0, 60, 0), 4.0F, 0, null);
        check(a.id.equals("z1"), "auto id z1");
        check(a.min.equals(new BlockPos(0, 60, 0)) && a.max.equals(new BlockPos(10, 80, 10)), "corners normalized min/max");
        check(a.sizeX() == 11 && a.sizeY() == 21 && a.sizeZ() == 11, "inclusive size 11x21x11");
        check(a.volume() == 11.0 * 21.0 * 11.0, "volume");

        GammaRegion b = data.add(overworld, new BlockPos(5, 60, 5), new BlockPos(20, 80, 20), 8.0F, 0, "大厅");
        check(b.id.equals("z2") && b.name.equals("大厅"), "auto id z2 + label");
        check(b.displayName().equals("大厅 (z2)"), "displayName with label");
        check(a.displayName().equals("z1"), "displayName without label");

        GammaRegion c = data.add(overworld, new BlockPos(6, 60, 6), new BlockPos(9, 80, 9), 2.0F, 0, null);
        GammaRegion d = data.add(overworld, new BlockPos(7, 60, 7), new BlockPos(8, 80, 8), 1.0F, 5, null);

        // --- 包含与重叠判定 ---
        BlockPos inside = new BlockPos(7, 70, 7);
        List<GammaRegion> stack = data.containing(overworld, inside);
        check(stack.size() == 4, "4 overlapping regions at (7,70,7)");
        check(stack.get(0).id.equals("z4"), "highest priority (z4, prio 5) wins");
        check(stack.get(1).id.equals("z2"), "then highest gamma (z2, gamma 8)");
        check(stack.get(2).id.equals("z1"), "then gamma 4 (z1)");
        check(stack.get(3).id.equals("z3"), "lowest gamma last (z3)");
        check(data.findEffective(overworld, inside).id.equals("z4"), "findEffective == top of stack");

        BlockPos inAandBbOnly = new BlockPos(5, 70, 5);
        check(data.findEffective(overworld, inAandBbOnly).id.equals("z2"), "z2 beats z1 by gamma on tie priority");

        check(data.findEffective(overworld, new BlockPos(10, 80, 10)).id.equals("z2"), "max boundary inclusive, overlap picks z2");
        check(data.findEffective(overworld, new BlockPos(0, 60, 0)).id.equals("z1"), "min boundary inclusive");
        check(data.findEffective(overworld, new BlockPos(21, 70, 21)) == null, "outside all regions -> null");
        check(data.findEffective(nether, inside) == null, "dimension isolation (nether empty)");
        check(data.inDimension(overworld).size() == 4 && data.inDimension(nether).isEmpty(), "inDimension counts");

        // --- 同优先级同伽马：体积小者胜；体积相同：先创建者胜 ---
        GammaRegion e = data.add(overworld, new BlockPos(100, 60, 100), new BlockPos(110, 70, 110), 3.0F, 0, null);
        GammaRegion f = data.add(overworld, new BlockPos(104, 64, 104), new BlockPos(106, 66, 106), 3.0F, 0, null);
        check(data.findEffective(overworld, new BlockPos(105, 65, 105)).id.equals(f.id), "same priority/gamma -> smaller volume wins");
        GammaRegion g = data.add(overworld, new BlockPos(104, 64, 104), new BlockPos(106, 66, 106), 3.0F, 0, null);
        check(data.findEffective(overworld, new BlockPos(105, 65, 105)).id.equals(f.id), "same volume/gamma/prio -> earlier created wins");

        // --- 最近距离 ---
        check(Math.abs(e.distanceTo(new Vec3(90.0, 65.0, 105.0)) - 10.0) < 1e-9, "distanceTo outside (10 blocks)");
        check(e.distanceTo(new Vec3(105.0, 65.0, 105.0)) == 0.0, "distanceTo inside == 0");
        check(data.nearest(overworld, new Vec3(90.0, 65.0, 105.0), 64.0).id.equals(e.id), "nearest picks z5");
        check(data.nearest(overworld, new Vec3(90.0, 65.0, 105.0), 5.0) == null, "nearest respects max distance");
        check(data.nearest(nether, new Vec3(105.0, 65.0, 105.0), 64.0) == null, "nearest respects dimension");

        // --- 查询 / 删除 ---
        check(data.get("Z2") != null && data.get("z2").id.equals("z2"), "get is case-insensitive");
        check(data.size() == 7, "size == 7");
        check(data.remove("z3") && data.get("z3") == null && !data.remove("z3"), "remove existing / missing");
        int before = data.size();
        boolean dirtyBefore = data.isDirty();

        // --- NBT 往返 ---
        CompoundTag tag = data.save(new CompoundTag(), null);
        check(tag.getList("regions", 10).size() == 6, "saved 6 regions after removal");
        GammaZoneData loaded = GammaZoneData.load(tag, null);
        check(loaded.size() == 6, "reloaded 6 regions");
        GammaRegion rz2 = loaded.get("z2");
        check(rz2 != null && rz2.name.equals("大厅") && rz2.gamma == 8.0F && rz2.priority == 0
            && rz2.min.equals(new BlockPos(5, 60, 5)) && rz2.max.equals(new BlockPos(20, 80, 20))
            && rz2.dimension.equals(overworld), "z2 round-trip fields");
        GammaRegion rz4 = loaded.get("z4");
        check(rz4 != null && rz4.priority == 5 && rz4.gamma == 1.0F, "z4 round-trip priority/gamma");
        check(loaded.findEffective(overworld, inside).id.equals("z4"), "reloaded effective selection identical");
        GammaRegion zNew = loaded.add(overworld, new BlockPos(0, 0, 0), new BlockPos(1, 1, 1), 2.0F, 0, null);
        check(zNew.id.equals("z8"), "nextId continues after reload (z8), got " + zNew.id);
        check(loaded.save(new CompoundTag(), null).getList("regions", 10).size() == 7, "re-save after reload");

        // --- 损坏数据容错 ---
        CompoundTag badRegion = new CompoundTag();
        badRegion.putString("id", "broken");
        badRegion.putString("dim", "not a valid id!!");
        check(GammaRegion.load(badRegion) == null, "invalid dimension -> load returns null");
        CompoundTag shortRegion = new CompoundTag();
        shortRegion.putString("id", "x");
        shortRegion.putString("dim", "minecraft:overworld");
        shortRegion.putIntArray("min", new int[]{1, 2});
        check(GammaRegion.load(shortRegion) == null, "short coordinate array -> load returns null");
        CompoundTag weirdGamma = new CompoundTag();
        weirdGamma.putString("id", "nan");
        weirdGamma.putString("dim", "minecraft:overworld");
        weirdGamma.putIntArray("min", new int[]{0, 0, 0});
        weirdGamma.putIntArray("max", new int[]{1, 1, 1});
        weirdGamma.putFloat("gamma", Float.NaN);
        GammaRegion fixed = GammaRegion.load(weirdGamma);
        check(fixed != null && fixed.gamma == 4.0F, "NaN gamma sanitized to default 4.0");

        // --- 选区 ---
        SelectionManager.clear(null);
        SelectionManager.Selection sel = SelectionManager.getOrCreate(java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"));
        sel.dimension = overworld;
        sel.corner1 = new BlockPos(0, 0, 0);
        check(!sel.isCompleteFor(overworld), "selection incomplete with one corner");
        sel.corner2 = new BlockPos(5, 5, 5);
        check(sel.isCompleteFor(overworld) && !sel.isCompleteFor(nether), "selection complete only in its dimension");

        // 标尺顺序选点（无需潜行）：第一次起点、第二次终点、完成后再次右键重新开始
        SelectionManager.Selection pick = new SelectionManager.Selection();
        pick.dimension = overworld;
        check(!SelectionManager.pickCorner(pick, overworld, new BlockPos(1, 64, 1)), "pick 1 -> start, not complete");
        check(new BlockPos(1, 64, 1).equals(pick.corner1) && pick.corner2 == null, "pick 1 sets corner1 only");
        check(SelectionManager.pickCorner(pick, overworld, new BlockPos(5, 70, 5)), "pick 2 -> end, complete");
        check(new BlockPos(5, 70, 5).equals(pick.corner2) && pick.isCompleteFor(overworld), "pick 2 sets corner2 and completes selection");
        check(!SelectionManager.pickCorner(pick, overworld, new BlockPos(9, 80, 9)), "pick 3 -> restarts selection (not complete)");
        check(new BlockPos(9, 80, 9).equals(pick.corner1) && pick.corner2 == null, "pick 3 moves corner1 to new point and clears corner2");
        check(SelectionManager.pickCorner(pick, overworld, new BlockPos(2, 60, 2)) && new BlockPos(2, 60, 2).equals(pick.corner2), "pick 4 -> completes again");
        check(!SelectionManager.pickCorner(pick, nether, new BlockPos(0, 0, 0)) && pick.dimension.equals(nether)
            && pick.corner1.equals(new BlockPos(0, 0, 0)) && pick.corner2 == null, "dimension change resets and starts new selection");

        // --- 格式化 ---
        check(GammaManager.formatGamma(4.0F).equals("4"), "formatGamma 4.0 -> 4");
        check(GammaManager.formatGamma(4.5F).equals("4.5"), "formatGamma 4.5 -> 4.5");
        check(GammaManager.formatGamma(0.0F).equals("0"), "formatGamma 0 -> 0");
        check(GammaManager.formatGamma(0.25F).equals("0.25"), "formatGamma 0.25 -> 0.25");
        check(GammaManager.formatGamma(3.333F).equals("3.33"), "formatGamma 3.333 -> 3.33");
        check(GammaManager.formatGamma(20.0F).equals("20"), "formatGamma 20 -> 20");

        // ===== 第二阶段新增：平滑过渡 / 全高 / 提示文字 字段与 NBT =====
        GammaRegion s = data.add(overworld, new BlockPos(200, 64, 200), new BlockPos(210, 70, 210), 5.0F, 0, null);
        check(s.smooth && s.smoothSpeed == 2.0F && !s.fullHeight && s.announce,
            "new region defaults: smooth on, speed 2.0, fullHeight off, announce on");
        check(s.baseMinY == 64 && s.baseMaxY == 70, "base Y initialized from corners");

        s.setFullHeight(true, -64, 319);
        check(s.fullHeight && s.min.getY() == -64 && s.max.getY() == 319,
            "fullHeight on expands Y to world limits (-64..319)");
        check(s.min.getX() == 200 && s.max.getX() == 210 && s.min.getZ() == 200 && s.max.getZ() == 210,
            "fullHeight keeps XZ rectangle unchanged");
        check(s.sizeY() == 384 && s.sizeX() == 11 && s.sizeZ() == 11, "fullHeight size 11x384x11");
        check(s.contains(new BlockPos(205, 319, 205)) && s.contains(new BlockPos(205, -64, 205))
            && s.contains(new BlockPos(205, 60, 205)), "fullHeight covers world bottom, top and original Y");
        check(!s.contains(new BlockPos(199, 60, 205)), "fullHeight still excludes outside XZ");
        s.setFullHeight(false, -64, 319);
        check(!s.fullHeight && s.min.getY() == 64 && s.max.getY() == 70, "fullHeight off restores original Y range");
        s.setFullHeight(false, -64, 319);
        check(s.min.getY() == 64 && s.max.getY() == 70, "setFullHeight(false) when already off is a no-op");
        s.setFullHeight(true, -64, 319);

        s.smooth = false;
        s.smoothSpeed = 6.5F;
        s.announce = false;
        CompoundTag st = s.save();
        GammaRegion sl = GammaRegion.load(st);
        check(sl != null && !sl.smooth && sl.smoothSpeed == 6.5F && sl.fullHeight && !sl.announce,
            "new fields NBT round-trip (smooth/speed/fullHeight/announce)");
        check(sl.min.getY() == -64 && sl.max.getY() == 319 && sl.baseMinY == 64 && sl.baseMaxY == 70,
            "fullHeight bounds + base Y round-trip");
        sl.setFullHeight(false, -64, 319);
        check(!sl.fullHeight && sl.min.getY() == 64 && sl.max.getY() == 70,
            "fullHeight off after reload restores base Y");

        // 旧存档兼容：只有旧字段
        CompoundTag legacy = new CompoundTag();
        legacy.putString("id", "legacy");
        legacy.putString("dim", "minecraft:overworld");
        legacy.putIntArray("min", new int[]{1, 70, 2});
        legacy.putIntArray("max", new int[]{3, 75, 4});
        legacy.putFloat("gamma", 3.0F);
        legacy.putInt("priority", 1);
        GammaRegion lr = GammaRegion.load(legacy);
        check(lr != null && lr.smooth && lr.smoothSpeed == 2.0F && !lr.fullHeight && lr.announce,
            "legacy NBT (without new keys) gets defaults: smooth on, speed 2, fullHeight off, announce on");
        check(lr.baseMinY == 70 && lr.baseMaxY == 75, "legacy NBT base Y from corners");
        check(Math.abs(lr.volume() - 3.0 * 6.0 * 3.0) < 1e-9, "volume of 3x6x3");

        // 速率存档清洗
        CompoundTag speedTag = s.save();
        speedTag.putFloat("smoothSpeed", 999.0F);
        check(GammaRegion.load(speedTag).smoothSpeed == 20.0F, "smoothSpeed clamped to max 20 on load");
        speedTag.putFloat("smoothSpeed", -5.0F);
        check(GammaRegion.load(speedTag).smoothSpeed == 0.1F, "smoothSpeed clamped to min 0.1 on load");
        speedTag.putFloat("smoothSpeed", Float.NaN);
        check(GammaRegion.load(speedTag).smoothSpeed == 2.0F, "NaN smoothSpeed falls back to 2.0 on load");

        // 配置清洗函数（不依赖配置文件加载）
        check(GammaConfig.clampSmoothSpeed(0.0D) == 0.1F && GammaConfig.clampSmoothSpeed(100.0D) == 20.0F,
            "clampSmoothSpeed bounds 0.1..20");
        check(GammaConfig.clampSmoothSpeed(Double.NaN) == 2.0F, "clampSmoothSpeed NaN -> 2.0");
        check(GammaConfig.clampSmoothSpeed(3.456D) == 3.456F, "clampSmoothSpeed keeps in-range value");

        // ===== 第二阶段新增：网络负载编解码往返 =====
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);

        GammaNetwork.GammaStatePayload gs = new GammaNetwork.GammaStatePayload(4.5F, true, true, 3.5F, "大厅 (z9)",
            1, -10, -64, -20, 30, 319, 40, 9);
        GammaNetwork.GammaStatePayload.STREAM_CODEC.encode(buf, gs);
        GammaNetwork.GammaStatePayload gs2 = GammaNetwork.GammaStatePayload.STREAM_CODEC.decode(buf);
        check(gs2.gamma() == 4.5F && gs2.active() && gs2.smooth() && gs2.smoothSpeed() == 3.5F
            && gs2.zoneName().equals("大厅 (z9)") && gs2.shape() == 1
            && gs2.minX() == -10 && gs2.minY() == -64 && gs2.minZ() == -20
            && gs2.maxX() == 30 && gs2.maxY() == 319 && gs2.maxZ() == 40 && gs2.lightLevel() == 9,
            "GammaStatePayload round-trip (gamma/active/smooth/speed/zoneName + shape/bounds/lightLevel)");
        buf.clear();
        GammaNetwork.GammaStatePayload gsOff = new GammaNetwork.GammaStatePayload(0.0F, false, false, 0.0F, "");
        GammaNetwork.GammaStatePayload.STREAM_CODEC.encode(buf, gsOff);
        GammaNetwork.GammaStatePayload gsOff2 = GammaNetwork.GammaStatePayload.STREAM_CODEC.decode(buf);
        check(gsOff2.gamma() == 0.0F && !gsOff2.active() && !gsOff2.smooth() && gsOff2.smoothSpeed() == 0.0F
            && gsOff2.zoneName().isEmpty(),
            "GammaStatePayload round-trip (inactive)");
        buf.clear();

        GammaNetwork.PromptStyle testStyle = new GammaNetwork.PromptStyle(
            "server_pack:my_font", 4, 12, -20, 0.75F, false, true, true, false, 0.1F, 4.0F, 0.8F);
        GammaNetwork.OpenZoneSettingsPayload op = new GammaNetwork.OpenZoneSettingsPayload(
            "z9", "大厅", 6.25F, false, 7.5F, true, false, false, true, true, 12,
            0.2F, 1.1F, 1.3F, 0.5F, 0.15F, true,
            1, "欢迎 %player%", testStyle,
            -64, -64, -128, 100, 319, 200);
        GammaNetwork.OpenZoneSettingsPayload.STREAM_CODEC.encode(buf, op);
        GammaNetwork.OpenZoneSettingsPayload op2 = GammaNetwork.OpenZoneSettingsPayload.STREAM_CODEC.decode(buf);
        check(op2.equals(op), "OpenZoneSettingsPayload round-trip (incl. flags + shape + enterText + style + negative coords + Chinese)");
        check(op2.displayName().equals("大厅") && op2.minY() == -64 && op2.maxY() == 319 && op2.maxZ() == 200
            && op2.shape() == 1 && op2.enterText().equals("欢迎 %player%")
            && !op2.announce() && !op2.leaveAnnounce() && op2.visibleBoost() && op2.noSpawn()
            && op2.lightLevel() == 12 && op2.style().equals(testStyle)
            && op2.colorExposure() == 0.2F && op2.colorContrast() == 1.1F && op2.colorSaturation() == 1.3F
            && op2.colorVibrance() == 0.5F && op2.colorTemp() == 0.15F && op2.aiEnhance(),
            "OpenZoneSettingsPayload fields intact (incl. color fields)");
        buf.clear();

        GammaNetwork.UpdateZoneSettingPayload up = new GammaNetwork.UpdateZoneSettingPayload("z9", "speed", 6.5D);
        GammaNetwork.UpdateZoneSettingPayload.STREAM_CODEC.encode(buf, up);
        GammaNetwork.UpdateZoneSettingPayload up2 = GammaNetwork.UpdateZoneSettingPayload.STREAM_CODEC.decode(buf);
        check(up2.equals(up) && up2.text().isEmpty(), "UpdateZoneSettingPayload round-trip (numeric, empty text)");
        buf.clear();
        GammaNetwork.UpdateZoneSettingPayload upText = new GammaNetwork.UpdateZoneSettingPayload("z9", "enter_text", 0.0D, "&a你好");
        GammaNetwork.UpdateZoneSettingPayload.STREAM_CODEC.encode(buf, upText);
        check(GammaNetwork.UpdateZoneSettingPayload.STREAM_CODEC.decode(buf).equals(upText),
            "UpdateZoneSettingPayload round-trip (text)");
        buf.clear();

        GammaNetwork.NearbyZonesPayload nz = new GammaNetwork.NearbyZonesPayload(java.util.List.of(
            new GammaNetwork.ZoneBox(-10, -64, 5, 20, 319, 30, 0),
            new GammaNetwork.ZoneBox(1, 2, 3, 4, 5, 6, 2)));
        GammaNetwork.NearbyZonesPayload.STREAM_CODEC.encode(buf, nz);
        check(GammaNetwork.NearbyZonesPayload.STREAM_CODEC.decode(buf).equals(nz),
            "NearbyZonesPayload round-trip (2 boxes, negative coords + shapes)");
        buf.clear();

        java.util.List<GammaNetwork.ZoneEntry> zl = java.util.List.of(
            new GammaNetwork.ZoneEntry("z1", "大厅 (z1)", 4.5F, 1, true, -1, -64, -1, 10, 319, 10),
            new GammaNetwork.ZoneEntry("z2", "z2", 2.0F, 2, false, 0, 60, 0, 5, 70, 5));
        GammaNetwork.ZoneListPayload zlp = new GammaNetwork.ZoneListPayload(zl);
        GammaNetwork.ZoneListPayload.STREAM_CODEC.encode(buf, zlp);
        check(GammaNetwork.ZoneListPayload.STREAM_CODEC.decode(buf).equals(zlp),
            "ZoneListPayload round-trip (entries with shape/fullHeight/gamma)");
        buf.clear();

        GammaNetwork.ZoneManageActionPayload act = new GammaNetwork.ZoneManageActionPayload("z1", "copy_here");
        GammaNetwork.ZoneManageActionPayload.STREAM_CODEC.encode(buf, act);
        check(GammaNetwork.ZoneManageActionPayload.STREAM_CODEC.decode(buf).equals(act),
            "ZoneManageActionPayload round-trip");
        buf.clear();

        GammaNetwork.ClientHelloPayload.STREAM_CODEC.encode(buf, new GammaNetwork.ClientHelloPayload());
        check(buf.readableBytes() == 0 && GammaNetwork.ClientHelloPayload.STREAM_CODEC.decode(buf) != null,
            "ClientHelloPayload unit codec (0 bytes on wire)");
        GammaNetwork.ToggleHudPayload.STREAM_CODEC.encode(buf, new GammaNetwork.ToggleHudPayload());
        check(buf.readableBytes() == 0 && GammaNetwork.ToggleHudPayload.STREAM_CODEC.decode(buf) != null,
            "ToggleHudPayload unit codec (0 bytes on wire)");

        // ===== 光影兼容：整体亮度叠加函数 =====
        check(ShaderBrightnessOverlay.liftForGamma(1.0F) == 0.0F, "liftForGamma(1.0) == 0");
        check(ShaderBrightnessOverlay.liftForGamma(0.5F) == 0.0F, "liftForGamma(0.5) == 0 (darkening handled separately)");
        check(Math.abs(ShaderBrightnessOverlay.liftForGamma(2.0F) - 0.2125F) < 1e-4F, "liftForGamma(2.0) == 0.2125");
        check(Math.abs(ShaderBrightnessOverlay.liftForGamma(4.0F) - 0.6375F) < 1e-4F, "liftForGamma(4.0) == 0.6375");
        check(ShaderBrightnessOverlay.liftForGamma(5.0F) == 0.85F && ShaderBrightnessOverlay.liftForGamma(20.0F) == 0.85F,
            "liftForGamma(>=5.0) caps at 0.85");
        check(Math.abs(ShaderBrightnessOverlay.liftForGamma(3.0F) - 0.425F) < 1e-4F, "liftForGamma(3.0) == 0.425");
        check(ShaderBrightnessOverlay.darkenFactorForGamma(1.0F) == 1.0F && ShaderBrightnessOverlay.darkenFactorForGamma(2.0F) == 1.0F,
            "darkenFactorForGamma(>=1.0) == 1.0");
        check(ShaderBrightnessOverlay.darkenFactorForGamma(0.5F) == 0.5F && ShaderBrightnessOverlay.darkenFactorForGamma(0.0F) == 0.05F,
            "darkenFactorForGamma(0.5) == 0.5, (0.0) == 0.05");
        check(!ShaderCompat.isShaderPackInUse(), "ShaderCompat.isShaderPackInUse() == false when Iris is not on classpath");

        // ===== 第三阶段新增：形状（球体/圆柱）、自定义文字/命令、复制设置 =====
        GammaRegion sphere = data.add(overworld, new BlockPos(0, 40, 0), new BlockPos(10, 50, 10), 4.0F, 0, null);
        sphere.shape = GammaRegion.Shape.SPHERE;
        check(sphere.contains(new BlockPos(5, 45, 5)), "sphere contains center block");
        check(!sphere.contains(new BlockPos(0, 40, 0)), "sphere excludes box corner block");
        check(!sphere.contains(new BlockPos(5, 51, 5)), "sphere excludes y above box");
        double expectedSphereVol = 4.0D / 3.0D * Math.PI * Math.pow(5.5D, 3);
        check(Math.abs(sphere.volume() - expectedSphereVol) < 1e-6, "sphere volume = 4/3*pi*r^3 (r=5.5)");
        check(sphere.contains(new BlockPos(0, 45, 5)) == true, "sphere includes face-tangent block center? (dist 5.0 <= 5.5)");

        GammaRegion cyl = data.add(overworld, new BlockPos(100, 60, 100), new BlockPos(110, 70, 110), 3.0F, 0, null);
        cyl.shape = GammaRegion.Shape.CYLINDER;
        check(cyl.contains(new BlockPos(105, 65, 105)), "cylinder contains center block");
        check(!cyl.contains(new BlockPos(100, 65, 100)), "cylinder excludes box corner block");
        check(cyl.contains(new BlockPos(100, 65, 105)), "cylinder includes XZ tangent block (dx=-5.0, r=5.5)");
        check(!cyl.contains(new BlockPos(105, 59, 105)) && !cyl.contains(new BlockPos(105, 71, 105)), "cylinder respects Y range");
        double expectedCylVol = Math.PI * 5.5D * 5.5D * 11.0D;
        check(Math.abs(cyl.volume() - expectedCylVol) < 1e-6, "cylinder volume = pi*r^2*h");
        cyl.shape = GammaRegion.Shape.BOX;
        check(cyl.contains(new BlockPos(100, 65, 100)), "box shape still includes corner block");

        // 形状 / 文本 / 命令 的 NBT 往返与默认值
        sphere.enterText = "&a欢迎 %player% 来到大厅";
        sphere.enterCommand = "say %player% entered";
        sphere.leaveCommand = "say bye";
        CompoundTag st3 = sphere.save();
        GammaRegion sl3 = GammaRegion.load(st3);
        check(sl3 != null && sl3.shape == GammaRegion.Shape.SPHERE && sl3.enterText.equals(sphere.enterText)
            && sl3.enterCommand.equals(sphere.enterCommand) && sl3.leaveCommand.equals(sphere.leaveCommand),
            "shape/enterText/enterCommand/leaveCommand NBT round-trip");
        CompoundTag oldTag = new CompoundTag();
        oldTag.putString("id", "old");
        oldTag.putString("dim", "minecraft:overworld");
        oldTag.putIntArray("min", new int[]{0, 60, 0});
        oldTag.putIntArray("max", new int[]{5, 70, 5});
        GammaRegion oldReg = GammaRegion.load(oldTag);
        check(oldReg != null && oldReg.shape == GammaRegion.Shape.BOX && oldReg.enterText.isEmpty()
            && oldReg.enterCommand.isEmpty() && oldReg.leaveCommand.isEmpty(),
            "legacy NBT defaults: shape BOX, empty texts/commands");
        CompoundTag longTag = sphere.save();
        longTag.putString("enterText", "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx");
        check(GammaRegion.load(longTag).enterText.length() == 64, "enterText limited to 64 chars on load");
        check(GammaRegion.Shape.byId("sphere") == GammaRegion.Shape.SPHERE && GammaRegion.Shape.byId("bogus") == GammaRegion.Shape.BOX,
            "Shape.byId resolves and falls back to BOX");
        check(GammaRegion.Shape.byOrdinal(2) == GammaRegion.Shape.CYLINDER && GammaRegion.Shape.byOrdinal(99) == GammaRegion.Shape.BOX,
            "Shape.byOrdinal resolves and falls back to BOX");

        // 颜色代码转换与文本清洗
        check(GammaManager.translateColorCodes("&a你好&b!&z&l").equals("§a你好§b!&z§l"), "translateColorCodes converts & codes only");
        check(GammaManager.sanitizeText("  &a你好§x\u0001世界  ", 64).equals("&a你好x世界"), "sanitizeText strips § and control chars, trims");

        // copySettingsTo
        GammaRegion cp = new GammaRegion("zcp", "副本", overworld, new BlockPos(0, 0, 0), new BlockPos(2, 2, 2), 1.0F, 0, 99);
        sphere.copySettingsTo(cp);
        check(cp.gamma == 4.0F && cp.priority == sphere.priority && cp.smooth == sphere.smooth
            && cp.smoothSpeed == sphere.smoothSpeed && cp.announce == sphere.announce && cp.shape == sphere.shape
            && cp.enterText.equals(sphere.enterText) && cp.enterCommand.equals(sphere.enterCommand)
            && cp.leaveCommand.equals(sphere.leaveCommand), "copySettingsTo copies all rule fields");

        // 设置界面可选形状顺序与形状标签
        check(GammaRegion.Shape.values().length == 3 && GammaRegion.Shape.values()[0] == GammaRegion.Shape.BOX
            && GammaRegion.Shape.values()[1] == GammaRegion.Shape.SPHERE && GammaRegion.Shape.values()[2] == GammaRegion.Shape.CYLINDER,
            "Shape ordinals: 0=BOX, 1=SPHERE, 2=CYLINDER (match client dropdown)");

        // ===== 第四阶段：完全相同的片区判定 =====
        GammaZoneData dupData = new GammaZoneData();
        GammaRegion base = dupData.add(overworld, new BlockPos(0, 60, 0), new BlockPos(10, 70, 10), 4.0F, 0, null);
        check(dupData.findIdentical(overworld, new BlockPos(0, 60, 0), new BlockPos(10, 70, 10)) == base,
            "findIdentical finds exact region");
        check(dupData.findIdentical(overworld, new BlockPos(10, 70, 10), new BlockPos(0, 60, 0)) == base,
            "findIdentical ignores corner order");
        check(dupData.findIdentical(overworld, new BlockPos(0, 60, 0), new BlockPos(10, 70, 11)) == null,
            "findIdentical rejects different size");
        check(dupData.findIdentical(overworld, new BlockPos(0, 61, 0), new BlockPos(10, 70, 10)) == null,
            "findIdentical rejects different Y");
        check(dupData.findIdentical(nether, new BlockPos(0, 60, 0), new BlockPos(10, 70, 10)) == null,
            "findIdentical respects dimension");
        dupData.remove(base.id);
        check(dupData.findIdentical(overworld, new BlockPos(0, 60, 0), new BlockPos(10, 70, 10)) == null,
            "findIdentical returns null after removal");

        // ===== 第五阶段：非管理员尺寸上限 & 进出提示负载 =====
        check(GammaManager.fitLimit(10, 10, 10, 16, 16, 16), "fitLimit allows size within limits");
        check(GammaManager.fitLimit(16, 16, 16, 16, 16, 16), "fitLimit allows exact limit");
        check(!GammaManager.fitLimit(17, 10, 10, 16, 16, 16), "fitLimit rejects X over limit");
        check(!GammaManager.fitLimit(10, 17, 10, 16, 16, 16), "fitLimit rejects Y over limit");
        check(!GammaManager.fitLimit(10, 10, 17, 16, 16, 16), "fitLimit rejects Z over limit");
        check(!GammaManager.fitLimit(1, 1, 1, 0, 16, 16) && !GammaManager.fitLimit(1, 1, 1, 16, 0, 16)
            && !GammaManager.fitLimit(1, 1, 1, 16, 16, 0), "fitLimit disabled when any axis limit is 0");
        GammaNetwork.ZoneHintPayload zh = new GammaNetwork.ZoneHintPayload(
            "§b[伽马片区] §r进入 §e大厅 §7(γ=4)", false, testStyle);
        buf.clear();
        GammaNetwork.ZoneHintPayload.STREAM_CODEC.encode(buf, zh);
        check(GammaNetwork.ZoneHintPayload.STREAM_CODEC.decode(buf).equals(zh), "ZoneHintPayload round-trip (style + enter)");
        GammaNetwork.ZoneHintPayload zhLeave = new GammaNetwork.ZoneHintPayload(
            "§b[伽马片区] §r离开片区，亮度已恢复", true, GammaNetwork.PromptStyle.defaults());
        buf.clear();
        GammaNetwork.ZoneHintPayload.STREAM_CODEC.encode(buf, zhLeave);
        check(GammaNetwork.ZoneHintPayload.STREAM_CODEC.decode(buf).equals(zhLeave), "ZoneHintPayload round-trip (leave + default style)");
        buf.clear();

        // ===== 第六阶段：1.0.1 新功能 =====
        // PromptStyle 默认值与清洗
        GammaNetwork.PromptStyle defStyle = GammaNetwork.PromptStyle.defaults();
        check(defStyle.font().isEmpty() && defStyle.anchor() == GammaRegion.PromptAnchor.TOP_CENTER.ordinal()
            && defStyle.offsetX() == 0 && defStyle.offsetY() == 30 && defStyle.scale() == 1.5F
            && defStyle.shadow() && !defStyle.bold() && !defStyle.italic() && defStyle.background()
            && defStyle.fadeIn() == 0.25F && defStyle.stay() == 2.5F && defStyle.fadeOut() == 0.5F,
            "PromptStyle defaults");
        GammaNetwork.PromptStyle dirty = new GammaNetwork.PromptStyle(
            "Bad Font!", 99, 9999, -9999, 99.0F, false, true, true, false, 9.0F, 0.0F, -3.0F).sanitized();
        check(dirty.font().isEmpty() && dirty.anchor() == 1 && dirty.offsetX() == 600 && dirty.offsetY() == -600
            && dirty.scale() == 4.0F && dirty.fadeIn() == 3.0F && dirty.stay() == 0.5F && dirty.fadeOut() == 0.0F,
            "PromptStyle sanitized clamps out-of-range fields");

        // 字体 ID 规范化与样式钳制
        check(GammaRegion.normalizeFontId(" Server_Pack:My_Font ").equals("server_pack:my_font"),
            "normalizeFontId lowercases and trims valid id");
        check(GammaRegion.normalizeFontId("").isEmpty() && GammaRegion.normalizeFontId(null).isEmpty(),
            "normalizeFontId empty");
        check(GammaRegion.normalizeFontId("bad id").isEmpty() && GammaRegion.normalizeFontId("nocolon").isEmpty()
            && GammaRegion.normalizeFontId("a:b:c").isEmpty() && GammaRegion.normalizeFontId(":x").isEmpty(),
            "normalizeFontId rejects malformed ids");
        check(GammaRegion.clampEnterScale(10.0F) == 4.0F && GammaRegion.clampEnterScale(0.1F) == 0.5F
            && GammaRegion.clampEnterFade(9.0F) == 3.0F && GammaRegion.clampEnterStay(0.1F) == 0.5F
            && GammaRegion.clampEnterOffset(9999) == 600 && GammaRegion.clampEnterOffset(-9999) == -600,
            "enter style clamp helpers");
        check(GammaRegion.PromptAnchor.clampOrdinal(-1) == 1 && GammaRegion.PromptAnchor.clampOrdinal(99) == 1
            && GammaRegion.PromptAnchor.byOrdinal(8).label.equals("右下"),
            "PromptAnchor clamp and labels");

        // 新字段 NBT 往返 + 旧存档默认值
        GammaRegion nr = new GammaRegion("znnew", "新片区", overworld, new BlockPos(0, 60, 0), new BlockPos(4, 70, 4), 3.0F, 0, 500);
        nr.leaveAnnounce = false;
        nr.visibleBoost = true;
        nr.noSpawn = true;
        nr.lightLevel = 11;
        nr.enterFont = "server_pack:my_font";
        nr.enterAnchor = 8;
        nr.enterOffsetX = -12;
        nr.enterOffsetY = 55;
        nr.enterScale = 2.25F;
        nr.enterShadow = false;
        nr.enterBold = true;
        nr.enterItalic = true;
        nr.enterBackground = false;
        nr.enterFadeIn = 0.4F;
        nr.enterStay = 3.5F;
        nr.enterFadeOut = 1.2F;
        GammaRegion nrLoaded = GammaRegion.load(nr.save());
        check(nrLoaded != null && !nrLoaded.leaveAnnounce && nrLoaded.visibleBoost && nrLoaded.noSpawn
            && nrLoaded.lightLevel == 11 && nrLoaded.enterFont.equals("server_pack:my_font") && nrLoaded.enterAnchor == 8
            && nrLoaded.enterOffsetX == -12 && nrLoaded.enterOffsetY == 55 && nrLoaded.enterScale == 2.25F
            && !nrLoaded.enterShadow && nrLoaded.enterBold && nrLoaded.enterItalic && !nrLoaded.enterBackground
            && nrLoaded.enterFadeIn == 0.4F && nrLoaded.enterStay == 3.5F && nrLoaded.enterFadeOut == 1.2F,
            "new GammaRegion fields NBT round-trip");
        CompoundTag stripped = nr.save();
        for (String k : new String[]{"leaveAnnounce", "visibleBoost", "noSpawn", "lightLevel", "enterFont", "enterAnchor",
            "enterOffsetX", "enterOffsetY", "enterScale", "enterShadow", "enterBold", "enterItalic",
            "enterBackground", "enterFadeIn", "enterStay", "enterFadeOut"}) {
            stripped.remove(k);
        }
        GammaRegion oldLoaded = GammaRegion.load(stripped);
        check(oldLoaded != null && oldLoaded.leaveAnnounce && !oldLoaded.visibleBoost && !oldLoaded.noSpawn
            && oldLoaded.lightLevel == 0
            && oldLoaded.enterFont.isEmpty() && oldLoaded.enterAnchor == 1 && oldLoaded.enterOffsetX == 0
            && oldLoaded.enterOffsetY == 30 && oldLoaded.enterScale == 1.5F && oldLoaded.enterShadow
            && !oldLoaded.enterBold && !oldLoaded.enterItalic && oldLoaded.enterBackground
            && oldLoaded.enterFadeIn == 0.25F && oldLoaded.enterStay == 2.5F && oldLoaded.enterFadeOut == 0.5F,
            "legacy NBT defaults for 1.0.1 fields");

        // copySettingsTo 复制新字段
        GammaRegion cpSrc = new GammaRegion("zcps", "源", overworld, new BlockPos(0, 0, 0), new BlockPos(2, 2, 2), 2.0F, 0, 1);
        cpSrc.leaveAnnounce = false;
        cpSrc.visibleBoost = true;
        cpSrc.noSpawn = true;
        cpSrc.enterFont = "abc:def";
        cpSrc.enterAnchor = 6;
        cpSrc.enterOffsetX = 5;
        cpSrc.enterOffsetY = 7;
        cpSrc.enterScale = 2.0F;
        cpSrc.enterShadow = false;
        cpSrc.enterBold = true;
        cpSrc.enterItalic = true;
        cpSrc.enterBackground = false;
        cpSrc.enterFadeIn = 1.0F;
        cpSrc.enterStay = 4.0F;
        cpSrc.enterFadeOut = 1.5F;
        GammaRegion cpDst = new GammaRegion("zcpd", "目标", overworld, new BlockPos(0, 0, 0), new BlockPos(2, 2, 2), 1.0F, 0, 2);
        cpSrc.copySettingsTo(cpDst);
        check(!cpDst.leaveAnnounce && cpDst.visibleBoost && cpDst.noSpawn && cpDst.enterFont.equals("abc:def")
            && cpDst.enterAnchor == 6 && cpDst.enterOffsetX == 5 && cpDst.enterOffsetY == 7 && cpDst.enterScale == 2.0F
            && !cpDst.enterShadow && cpDst.enterBold && cpDst.enterItalic && !cpDst.enterBackground
            && cpDst.enterFadeIn == 1.0F && cpDst.enterStay == 4.0F && cpDst.enterFadeOut == 1.5F,
            "copySettingsTo copies 1.0.1 fields");

        // 防刷怪判定：生效片区（优先级最高的未过滤片区）的 noSpawn 决定
        GammaZoneData nsData = new GammaZoneData();
        GammaRegion nsLow = nsData.add(overworld, new BlockPos(0, 60, 0), new BlockPos(20, 80, 20), 2.0F, 0, "低优先级");
        GammaRegion nsHigh = nsData.add(overworld, new BlockPos(5, 60, 5), new BlockPos(10, 80, 10), 1.0F, 5, "高优先级");
        nsLow.noSpawn = true;
        check(GammaManager.isNoSpawnAt(nsData, overworld, 2.5D, 70.5D, 2.5D, 0), "noSpawn true inside low zone only");
        check(!GammaManager.isNoSpawnAt(nsData, overworld, 7.5D, 70.5D, 7.5D, 0),
            "higher priority zone without noSpawn overrides noSpawn");
        check(GammaManager.effectiveAt(nsData, overworld, 7.5D, 70.5D, 7.5D, 0) == nsHigh,
            "effectiveAt(double) picks highest priority region");
        check(!GammaManager.isNoSpawnAt(nsData, nether, 2.5D, 70.5D, 2.5D, 0), "noSpawn respects dimension");
        nsHigh.noSpawn = true;
        check(GammaManager.isNoSpawnAt(nsData, overworld, 7.5D, 70.5D, 7.5D, 0), "noSpawn enabled on high zone blocks spawn");
        check(!GammaManager.isNoSpawnAt(nsData, overworld, 50.5D, 70.5D, 50.5D, 0), "noSpawn false outside all zones");

        // BoostZonesPayload 往返
        GammaNetwork.BoostZonesPayload bzp = new GammaNetwork.BoostZonesPayload(java.util.List.of(
            new GammaNetwork.BoostZone("z1", "大厅 (z1)", 4.5F, true, 3.0F, 2, 1, -1, -64, -1, 10, 319, 10, 7),
            new GammaNetwork.BoostZone("z2", "塔", 2.0F, false, 2.0F, 0, 2, 0, 60, 0, 5, 70, 5)));
        buf.clear();
        GammaNetwork.BoostZonesPayload.STREAM_CODEC.encode(buf, bzp);
        check(GammaNetwork.BoostZonesPayload.STREAM_CODEC.decode(buf).equals(bzp),
            "BoostZonesPayload round-trip (2 zones, negative coords + shapes + smooth)");
        buf.clear();

        // 客户端渲染回执与夜视自动兜底判定
        GammaNetwork.GammaAckPayload ack = new GammaNetwork.GammaAckPayload(true, true, false);
        buf.clear();
        GammaNetwork.GammaAckPayload.STREAM_CODEC.encode(buf, ack);
        check(GammaNetwork.GammaAckPayload.STREAM_CODEC.decode(buf).equals(ack), "GammaAckPayload round-trip");
        buf.clear();
        check(!GammaManager.fallbackDecision(false, 1.0F, false, false, false, 99), "fallbackDecision: gamma<=1 never falls back");
        check(GammaManager.fallbackDecision(false, 4.0F, false, false, false, 0), "fallbackDecision: unmodded bright zone falls back");
        check(!GammaManager.fallbackDecision(true, 4.0F, true, true, false, 99), "fallbackDecision: modded with fresh visual ack -> no fallback");
        check(!GammaManager.fallbackDecision(true, 4.0F, true, false, false, 5), "fallbackDecision: fresh ack transiently not visual within grace -> no fallback");
        check(GammaManager.fallbackDecision(true, 4.0F, true, false, false, 11), "fallbackDecision: fresh ack says not visually applied past grace -> fallback");
        check(!GammaManager.fallbackDecision(true, 4.0F, true, false, true, 99), "fallbackDecision: modded disabled mod -> no fallback");
        check(!GammaManager.fallbackDecision(true, 4.0F, false, false, false, 30), "fallbackDecision: modded no ack within grace -> no fallback yet");
        check(GammaManager.fallbackDecision(true, 4.0F, false, false, false, 31), "fallbackDecision: modded no ack past grace -> fallback");

        System.out.println();
        // ===== P2 色彩片区：默认值、范围限制与 NBT 往返 =====
        GammaRegion colorRegion = new GammaRegion("zc", "色彩测试", net.minecraft.resources.ResourceLocation.parse("minecraft:overworld"),
            new BlockPos(0, 60, 0), new BlockPos(9, 70, 9), 4.0F, 0, 1L);
        check(colorRegion.colorExposure == 0.0F && colorRegion.colorContrast == 1.0F
            && colorRegion.colorSaturation == 1.0F && colorRegion.colorVibrance == 0.0F
            && colorRegion.colorTemp == 0.0F && !colorRegion.aiEnhance, "color fields default neutral");
        colorRegion.colorExposure = GammaRegion.clampColorExposure(5.0F);
        colorRegion.colorContrast = GammaRegion.clampColorContrast(0.1F);
        colorRegion.colorSaturation = GammaRegion.clampColorSaturation(9.0F);
        colorRegion.colorVibrance = GammaRegion.clampColorVibrance(-2.0F);
        colorRegion.colorTemp = GammaRegion.clampColorTemp(-9.0F);
        colorRegion.aiEnhance = true;
        check(colorRegion.colorExposure == 1.0F && colorRegion.colorContrast == 0.5F
            && colorRegion.colorSaturation == 2.0F && colorRegion.colorVibrance == 0.0F
            && colorRegion.colorTemp == -1.0F, "color field clamps");
        GammaRegion colorLoaded = GammaRegion.load(colorRegion.save());
        check(colorLoaded != null && colorLoaded.colorExposure == 1.0F && colorLoaded.colorContrast == 0.5F
            && colorLoaded.colorSaturation == 2.0F && colorLoaded.colorVibrance == 0.0F
            && colorLoaded.colorTemp == -1.0F && colorLoaded.aiEnhance, "color fields NBT round-trip");
        CompoundTag legacyColor = colorRegion.save();
        legacyColor.remove("colorExposure");
        legacyColor.remove("colorContrast");
        legacyColor.remove("colorSaturation");
        legacyColor.remove("colorVibrance");
        legacyColor.remove("colorTemp");
        legacyColor.remove("aiEnhance");
        GammaRegion colorLegacy = GammaRegion.load(legacyColor);
        check(colorLegacy != null && colorLegacy.colorExposure == 0.0F && colorLegacy.colorContrast == 1.0F
            && colorLegacy.colorSaturation == 1.0F && colorLegacy.colorVibrance == 0.0F
            && colorLegacy.colorTemp == 0.0F && !colorLegacy.aiEnhance, "legacy NBT color defaults neutral");
        GammaRegion colorCopy = new GammaRegion("zcc", "复制", net.minecraft.resources.ResourceLocation.parse("minecraft:overworld"),
            new BlockPos(0, 60, 0), new BlockPos(4, 64, 4), 2.0F, 0, 2L);
        colorRegion.copySettingsTo(colorCopy);
        check(colorCopy.colorExposure == 1.0F && colorCopy.colorContrast == 0.5F
            && colorCopy.colorSaturation == 2.0F && colorCopy.colorTemp == -1.0F && colorCopy.aiEnhance,
            "copySettingsTo copies color fields");

        System.out.println("ALL PASSED: " + passed + " checks");
    }
}
