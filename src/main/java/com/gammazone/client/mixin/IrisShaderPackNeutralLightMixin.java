package com.gammazone.client.mixin;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端光影包兼容：虚拟补光抬高的是方块光层，而光影包通常把方块光着色为暖色，
 * 会造成受方块光区域偏暖、天空光区域偏冷，转动视角时暖冷跳变。
 *
 * <p>这里在 Iris 加载光影包时，只对已知提供方块光颜色选项的光影包在内存里写入中性白光参数
 * （不改光影包文件，也不改用户保存的设置文件）：</p>
 * <ul>
 *   <li>MakeUp：{@code BLOCKLIGHT_TEMP=4}（白光）；</li>
 *   <li>Photon / Clrwl：{@code BLOCKLIGHT_R/G/B} 设为相同值（中性白）。</li>
 * </ul>
 * <p>其他光影包不匹配时不做任何处理；Iris 版本结构变化导致注入失败时也只跳过（mixins 配置为非致命）。</p>
 */
@Mixin(targets = "net.irisshaders.iris.shaderpack.ShaderPack")
public abstract class IrisShaderPackNeutralLightMixin {
    @Inject(method = "<init>(Ljava/nio/file/Path;Ljava/util/Map;Lcom/google/common/collect/ImmutableList;Z)V",
            at = @At("HEAD"), remap = false)
    private static void gammazone$neutralizeBlocklight(Path path, Map<String, String> options,
                                                com.google.common.collect.ImmutableList profileIncludes,
                                                boolean isDevelopment, CallbackInfo ci) {
        try {
            if (path == null || options == null) {
                return;
            }
            if (packHas(path, "BLOCKLIGHT_TEMP")) {
                options.put("BLOCKLIGHT_TEMP", "4");
            }
            if (packHas(path, "BLOCKLIGHT_R") && packHas(path, "BLOCKLIGHT_G") && packHas(path, "BLOCKLIGHT_B")) {
                options.put("BLOCKLIGHT_R", "0.80");
                options.put("BLOCKLIGHT_G", "0.80");
                options.put("BLOCKLIGHT_B", "0.80");
            }
        } catch (Throwable ignored) {
            // 影响不到本机时保持光影包原样，不影响启动
        }
    }

    private static boolean packHas(Path path, String needle) {
        String[] rels = {"shaders/lib/config.glsl", "shaders/settings.glsl", "shaders/shaders.properties"};
        try {
            if (Files.isDirectory(path)) {
                for (String rel : rels) {
                    Path f = path.resolve(rel);
                    if (Files.isRegularFile(f) && Files.readString(f, StandardCharsets.UTF_8).contains(needle)) {
                        return true;
                    }
                }
            } else if (Files.isRegularFile(path)) {
                try (ZipFile zf = new ZipFile(path.toFile())) {
                    for (String rel : rels) {
                        ZipEntry en = zf.getEntry(rel);
                        if (en != null) {
                            try (InputStream in = zf.getInputStream(en)) {
                                if (new String(in.readAllBytes(), StandardCharsets.UTF_8).contains(needle)) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // 读取失败视为不匹配
        }
        return false;
    }
}
