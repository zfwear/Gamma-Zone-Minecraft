package com.gammazone.client.mixin;

import com.gammazone.client.ClientVirtualLight;

import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 只在客户端的光照引擎上包装方块光照层：网格构建和光照查询读取方块光照时，
 * 叠加 {@link ClientVirtualLight} 计算出的虚拟补光等级（不改服务器数据、不改光影包）。
 */
@Mixin(LevelLightEngine.class)
public abstract class LevelLightEngineMixin {
    @Unique
    private boolean gammazone$clientEngine;
    @Unique
    private LayerLightEventListener gammazone$originalBlockListener;
    @Unique
    private LayerLightEventListener gammazone$wrappedBlockListener;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void gammazone$init(LightChunkGetter chunkGetter, boolean hasSkyLight, boolean hasBlockLight, CallbackInfo ci) {
        this.gammazone$clientEngine = chunkGetter instanceof ClientChunkCache;
    }

    @Inject(method = "getLayerListener", at = @At("RETURN"), cancellable = true)
    private void gammazone$wrapLayerListener(LightLayer layer, CallbackInfoReturnable<LayerLightEventListener> cir) {
        if (!this.gammazone$clientEngine || layer != LightLayer.BLOCK) {
            return;
        }
        LayerLightEventListener original = cir.getReturnValue();
        if (original == null) {
            return;
        }
        if (original != this.gammazone$originalBlockListener) {
            this.gammazone$originalBlockListener = original;
            this.gammazone$wrappedBlockListener = new VirtualBlockLightListener(original);
        }
        cir.setReturnValue(this.gammazone$wrappedBlockListener);
    }

    private static final class VirtualBlockLightListener implements LayerLightEventListener {
        private final LayerLightEventListener delegate;

        VirtualBlockLightListener(LayerLightEventListener delegate) {
            this.delegate = delegate;
        }

        @Override
        public DataLayer getDataLayerData(SectionPos pos) {
            DataLayer base = this.delegate.getDataLayerData(pos);
            if (!ClientVirtualLight.hasZones()) {
                return base;
            }
            if (!ClientVirtualLight.sectionNeedsOverride(pos.x(), pos.y(), pos.z())) {
                return base;
            }
            DataLayer copy = base != null ? base.copy() : new DataLayer(new byte[DataLayer.SIZE]);
            int minX = pos.minBlockX();
            int minY = pos.minBlockY();
            int minZ = pos.minBlockZ();
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int orig = copy.get(x, y, z);
                        int val = ClientVirtualLight.overrideBlockLight(minX + x, minY + y, minZ + z, orig);
                        if (val != orig) {
                            copy.set(x, y, z, val);
                        }
                    }
                }
            }
            return copy;
        }

        @Override
        public int getLightValue(BlockPos pos) {
            int orig = this.delegate.getLightValue(pos);
            if (!ClientVirtualLight.hasZones()) {
                return orig;
            }
            return ClientVirtualLight.overrideBlockLight(pos.getX(), pos.getY(), pos.getZ(), orig);
        }

        @Override
        public void checkBlock(BlockPos pos) {
            this.delegate.checkBlock(pos);
        }

        @Override
        public boolean hasLightWork() {
            return this.delegate.hasLightWork();
        }

        @Override
        public int runLightUpdates() {
            return this.delegate.runLightUpdates();
        }

        @Override
        public void updateSectionStatus(SectionPos pos, boolean isLightOn) {
            this.delegate.updateSectionStatus(pos, isLightOn);
        }

        @Override
        public void setLightEnabled(ChunkPos pos, boolean enable) {
            this.delegate.setLightEnabled(pos, enable);
        }

        @Override
        public void propagateLightSources(ChunkPos pos) {
            this.delegate.propagateLightSources(pos);
        }
    }
}
