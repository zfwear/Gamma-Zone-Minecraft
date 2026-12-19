package com.gammazone.client.mixin;

import com.gammazone.client.ClientGammaState;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 1.21.1 中 gamma 只在 LightTexture.updateLightTexture 里通过 options.gamma().get() 参与光照贴图计算。
 * 这里把该调用改写为：处于伽马片区内时返回覆盖用的 OptionInstance，否则原样返回玩家设置。
 */
@Mixin(LightTexture.class)
public abstract class LightTextureMixin {
    @Redirect(
        method = "updateLightTexture",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/Options;gamma()Lnet/minecraft/client/OptionInstance;"
        )
    )
    private OptionInstance<Double> gammazone$overrideGamma(Options options) {
        if (ClientGammaState.isActive()) {
            return ClientGammaState.overrideOption();
        }
        return options.gamma();
    }
}
