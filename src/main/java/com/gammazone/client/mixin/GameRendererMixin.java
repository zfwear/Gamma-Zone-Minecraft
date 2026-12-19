package com.gammazone.client.mixin;

import com.gammazone.client.ClientGammaState;
import com.gammazone.client.ShaderBrightnessOverlay;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 光影模式下的伽马片区亮度入口。
 *
 * <p>注入点：{@code GameRenderer.render(DeltaTracker, boolean)} 中唯一的
 * {@code RenderTarget.bindWrite(Z)V} 调用之后（此时世界画面——包括 Iris 光影管线的最终合成结果——
 * 已经在主帧缓冲里，GUI 尚未绘制）。只有启用了光影包且伽马覆盖生效时才会实际绘制全屏提亮/压暗层。</p>
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(
        method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;bindWrite(Z)V",
            shift = At.Shift.AFTER
        )
    )
    private void gammazone$brightenWorldWithShaders(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        if (ClientGammaState.isActive()) {
            ShaderBrightnessOverlay.postProcessWorld();
        }
    }
}
