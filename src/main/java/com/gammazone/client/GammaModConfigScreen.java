package com.gammazone.client;

import java.util.function.DoubleConsumer;
import java.util.function.Function;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 通过游戏"模组"菜单 → Gamma Zone → 配置 打开的设置界面（全中文，无图标）。
 *
 * <p>左列是本机设置（写入 config/gammazone-client.toml）：状态显示、边界显示、进入/离开提示文字、
 * 个人伽马固定开关与固定值。右列是服务端规则（写入 config/gammazone-common.toml，单人存档即改即生效；
 * 多人服务器以服务器自己的配置为准）：过滤小片区的最小体积、非管理员单次最大放置尺寸 X/Y/Z、管理权限等级。</p>
 */
public class GammaModConfigScreen extends Screen {
    private static final int COL_W = 176;
    private static final int COL_GAP = 12;
    private static final int ROW_H = 20;
    private static final int ROW_STEP = 21;
    private static final int GROUP_GAP = 5;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_COLUMN = 0xFFFFE08A;
    private static final int COLOR_MUTED = 0xFFA8A8A8;

    private static final Component ON = Component.literal("开");
    private static final Component OFF = Component.literal("关");

    private final Screen parent;

    public GammaModConfigScreen(Screen parent) {
        super(Component.literal("Gamma Zone 设置"));
        this.parent = parent;
    }

    private static int topOf(int screenHeight) {
        return Math.max(2, (screenHeight - 224) / 2);
    }

