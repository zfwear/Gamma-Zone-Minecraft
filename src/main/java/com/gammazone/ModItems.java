package com.gammazone;

import com.gammazone.item.GammaTunerItem;
import com.gammazone.item.ZoneCoreItem;
import com.gammazone.item.ZoneEraserItem;
import com.gammazone.item.ZoneManagerItem;
import com.gammazone.item.ZoneProbeItem;
import com.gammazone.item.ZoneRulerItem;

import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 伽马片区道具注册。
 */
public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(GammaZoneMod.MODID);

    public static final DeferredItem<ZoneRulerItem> ZONE_RULER = ITEMS.register("zone_ruler",
        () -> new ZoneRulerItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ZoneCoreItem> GAMMA_CORE = ITEMS.register("gamma_core",
        () -> new ZoneCoreItem(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<GammaTunerItem> GAMMA_TUNER = ITEMS.register("gamma_tuner",
        () -> new GammaTunerItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ZoneEraserItem> ZONE_ERASER = ITEMS.register("zone_eraser",
        () -> new ZoneEraserItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ZoneProbeItem> ZONE_PROBE = ITEMS.register("zone_probe",
        () -> new ZoneProbeItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ZoneManagerItem> ZONE_MANAGER = ITEMS.register("zone_manager",
        () -> new ZoneManagerItem(new Item.Properties().stacksTo(1)));

    private ModItems() {
    }
}
