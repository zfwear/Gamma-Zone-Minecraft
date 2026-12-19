package com.gammazone;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/**
 * 世界级片区存储（存档 data/gammazone_regions.dat），对全部维度生效。
 */
public final class GammaZoneData extends SavedData {
    private static final String DATA_NAME = "gammazone_regions";

    private static final SavedData.Factory<GammaZoneData> FACTORY = new SavedData.Factory<>(
        GammaZoneData::new, GammaZoneData::load, DataFixTypes.SAVED_DATA_MAP_DATA);

    /**
     * 重叠时的生效顺序：优先级高者胜 → 伽马大者胜 → 体积小者（更具体）胜 → 先创建者胜。
     */
    public static final Comparator<GammaRegion> EFFECTIVE_ORDER = (a, b) -> {
        int c = Integer.compare(b.priority, a.priority);
        if (c != 0) {
            return c;
        }
        c = Float.compare(b.gamma, a.gamma);
        if (c != 0) {
            return c;
        }
        c = Double.compare(a.volume(), b.volume());
        if (c != 0) {
            return c;
        }
        return Long.compare(a.order, b.order);
    };

    private final Map<String, GammaRegion> regions = new LinkedHashMap<>();
    private int nextId = 1;
    private long nextOrder = 0L;

    public static GammaZoneData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static GammaZoneData load(CompoundTag tag, HolderLookup.Provider provider) {
        GammaZoneData data = new GammaZoneData();
        ListTag list = tag.getList("regions", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            GammaRegion r = GammaRegion.load(list.getCompound(i));
            if (r != null && !data.regions.containsKey(r.id)) {
                data.regions.put(r.id, r);
                data.nextOrder = Math.max(data.nextOrder, r.order + 1L);
            }
        }
        data.nextId = Math.max(1, tag.getInt("nextId"));
        for (String id : data.regions.keySet()) {
            if (id.startsWith("z")) {
                try {
                    int n = Integer.parseInt(id.substring(1));
                    if (n >= data.nextId) {
                        data.nextId = n + 1;
                    }
                } catch (NumberFormatException ignored) {
                    // 非自动编号，忽略
                }
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        ListTag list = new ListTag();
        for (GammaRegion r : regions.values()) {
            list.add(r.save());
        }
        tag.put("regions", list);
        tag.putInt("nextId", nextId);
        return tag;
    }

    public Collection<GammaRegion> all() {
        return regions.values();
    }

    public int size() {
        return regions.size();
    }

    public GammaRegion get(String id) {
        return id == null ? null : regions.get(id.toLowerCase(Locale.ROOT));
    }

    public List<GammaRegion> inDimension(ResourceLocation dim) {
        List<GammaRegion> out = new ArrayList<>();
        for (GammaRegion r : regions.values()) {
            if (r.dimension.equals(dim)) {
                out.add(r);
            }
        }
        return out;
    }

    /** 返回包含该方块坐标的全部片区，已按生效优先级排序（第 0 个即实际生效者）。 */
    public List<GammaRegion> containing(ResourceLocation dim, BlockPos pos) {
        List<GammaRegion> out = new ArrayList<>();
        for (GammaRegion r : regions.values()) {
            if (r.dimension.equals(dim) && r.contains(pos)) {
                out.add(r);
            }
        }
        out.sort(EFFECTIVE_ORDER);
        return out;
    }

    public GammaRegion findEffective(ResourceLocation dim, BlockPos pos) {
        GammaRegion best = null;
        for (GammaRegion r : regions.values()) {
            if (r.dimension.equals(dim) && r.contains(pos)) {
                if (best == null || EFFECTIVE_ORDER.compare(r, best) < 0) {
                    best = r;
                }
            }
        }
        return best;
    }

    public GammaRegion nearest(ResourceLocation dim, Vec3 pos, double maxDistance) {
        List<GammaRegion> list = nearestList(dim, pos, maxDistance, 1);
        return list.isEmpty() ? null : list.get(0);
    }

    public List<GammaRegion> nearestList(ResourceLocation dim, Vec3 pos, double maxDistance, int limit) {
        List<GammaRegion> candidates = new ArrayList<>();
        for (GammaRegion r : regions.values()) {
            if (r.dimension.equals(dim) && r.distanceTo(pos) <= maxDistance) {
                candidates.add(r);
            }
        }
        candidates.sort(Comparator.comparingDouble(r -> r.distanceTo(pos)));
        if (candidates.size() > limit) {
            return new ArrayList<>(candidates.subList(0, limit));
        }
        return candidates;
    }

    /** 查找与给定起止坐标完全相同的片区（同维度、同 min/max，角点顺序无关）；不存在返回 null。 */
    public GammaRegion findIdentical(ResourceLocation dim, BlockPos a, BlockPos b) {
        BlockPos lo = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        BlockPos hi = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        for (GammaRegion r : regions.values()) {
            if (r.dimension.equals(dim) && r.min.equals(lo) && r.max.equals(hi)) {
                return r;
            }
        }
        return null;
    }

    public GammaRegion add(ResourceLocation dim, BlockPos a, BlockPos b, float gamma, int priority, String label) {
        String id = "z" + nextId++;
        String name = (label == null || label.isBlank()) ? id : label.trim();
        GammaRegion region = new GammaRegion(id, name, dim, a, b, gamma, priority, nextOrder++);
        regions.put(id, region);
        setDirty();
        return region;
    }

    public boolean remove(String id) {
        if (id == null) {
            return false;
        }
        boolean removed = regions.remove(id.toLowerCase(Locale.ROOT)) != null;
        if (removed) {
            setDirty();
        }
        return removed;
    }

    public int clearAll() {
        int count = regions.size();
        if (count > 0) {
            regions.clear();
            setDirty();
        }
        return count;
    }
}
