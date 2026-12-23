package com.gammazone.client;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaNetwork.PromptStyle;
import com.gammazone.GammaNetwork.ZoneHintPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

/**
 * 进入/离开片区提示（客户端自定义提示层）。
 *
 * <p>由服务端随提示下发该片区的样式：字体 ID、屏幕九宫格位置与偏移、大小缩放、
 * 阴影/粗体/斜体/背景条、淡入/停留/淡出时长；文本支持 &amp; 颜色代码（服务端已转换为 §）与 %player%。
 * 未装模组的客户端仍由服务端发送原版动作栏消息。</p>
 */
public final class ClientZoneMessages {
    /** 原版 16 色（§0 ~ §f）。 */
    private static final int[] LEGACY_COLORS = {
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
    };
    private static final String LEGACY_CODES = "0123456789abcdefklmnor";

    private static final Logger LOGGER = LogUtils.getLogger();
    private static volatile ActivePrompt active;
    private static volatile boolean renderDisabled = false;

    private static final class ActivePrompt {
        final String text;
        final PromptStyle style;
        final long startMs;

        ActivePrompt(String text, PromptStyle style, long startMs) {
            this.text = text;
            this.style = style;
            this.startMs = startMs;
        }
    }

    private ClientZoneMessages() {
    }

    /** 收到服务端提示：按进入/离开分别检查客户端开关。 */
    public static void show(ZoneHintPayload payload) {
        if (payload == null || GammaClientConfig.DISABLE_MOD.get()) {
            return;
        }
        if (payload.leave()) {
            if (!GammaClientConfig.SHOW_LEAVE_MESSAGES.get()) {
                return;
            }
        } else if (!GammaClientConfig.SHOW_ENTRY_MESSAGES.get()) {
            return;
        }
        PromptStyle style = payload.style() == null ? PromptStyle.defaults() : payload.style().sanitized();
        active = new ActivePrompt(payload.text() == null ? "" : payload.text(), style, System.currentTimeMillis());
    }

    /** 在片区设置界面里预览当前正在编辑的提示样式（只影响本机显示）。 */
    public static void preview(String text, PromptStyle style) {
        if (GammaClientConfig.DISABLE_MOD.get()) {
            return;
        }
        String t = (text == null || text.isEmpty())
            ? "§b[伽马片区] §r进入 §e示例片区 §7(γ=4.0)"
            : text;
        promptStyleSanitizePreview(t, style);
    }

    private static void promptStyleSanitizePreview(String text, PromptStyle style) {
        PromptStyle safe = style == null ? PromptStyle.defaults() : style.sanitized();
        active = new ActivePrompt(text, safe, System.currentTimeMillis());
    }

    public static void clear() {
        active = null;
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (renderDisabled) {
            return;
        }
        try {
            renderUnsafe(graphics, deltaTracker);
        } catch (Throwable t) {
            renderDisabled = true;
            LOGGER.warn("[gammazone] 片区提示渲染异常，已禁用提示层（不会崩溃）", t);
        }
    }

