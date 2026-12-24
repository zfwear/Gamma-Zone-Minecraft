package com.gammazone.client;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import com.gammazone.GammaClientConfig;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * 光影模组（Iris）兼容探测。
 *
 * <p>通过反射调用 Iris 的公开 API（net.irisshaders.iris.api.v0.IrisApi#isShaderPackInUse），
 * 不产生编译期依赖。查询结果由客户端每 0.5 秒刷新一次并缓存，渲染热路径（每帧的光照贴图重定向、
 * 光影叠层入口）只读一个布尔缓存，避免不开光影时每帧做反射调用。</p>
 *
 * <p>路径追踪兼容保护：读取 config/iris.properties 里的当前光影包文件名，若命中
 * pathTracingKeywords（PTGI、path tracing、ray tracing 等）则判定为路径追踪包；
 * 开启 pathTracingSafeMode 时会跳过本机全部画面效果，避免与路径追踪管线冲突导致游戏崩溃。</p>
 */
public final class ShaderCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean classChecked;
    private static Class<?> apiClass;
    private static Object irisApi;
    private static Method isShaderPackInUseMethod;
    /** 缓存的“当前是否启用了光影包”。 */
    private static volatile boolean shaderPackInUse = false;
    private static volatile boolean resolved = false;
    /** 当前光影包文件名（来自 config/iris.properties 的 shaderPack）。 */
    private static volatile String currentPackName = "";
    private static volatile boolean pathTracingActive = false;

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

    /** 由客户端定时调用（每 0.5 秒）：刷新并缓存 Iris 光影包启用状态与路径追踪保护状态。 */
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
        try {
            String pack = readCurrentPackName();
            currentPackName = pack;
            boolean pt = inUse && isPathTracingName(pack);
            if (pt != pathTracingActive) {
                if (pt) {
                    LOGGER.info("[gammazone] 检测到路径追踪光影包『{}』，已启用路径追踪兼容保护：本机画面效果停用（不会崩溃）", pack);
                } else {
                    LOGGER.info("[gammazone] 当前光影包不是路径追踪类型，本机画面效果恢复可用");
                }
            }
            pathTracingActive = pt;
        } catch (Throwable ignored) {
            // 读取配置失败时保持上一次判定，不影响游戏
        }
    }

    /** 从 config/iris.properties 读取当前光影包文件名。 */
    private static String readCurrentPackName() {
        try {
            Path file = FMLPaths.CONFIGDIR.get().resolve("iris.properties");
            if (!Files.isRegularFile(file)) {
                return "";
            }
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.startsWith("shaderPack=")) {
                    return trimmed.substring("shaderPack=".length()).trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static boolean isPathTracingName(String packName) {
        if (packName == null || packName.isEmpty()) {
            return false;
        }
        String name = packName.toLowerCase(Locale.ROOT);
        try {
            String raw = GammaClientConfig.PATH_TRACING_KEYWORDS.get();
            if (raw != null && !raw.isBlank()) {
                for (String part : raw.split(",")) {
                    String kw = part.trim().toLowerCase(Locale.ROOT);
                    if (!kw.isEmpty() && name.contains(kw)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 配置未加载时使用默认关键词
            for (String kw : new String[]{"ptgi", "path", "raytrac", "ray trace", "rtx", "continuumrt", "sspt", "nostalgia"}) {
                if (name.contains(kw)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 渲染热路径用：返回缓存值，不进行反射调用。首次使用前会初始化一次。 */
    public static boolean isShaderPackInUse() {
        if (!resolved) {
            refresh();
        }
        return shaderPackInUse;
    }

    /** 是否检测到路径追踪光影包（不论保护开关是否开启）。 */
    public static boolean isPathTracingActive() {
        if (!resolved) {
            refresh();
        }
        return pathTracingActive;
    }

    /** 是否因路径追踪兼容保护而需要停用本机画面效果。 */
    public static boolean isPathTracingSafeSkip() {
        if (!resolved) {
            refresh();
        }
        if (!pathTracingActive) {
            return false;
        }
        try {
            return GammaClientConfig.PATH_TRACING_SAFE_MODE.get();
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static String getCurrentPackName() {
        return currentPackName;
    }
}
