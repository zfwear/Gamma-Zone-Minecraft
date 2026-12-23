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
 * 只有需要压暗的片区（伽马 &lt; 1）或个人伽马固定、且没有开启光影时才覆盖；伽马 &gt; 1 的片区提亮改由
 * 客户端虚拟补光（抬高方块光照等级）实现，让光照贴图和光影包自然计算。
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
        if (ClientGammaState.usesGammaOverride() && !ShaderCompat.isShaderPackInUse()) {
            ClientGammaState.markVisualApplied();
            return ClientGammaState.overrideOption();
        }
        return options.gamma();
    }
}
