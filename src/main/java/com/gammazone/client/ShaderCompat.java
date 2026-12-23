package com.gammazone.client;

import java.lang.reflect.Method;

/**
 * 光影模组（Iris）兼容探测。
 *
 * <p>通过反射调用 Iris 的公开 API（net.irisshaders.iris.api.v0.IrisApi#isShaderPackInUse），
 * 不产生编译期依赖：未安装 Iris 时只做一次类探测并永久返回 false；
 * 如果 Iris 类已存在但实例尚未初始化完成，会按需重试获取实例，避免过早缓存失败导致光影叠层永远不生效。</p>
 */
public final class ShaderCompat {
    private static boolean classChecked;
    private static Class<?> apiClass;
    private static Object irisApi;
    private static Method isShaderPackInUseMethod;

    private ShaderCompat() {
    }

    private static void resolveApi() {
        if (!classChecked) {
            classChecked = true;
            try {
                apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            } catch (Throwable ignored) {
                apiClass = null;
            }
        }
        if (apiClass == null) {
            return;
        }
        try {
            Object instance = apiClass.getMethod("getInstance").invoke(null);
            if (instance != null) {
                irisApi = instance;
                isShaderPackInUseMethod = apiClass.getMethod("isShaderPackInUse");
            }
        } catch (Throwable ignored) {
            // Iris 还没初始化完成：保留下次调用再试
        }
    }

    public static boolean isShaderPackInUse() {
        if (irisApi == null || isShaderPackInUseMethod == null) {
            resolveApi();
        }
        if (irisApi == null || isShaderPackInUseMethod == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(isShaderPackInUseMethod.invoke(irisApi));
        } catch (Throwable ignored) {
            return false;
        }
    }
}
