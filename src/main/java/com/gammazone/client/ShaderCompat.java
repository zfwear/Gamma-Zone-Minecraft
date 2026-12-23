package com.gammazone.client;

import java.lang.reflect.Method;

/**
 * 光影模组（Iris）兼容探测。
 *
 * <p>通过反射调用 Iris 的公开 API（net.irisshaders.iris.api.v0.IrisApi#isShaderPackInUse），
 * 不产生编译期依赖。查询结果由客户端每 0.5 秒刷新一次并缓存，渲染热路径（每帧的光照贴图重定向、
 * 光影叠层入口）只读一个布尔缓存，避免不开光影时每帧做反射调用。</p>
 */
public final class ShaderCompat {
    private static boolean classChecked;
    private static Class<?> apiClass;
    private static Object irisApi;
    private static Method isShaderPackInUseMethod;
    /** 缓存的“当前是否启用了光影包”。 */
    private static volatile boolean shaderPackInUse = false;
    private static volatile boolean resolved = false;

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
            // Iris 还没初始化完成：保留下次刷新再试
        }
    }

    /** 由客户端定时调用（每 0.5 秒）：刷新并缓存 Iris 光影包启用状态。 */
    public static void refresh() {
        if (!classChecked || (apiClass != null && (irisApi == null || isShaderPackInUseMethod == null))) {
            resolveApi();
        }
        boolean inUse = false;
        if (irisApi != null && isShaderPackInUseMethod != null) {
            try {
                inUse = Boolean.TRUE.equals(isShaderPackInUseMethod.invoke(irisApi));
            } catch (Throwable ignored) {
                inUse = false;
            }
        }
        shaderPackInUse = inUse;
        resolved = true;
    }

    /** 渲染热路径用：返回缓存值，不进行反射调用。首次使用前会初始化一次。 */
    public static boolean isShaderPackInUse() {
        if (!resolved) {
            refresh();
        }
        return shaderPackInUse;
    }
}
