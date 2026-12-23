package com.gammazone.client.mixin;

import com.gammazone.client.ClientGammaState;
import com.gammazone.client.ShaderCompat;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 1.21.1 中 gamma 只在 LightTexture.updateLightTexture 里通过 options.gamma().get() 参与光照贴图计算。
 * 这里把该调用改写为：处于伽马片区内且没有开启光影包时返回覆盖用的 OptionInstance，否则原样返回玩家设置。
 * 开启光影包时不改写光照贴图（光影不使用它，交给 GUI 底层叠层处理，避免和重光影包冲突）。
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
        if (ClientGammaState.isActive() && !ShaderCompat.isShaderPackInUse()) {
            // 没有开光影时，光照贴图就是实际画面亮度的来源，这里标志着覆盖真的生效了
            ClientGammaState.markVisualApplied();
            return ClientGammaState.overrideOption();
        }
        return options.gamma();
    }
}
