package com.gammazone.client;

import java.lang.reflect.Method;

/**
 * 光影模组（Iris）兼容探测。
 *
 * <p>通过反射调用 Iris 的公开 API（net.irisshaders.iris.api.v0.IrisApi#isShaderPackInUse），
 * 不产生编译期依赖：未安装 Iris 或 API 不可用时一律视为未启用光影。</p>
 */
public final class ShaderCompat {
    private static boolean initialized;
    private static Object irisApi;
    private static Method isShaderPackInUse;

    private ShaderCompat() {
    }

    public static boolean isShaderPackInUse() {
        if (!initialized) {
            initialized = true;
            try {
                Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = apiClass.getMethod("getInstance").invoke(null);
                isShaderPackInUse = apiClass.getMethod("isShaderPackInUse");
            } catch (Throwable ignored) {
                irisApi = null;
                isShaderPackInUse = null;
            }
        }
        if (irisApi == null || isShaderPackInUse == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(isShaderPackInUse.invoke(irisApi));
        } catch (Throwable ignored) {
            return false;
        }
    }
}
