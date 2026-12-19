package com.gammazone.client;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaNetwork.OpenZoneSettingsPayload;
import com.gammazone.GammaNetwork.UpdateZoneSettingPayload;
import com.gammazone.GammaRegion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 伽马片区设置界面（纯中文，无图标）。
 *
 * <p>站在片区内、手持"伽马值片区核心"直接右键打开。可修改：
 * 平滑过渡、平滑过渡速率、选取 XZ 矩形全部高度、进入提示开关、片区形状、自定义进入提示文字；
 * 底部还有两项仅影响本机显示的开关：状态显示（HUD）与边界显示。</p>
 */
public class ZoneSettingsScreen extends Screen {
    private static final int WIDGET_WIDTH = 230;
    private static final int ROW_H = 20;
    private static final int ROW_STEP = 21;
    private static final int CONTENT_HEIGHT = 219;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_TEXT = 0xFFD8D8D8;
    private static final int COLOR_MUTED = 0xFFA8A8A8;
    private static final int COLOR_GOLD = 0xFFFFE08A;

    private static final Component ON = Component.literal("开");
    private static final Component OFF = Component.literal("关");

    /** 形状下拉的中文标签（与服务端 GammaRegion.Shape 顺序一致）。 */
    private enum ShapeOpt {
        BOX("长方体"), SPHERE("球体"), CYLINDER("圆柱体");

        final String label;

        ShapeOpt(String label) {
            this.label = label;
        }

        static ShapeOpt byOrdinal(int ordinal) {
            ShapeOpt[] values = values();
            return (ordinal >= 0 && ordinal < values.length) ? values[ordinal] : BOX;
        }
    }

    private final String zoneId;
    private String displayName;
    private float gamma;
    private boolean smooth;
    private float smoothSpeed;
    private boolean fullHeight;
    private boolean announce;
    private int shapeOrdinal;
    private String enterText;
    private int minX;
    private int minY;
    private int minZ;
    private int maxX;
    private int maxY;
    private int maxZ;

    private double lastSentSpeed;
    private SpeedSlider speedSlider;
    private EditBox enterTextBox;

    private ZoneSettingsScreen(OpenZoneSettingsPayload payload) {
        super(Component.literal("伽马片区设置"));
        this.zoneId = payload.zoneId();
        applyPayload(payload);
        this.lastSentSpeed = this.smoothSpeed;
    }

    /** 服务端下发设置数据：同片区已打开则原地刷新，否则新建界面。 */
    public static void open(OpenZoneSettingsPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        if (mc.screen instanceof ZoneSettingsScreen current && current.zoneId.equals(payload.zoneId())) {
            current.applyPayload(payload);
            current.lastSentSpeed = current.smoothSpeed;
            if (current.speedSlider != null) {
                current.speedSlider.setSpeedSilently(current.smoothSpeed);
            }
            if (current.enterTextBox != null && !current.enterTextBox.isFocused()) {
                current.enterTextBox.setValue(current.enterText);
            }
        } else {
            mc.setScreen(new ZoneSettingsScreen(payload));
        }
    }

    private void applyPayload(OpenZoneSettingsPayload p) {
        this.displayName = p.displayName();
        this.gamma = p.gamma();
        this.smooth = p.smooth();
        this.smoothSpeed = p.smoothSpeed();
        this.fullHeight = p.fullHeight();
        this.announce = p.announce();
        this.shapeOrdinal = p.shape();
        this.enterText = p.enterText() == null ? "" : p.enterText();
        this.minX = p.minX();
        this.minY = p.minY();
        this.minZ = p.minZ();
        this.maxX = p.maxX();
        this.maxY = p.maxY();
        this.maxZ = p.maxZ();
    }

    private static int topOf(int screenHeight) {
        return Math.max(2, (screenHeight - CONTENT_HEIGHT) / 2);
    }

