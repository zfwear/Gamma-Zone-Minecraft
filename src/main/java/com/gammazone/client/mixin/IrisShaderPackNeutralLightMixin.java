package com.gammazone.client.mixin;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端光影包兼容：虚拟补光抬高的是方块光层，而光影包通常把方块光着色为暖色，
 * 会造成受方块光区域偏暖、天空光区域偏冷，转动视角时暖冷跳变。
 *
 * <p>这里在 Iris 加载光影包时，只对已知提供方块光颜色选项的光影包在内存里写入中性白光参数
 * （不改光影包 zip 文件内容）：</p>
 * <ul>
 *   <li>MakeUp：{@code BLOCKLIGHT_TEMP=4}（白光）；</li>
 *   <li>Photon / Clrwl：{@code BLOCKLIGHT_R/G/B} 设为相同值（中性白）。</li>
 * </ul>
 * <p>其他光影包不匹配时不做任何处理；Iris 版本结构变化导致注入失败时也只跳过（mixins 配置为非致命）。</p>
 *
 * <p>注意：Iris 1.8.x 传给 {@code ShaderPack} 的 Path 是光影包里的 {@code shaders} 目录
 * （zip 包为 zipfs 根目录下的 shaders 目录），所以选项文件要用相对 shaders 目录的路径查找；
 * 同时保留带 {@code shaders/} 前缀与直接 zip 文件路径的兼容分支，避免 Iris 改版后失效。</p>
 */
@Mixin(targets = "net.irisshaders.iris.shaderpack.ShaderPack")
public abstract class IrisShaderPackNeutralLightMixin {
    private static final Logger GAMMAZONE_LOGGER = LoggerFactory.getLogger("gammazone");

    @Inject(method = "<init>(Ljava/nio/file/Path;Ljava/util/Map;Lcom/google/common/collect/ImmutableList;Z)V",
            at = @At("HEAD"), remap = false)
    private static void gammazone$neutralizeBlocklight(Path path, Map<String, String> options,
                                                com.google.common.collect.ImmutableList profileIncludes,
                                                boolean isDevelopment, CallbackInfo ci) {
        try {
            if (path == null || options == null) {
                return;
            }
            StringBuilder changed = new StringBuilder();
            if (packHas(path, "BLOCKLIGHT_TEMP")) {
                options.put("BLOCKLIGHT_TEMP", "4");
                changed.append("BLOCKLIGHT_TEMP=4");
            }
            if (packHas(path, "BLOCKLIGHT_R") && packHas(path, "BLOCKLIGHT_G") && packHas(path, "BLOCKLIGHT_B")) {
                options.put("BLOCKLIGHT_R", "0.80");
                options.put("BLOCKLIGHT_G", "0.80");
                options.put("BLOCKLIGHT_B", "0.80");
                if (changed.length() > 0) {
                    changed.append(", ");
                }
                changed.append("BLOCKLIGHT_R/G/B=0.80");
            }
            if (changed.length() > 0) {
                GAMMAZONE_LOGGER.info("[gammazone] 光影包方块光已中性化（仅内存选项，不改光影包文件）: {}", changed);
            } else {
                GAMMAZONE_LOGGER.info("[gammazone] 未匹配到已知方块光色温选项，保持光影包原样: {}", path);
            }
        } catch (Throwable t) {
            // 影响不到本机时保持光影包原样，不影响启动
            GAMMAZONE_LOGGER.warn("[gammazone] 光影包方块光中性化处理失败，已忽略（不会崩溃）", t);
        }
    }

    /** 候选配置路径：优先按 shaders 目录相对路径，其次带 shaders/ 前缀，最后兼容直接传 zip 根路径的情况。 */
    private static final String[] CANDIDATE_FILES = {
        "lib/config.glsl",
        "settings.glsl",
        "shaders.properties",
        "shaders/lib/config.glsl",
        "shaders/settings.glsl",
        "shaders/shaders.properties"
    };

    private static boolean packHas(Path path, String needle) {
        try {
            if (Files.isDirectory(path)) {
                for (String rel : CANDIDATE_FILES) {
                    if (fileContains(path.resolve(rel), needle)) {
                        return true;
                    }
                }
            } else if (Files.isRegularFile(path)) {
                try (ZipFile zf = new ZipFile(path.toFile())) {
                    for (String rel : CANDIDATE_FILES) {
                        ZipEntry en = zf.getEntry(rel);
                        if (en != null && entryContains(zf, en, needle)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 读取失败视为不匹配
        }
        return false;
    }

    private static boolean fileContains(Path file, String needle) {
        try {
            if (!Files.isRegularFile(file)) {
                return false;
            }
            if (Files.size(file) > 4L * 1024L * 1024L) {
                return false;
            }
            return Files.readString(file, StandardCharsets.UTF_8).contains(needle);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean entryContains(ZipFile zf, ZipEntry en, String needle) {
        try {
            if (en.getSize() > 4L * 1024L * 1024L) {
                return false;
            }
            try (InputStream in = zf.getInputStream(en)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8).contains(needle);
            }
        } catch (Throwable ignored) {
            return false;
        }
    }
}