    @Override
    protected void init() {
        int left = this.width / 2 - (COL_W * 2 + COL_GAP) / 2;
        int right = left + COL_W + COL_GAP;
        int top = topOf(this.height);
        int rowY = top + 30;
        int half = (COL_W - 6) / 2;

        // ---------------- 左列：本机设置 ----------------
        int ly = rowY;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.DISABLE_MOD.get())
            .create(left, ly, COL_W, ROW_H, Component.literal("禁用整个模组效果"),
                (button, value) -> {
                    GammaClientConfig.setDisableMod(value);
                    if (!value) {
                        ClientEvents.resendHello();
                    }
                }));
        ly += ROW_STEP + GROUP_GAP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_HUD.get())
            .create(left, ly, half, ROW_H, Component.literal("状态显示"),
                (button, value) -> GammaClientConfig.setShowHud(value)));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_BOUNDARIES.get())
            .create(left + half + 6, ly, half, ROW_H, Component.literal("边界显示"),
                (button, value) -> GammaClientConfig.setShowBoundaries(value)));
        ly += ROW_STEP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.NON_SHADER_LIGHT_MODE.get())
            .create(left, ly, COL_W, ROW_H, Component.literal("非光影亮度模式"),
                (button, value) -> GammaClientConfig.setNonShaderLightMode(value)));
        ly += ROW_STEP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_ENTRY_MESSAGES.get())
            .create(left, ly, half, ROW_H, Component.literal("进入提示"),
                (button, value) -> GammaClientConfig.setShowEntryMessages(value)));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_LEAVE_MESSAGES.get())
            .create(left + half + 6, ly, half, ROW_H, Component.literal("离开提示"),
                (button, value) -> GammaClientConfig.setShowLeaveMessages(value)));
        ly += ROW_STEP + GROUP_GAP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.PERSONAL_GAMMA_ENABLED.get())
            .create(left, ly, COL_W, ROW_H, Component.literal("个人伽马固定"),
                (button, value) -> GammaClientConfig.setPersonalGammaEnabled(value)));
        ly += ROW_STEP;
        this.addRenderableWidget(new CfgSlider(left, ly, COL_W, ROW_H,
            GammaClientConfig.PERSONAL_GAMMA.get(), 0.0D, 20.0D, 0.5D,
            GammaClientConfig::setPersonalGamma, GammaClientConfig.SPEC,
            v -> Component.literal("个人伽马值：" + GammaManager.formatGamma(v.floatValue()))));
        int leftBottom = ly + ROW_H;

        // ---------------- 右列：服务端规则 ----------------
        int ry = rowY;
        this.addRenderableWidget(new CfgSlider(right, ry, COL_W, ROW_H,
            GammaConfig.MIN_ZONE_VOLUME.get(), 0.0D, 10000.0D, 100.0D,
            v -> {
                GammaConfig.MIN_ZONE_VOLUME.set((int) Math.round(v));
            }, GammaConfig.SPEC,
            v -> {
                int iv = (int) Math.round(v);
                return Component.literal(iv <= 0 ? "过滤小片区：关" : "过滤小片区：< " + iv + " 格³");
            }));
        ry += ROW_STEP;
        this.addRenderableWidget(new CfgSlider(right, ry, COL_W, ROW_H,
            GammaConfig.NON_ADMIN_MAX_X.get(), 0.0D, 512.0D, 1.0D,
            v -> {
                GammaConfig.NON_ADMIN_MAX_X.set((int) Math.round(v));
            }, GammaConfig.SPEC,
            v -> nonAdminLabel("X", (int) Math.round(v))));
        ry += ROW_STEP;
        this.addRenderableWidget(new CfgSlider(right, ry, COL_W, ROW_H,
            GammaConfig.NON_ADMIN_MAX_Y.get(), 0.0D, 512.0D, 1.0D,
            v -> {
                GammaConfig.NON_ADMIN_MAX_Y.set((int) Math.round(v));
            }, GammaConfig.SPEC,
            v -> nonAdminLabel("Y", (int) Math.round(v))));
        ry += ROW_STEP;
        this.addRenderableWidget(new CfgSlider(right, ry, COL_W, ROW_H,
            GammaConfig.NON_ADMIN_MAX_Z.get(), 0.0D, 512.0D, 1.0D,
            v -> {
                GammaConfig.NON_ADMIN_MAX_Z.set((int) Math.round(v));
            }, GammaConfig.SPEC,
            v -> nonAdminLabel("Z", (int) Math.round(v))));
        ry += ROW_STEP;
        this.addRenderableWidget(new CfgSlider(right, ry, COL_W, ROW_H,
            GammaConfig.REQUIRED_PERMISSION_LEVEL.get(), 0.0D, 4.0D, 1.0D,
            v -> {
                GammaConfig.REQUIRED_PERMISSION_LEVEL.set((int) Math.round(v));
            }, GammaConfig.SPEC,
            v -> {
                int iv = (int) Math.round(v);
                return Component.literal("管理权限等级：" + iv + (iv <= 0 ? "（所有人）" : ""));
            }));
        int rightBottom = ry + ROW_H;

        int doneY = Math.max(leftBottom, rightBottom) + 14;
        this.addRenderableWidget(Button.builder(Component.literal("完成"), button -> this.onClose())
            .bounds(this.width / 2 - 60, doneY, 120, ROW_H).build());
    }

    private static Component nonAdminLabel(String axis, int value) {
        if (value <= 0) {
            return Component.literal("非管理员最大 " + axis + "：禁止");
        }
        boolean allSet = GammaConfig.NON_ADMIN_MAX_X.get() > 0 && GammaConfig.NON_ADMIN_MAX_Y.get() > 0
            && GammaConfig.NON_ADMIN_MAX_Z.get() > 0;
        return Component.literal("非管理员最大 " + axis + "：" + value + (allSet ? "" : "（未开放）"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int left = this.width / 2 - (COL_W * 2 + COL_GAP) / 2;
        int right = left + COL_W + COL_GAP;
        int top = topOf(this.height);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, top, COLOR_TITLE);
        graphics.drawCenteredString(this.font, Component.literal("本机设置（仅自己）"), left + COL_W / 2, top + 13, COLOR_COLUMN);
        graphics.drawCenteredString(this.font, Component.literal("服务端规则（管理员）"), right + COL_W / 2, top + 13, COLOR_COLUMN);
        int hintY = top + 30 + 6 * ROW_STEP + 2 * GROUP_GAP + ROW_H + 14 + ROW_H + 8;
        graphics.drawCenteredString(this.font, Component.literal("左列只影响本机；右列写入 gammazone-common.toml（多人服务器以服务器为准）"),
            this.width / 2, hintY, COLOR_MUTED);
    }

    /** 通用配置滑块：按步进取值，拖动/松手即写入对应配置并保存。 */
    private static final class CfgSlider extends AbstractSliderButton {
        private final double min;
        private final double max;
        private final double step;
        private final DoubleConsumer setter;
        private final ModConfigSpec spec;
        private final Function<Double, Component> labeler;

        CfgSlider(int x, int y, int width, int height, double initial, double min, double max, double step,
                  DoubleConsumer setter, ModConfigSpec spec, Function<Double, Component> labeler) {
            super(x, y, width, height, Component.empty(), toSlider(initial, min, max));
            this.min = min;
            this.max = max;
            this.step = step;
            this.setter = setter;
            this.spec = spec;
            this.labeler = labeler;
            this.updateMessage();
        }

        private static double toSlider(double value, double min, double max) {
            double clamped = Math.max(min, Math.min(max, value));
            return max <= min ? 0.0D : (clamped - min) / (max - min);
        }

        private double actualValue() {
            double raw = min + this.value * (max - min);
            double stepped = min + Math.round((raw - min) / step) * step;
            stepped = Math.max(min, Math.min(max, stepped));
            return Math.round(stepped * 1000.0D) / 1000.0D;
        }

        @Override
        protected void updateMessage() {
            this.setMessage(labeler.apply(this.actualValue()));
        }

        @Override
        protected void applyValue() {
            double v = this.actualValue();
            setter.accept(v);
            spec.save();
            this.updateMessage();
        }
    }
}
