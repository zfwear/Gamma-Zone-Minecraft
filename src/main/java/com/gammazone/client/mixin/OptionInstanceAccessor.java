package com.gammazone.client.mixin;

import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 允许伽马覆盖用的 OptionInstance 直接写入 value。
 *
 * <p>原因：OptionInstance.set() 会经由 UnitDouble.validateValue 把值夹回 [0, 1]，
 * 而片区伽马需要 0~20 的更大范围；这里直接改内部字段，绕开滑块值域校验。</p>
 */
@Mixin(OptionInstance.class)
public interface OptionInstanceAccessor {
    @Accessor("value")
    void setValue(Object value);
}