    @Override
    protected void init() {
        int left = this.width / 2 - WIDGET_WIDTH / 2;
        int rowY = topOf(this.height) + 44;

        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.smooth)
            .create(left, rowY, WIDGET_WIDTH, ROW_H, Component.literal("平滑过渡"),
                (button, value) -> sendSetting("smooth", value ? 1.0D : 0.0D, "")));

        this.speedSlider = new SpeedSlider(left, rowY + ROW_STEP, WIDGET_WIDTH, ROW_H, this.smoothSpeed);
        this.addRenderableWidget(this.speedSlider);

        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.fullHeight)
            .create(left, rowY + ROW_STEP * 2, WIDGET_WIDTH, ROW_H, Component.literal("选取 XZ 矩形全部高度"),
                (button, value) -> sendSetting("full_height", value ? 1.0D : 0.0D, "")));

        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.announce)
            .create(left, rowY + ROW_STEP * 3, WIDGET_WIDTH, ROW_H, Component.literal("进入片区提示文字"),
                (button, value) -> sendSetting("announce", value ? 1.0D : 0.0D, "")));

        this.addRenderableWidget(CycleButton.builder((ShapeOpt s) -> Component.literal(s.label))
            .withValues(ShapeOpt.values())
            .withInitialValue(ShapeOpt.byOrdinal(this.shapeOrdinal))
            .create(left, rowY + ROW_STEP * 4, WIDGET_WIDTH, ROW_H, Component.literal("片区形状"),
                (button, value) -> sendSetting("shape", value.ordinal(), "")));

        this.enterTextBox = new EditBox(this.font, left, rowY + ROW_STEP * 5 + 1, 150, ROW_H - 2, Component.literal("进入提示文字"));
        this.enterTextBox.setMaxLength(64);
        this.enterTextBox.setValue(this.enterText);
        this.enterTextBox.setHint(Component.literal("自定义进入提示，留空用默认"));
        this.addRenderableWidget(this.enterTextBox);
        this.addRenderableWidget(Button.builder(Component.literal("保存文字"), button ->
                sendSetting("enter_text", 0.0D, this.enterTextBox.getValue()))
            .bounds(left + 154, rowY + ROW_STEP * 5, 76, ROW_H).build());

        int half = (WIDGET_WIDTH - 6) / 2;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_HUD.get())
            .create(left, rowY + ROW_STEP * 6, half, ROW_H, Component.literal("状态显示"),
                (button, value) -> GammaClientConfig.setShowHud(value)));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_BOUNDARIES.get())
            .create(left + half + 6, rowY + ROW_STEP * 6, half, ROW_H, Component.literal("边界显示"),
                (button, value) -> GammaClientConfig.setShowBoundaries(value)));

        this.addRenderableWidget(Button.builder(Component.literal("完成"), button -> this.onClose())
            .bounds(left, rowY + ROW_STEP * 7 + 2, WIDGET_WIDTH, ROW_H).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int centerX = this.width / 2;
        int y = topOf(this.height);
        graphics.drawCenteredString(this.font, this.title, centerX, y, COLOR_TITLE);
        y += 11;
        graphics.drawCenteredString(this.font, Component.literal("片区：" + this.displayName), centerX, y, COLOR_GOLD);
        y += 11;
        graphics.drawCenteredString(this.font, Component.literal("范围：[" + this.minX + ", " + this.minY + ", " + this.minZ
            + "] ~ [" + this.maxX + ", " + this.maxY + ", " + this.maxZ + "]"), centerX, y, COLOR_TEXT);
        y += 11;
        int dx = this.maxX - this.minX + 1;
        int dy = this.maxY - this.minY + 1;
        int dz = this.maxZ - this.minZ + 1;
        graphics.drawCenteredString(this.font, Component.literal("尺寸：" + dx + "×" + dy + "×" + dz
            + "    伽马值：" + GammaManager.formatGamma(this.gamma)
            + "    形状：" + ShapeOpt.byOrdinal(this.shapeOrdinal).label), centerX, y, COLOR_TEXT);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void sendSetting(String key, double value, String text) {
        PacketDistributor.sendToServer(new UpdateZoneSettingPayload(this.zoneId, key, value, text));
    }

    /** 平滑过渡速率滑块：范围 MIN_SMOOTH_SPEED ~ MAX_SMOOTH_SPEED，步进 0.1。 */
    private final class SpeedSlider extends AbstractSliderButton {
        SpeedSlider(int x, int y, int width, int height, double initialSpeed) {
            super(x, y, width, height, Component.empty(), toSlider(initialSpeed));
            this.updateMessage();
        }

        private static double toSlider(double speed) {
            double clamped = Math.max(GammaConfig.MIN_SMOOTH_SPEED, Math.min(GammaConfig.MAX_SMOOTH_SPEED, speed));
            return (clamped - GammaConfig.MIN_SMOOTH_SPEED) / (GammaConfig.MAX_SMOOTH_SPEED - GammaConfig.MIN_SMOOTH_SPEED);
        }

        private double actualSpeed() {
            double raw = GammaConfig.MIN_SMOOTH_SPEED + this.value * (GammaConfig.MAX_SMOOTH_SPEED - GammaConfig.MIN_SMOOTH_SPEED);
            return Math.round(raw * 10.0D) / 10.0D;
        }

        /** 服务端回传数值后同步滑块位置与文字（不触发 applyValue，避免回环发包）。 */
        void setSpeedSilently(double speed) {
            this.value = toSlider(speed);
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Component.literal("平滑过渡速率：" + GammaManager.formatGamma((float) this.actualSpeed()) + " /秒"));
        }

        @Override
        protected void applyValue() {
            double speed = this.actualSpeed();
            if (Math.abs(speed - lastSentSpeed) > 1.0E-4D) {
                lastSentSpeed = speed;
                sendSetting("speed", speed, "");
            }
        }
    }
}