    private static void renderUnsafe(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (GammaClientConfig.DISABLE_MOD.get()) {
            return;
        }
        ActivePrompt p = active;
        if (p == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        PromptStyle st = p.style;
        float total = Math.max(0.1F, st.fadeIn() + st.stay() + st.fadeOut());
        float elapsed = (System.currentTimeMillis() - p.startMs) / 1000.0F;
        if (elapsed >= total) {
            active = null;
            return;
        }
        float alpha = 1.0F;
        if (st.fadeIn() > 0.0F && elapsed < st.fadeIn()) {
            alpha = elapsed / st.fadeIn();
        } else if (elapsed > st.fadeIn() + st.stay() && st.fadeOut() > 0.0F) {
            alpha = (total - elapsed) / st.fadeOut();
        }
        alpha = Math.max(0.0F, Math.min(1.0F, alpha));
        if (alpha <= 0.01F) {
            return;
        }

        Component text = buildText(p.text, st);
        int textW = mc.font.width(text);
        if (textW <= 0) {
            return;
        }
        int textH = 9;
        float scale = st.scale();
        float scaledW = textW * scale;
        float scaledH = textH * scale;

        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();
        int anchor = Math.max(0, Math.min(8, st.anchor()));
        int col = anchor % 3;
        int row = anchor / 3;
        float marginX = 8.0F;
        float marginY = 10.0F;
        float x;
        if (col == 0) {
            x = marginX + st.offsetX();
        } else if (col == 1) {
            x = (screenW - scaledW) / 2.0F + st.offsetX();
        } else {
            x = screenW - marginX - scaledW + st.offsetX();
        }
        float y;
        if (row == 0) {
            y = marginY + st.offsetY();
        } else if (row == 1) {
            y = (screenH - scaledH) / 2.0F + st.offsetY();
        } else {
            y = screenH - marginY - scaledH + st.offsetY();
        }

        if (st.background()) {
            float padX = 5.0F;
            float padY = 4.0F;
            int bgAlpha = Math.round(alpha * 150.0F);
            int bg = bgAlpha << 24;
            graphics.fill((int) Math.floor(x - padX), (int) Math.floor(y - padY),
                (int) Math.ceil(x + scaledW + padX), (int) Math.ceil(y + scaledH + padY), bg);
        }

        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0F);
        pose.scale(scale, scale, 1.0F);
        int color = (Math.round(alpha * 255.0F) << 24) | 0xFFFFFF;
        graphics.drawString(mc.font, text, 0, 0, color, st.shadow());
        pose.popPose();
    }

    /**
     * 把带 § 颜色/格式代码的文本转换成带样式的 Component：
     * 基础样式（字体/粗体/斜体）来自 PromptStyle，文本里的颜色代码会覆盖颜色，
     * §l/§o/§n/§m/§k 叠加格式，§r 重置回基础样式。
     */
    private static Component buildText(String raw, PromptStyle st) {
        String s = GammaManager.translateColorCodes(raw == null ? "" : raw);
        ResourceLocation fontId = resolveFont(st.font());
        Style base = Style.EMPTY.withBold(st.bold()).withItalic(st.italic());
        if (fontId != null) {
            base = base.withFont(fontId);
        }
        MutableComponent root = Component.empty();
        StringBuilder buf = new StringBuilder();
        Style cur = base;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < s.length()) {
                char code = Character.toLowerCase(s.charAt(i + 1));
                int idx = LEGACY_CODES.indexOf(code);
                if (idx >= 0) {
                    flush(root, buf, cur);
                    i++;
                    if (idx < 16) {
                        cur = base.withColor(TextColor.fromRgb(LEGACY_COLORS[idx]));
                    } else if (code == 'k') {
                        cur = cur.withObfuscated(true);
                    } else if (code == 'l') {
                        cur = cur.withBold(true);
                    } else if (code == 'm') {
                        cur = cur.withStrikethrough(true);
                    } else if (code == 'n') {
                        cur = cur.withUnderlined(true);
                    } else if (code == 'o') {
                        cur = cur.withItalic(true);
                    } else if (code == 'r') {
                        cur = base;
                    }
                    continue;
                }
            }
            buf.append(c);
        }
        flush(root, buf, cur);
        return root;
    }

    private static void flush(MutableComponent root, StringBuilder buf, Style style) {
        if (buf.length() > 0) {
            root.append(Component.literal(buf.toString()).setStyle(style));
            buf.setLength(0);
        }
    }

    /**
     * 解析字体 ID：客户端没有加载该字体（vanilla 内置或资源包/模组提供）时返回 null，回退默认字体。
     */
    private static ResourceLocation resolveFont(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(raw);
        if (id == null) {
            return null;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getResourceManager() != null) {
                ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "font/" + id.getPath() + ".json");
                if (mc.getResourceManager().getResource(loc).isPresent()) {
                    return id;
                }
            }
        } catch (Throwable ignored) {
            // 资源管理器不可用时按默认字体处理
        }
        return null;
    }
}
