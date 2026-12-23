package com.gammazone.client;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;

import com.gammazone.GammaClientConfig;
import com.gammazone.GammaConfig;
import com.gammazone.GammaManager;
import com.gammazone.GammaNetwork.OpenZoneSettingsPayload;
import com.gammazone.GammaNetwork.PromptStyle;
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
 * 伽马片区设置界面（纯中文，无图标）。站在片区内手持“伽马值片区核心”右键打开。
 *
 * <p>第一页“基础设置”：平滑过渡与速率、全高、片区形状、进入/离开提示开关、
 * 视野外可见同步提亮、防刷怪（仅管理员可改）、自定义进入提示文字、本机状态显示/边界显示。
 * 第二页“提示样式”：字体（内置 + 自定义字体 ID）、屏幕位置、偏移、大小缩放、
 * 粗体/斜体/阴影/背景条、淡入/停留/淡出时长，以及预览按钮。</p>
 */
public class ZoneSettingsScreen extends Screen {
    private static final int WIDGET_WIDTH = 230;
    private static final int ROW_H = 18;
    private static final int ROW_STEP = 19;
    private static final int GROUP_GAP = 4;
    private static final int BASE_CONTENT_H = 10 * ROW_STEP + 2 * GROUP_GAP;
    private static final int COLOR_CONTENT_H = 6 * ROW_STEP;
    private static final int STYLE_CONTENT_H = 11 * ROW_STEP + 3 * GROUP_GAP;
    private static final int HEADER_H = 46;
    private static final int CONTENT_HEIGHT = 306;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_TEXT = 0xFFD8D8D8;
    private static final int COLOR_GOLD = 0xFFFFE08A;

    private static final Component ON = Component.literal("开");
    private static final Component OFF = Component.literal("关");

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

    private enum FontPreset {
        DEFAULT("默认字体", "minecraft:default"),
        UNIFORM("等宽字体", "minecraft:uniform"),
        ALT("附魔台字体", "minecraft:alt"),
        CUSTOM("自定义字体", "");

        final String label;
        final String id;

        FontPreset(String label, String id) {
            this.label = label;
            this.id = id;
        }

        static FontPreset fromId(String id) {
            if (id == null || id.isEmpty() || id.equals("minecraft:default")) {
                return DEFAULT;
            }
            if (id.equals("minecraft:uniform")) {
                return UNIFORM;
            }
            if (id.equals("minecraft:alt")) {
                return ALT;
            }
            return CUSTOM;
        }
    }

    private final String zoneId;
    private int page = 0;
    private String displayName;
    private float gamma;
    private boolean smooth;
    private float smoothSpeed;
    private boolean fullHeight;
    private boolean announce;
    private boolean leaveAnnounce;
    private boolean visibleBoost;
    private boolean noSpawn;
    private int lightLevel;
    private float colorExposure = 0.0F;
    private float colorContrast = 1.0F;
    private float colorSaturation = 1.0F;
    private float colorVibrance = 0.0F;
    private float colorTemp = 0.0F;
    private boolean aiEnhance = false;
    private int shapeOrdinal;
    private String enterText;
    private String enterFont;
    private int enterAnchor;
    private int enterOffsetX;
    private int enterOffsetY;
    private float enterScale;
    private boolean enterShadow;
    private boolean enterBold;
    private boolean enterItalic;
    private boolean enterBackground;
    private float enterFadeIn;
    private float enterStay;
    private float enterFadeOut;
    private int minX;
    private int minY;
    private int minZ;
    private int maxX;
    private int maxY;
    private int maxZ;

    private final Map<String, SettingSlider> sliders = new HashMap<>();
    private EditBox enterTextBox;
    private EditBox fontIdBox;
    private CycleButton<FontPreset> fontPresetButton;
    private CycleButton<Boolean> aiButton;

    private ZoneSettingsScreen(OpenZoneSettingsPayload payload) {
        super(Component.literal("伽马片区设置"));
        this.zoneId = payload.zoneId();
        applyPayload(payload);
    }

    /** 服务端下发设置数据：同片区已打开则原地刷新，否则新建界面。 */
    public static void open(OpenZoneSettingsPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        if (mc.screen instanceof ZoneSettingsScreen current && current.zoneId.equals(payload.zoneId())) {
            current.applyPayload(payload);
            current.refreshFromFields();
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
        this.leaveAnnounce = p.leaveAnnounce();
        this.visibleBoost = p.visibleBoost();
        this.noSpawn = p.noSpawn();
        this.lightLevel = p.lightLevel();
        this.colorExposure = p.colorExposure();
        this.colorContrast = p.colorContrast();
        this.colorSaturation = p.colorSaturation();
        this.colorVibrance = p.colorVibrance();
        this.colorTemp = p.colorTemp();
        this.aiEnhance = p.aiEnhance();
        this.shapeOrdinal = p.shape();
        this.enterText = p.enterText() == null ? "" : p.enterText();
        PromptStyle st = p.style() == null ? PromptStyle.defaults() : p.style().sanitized();
        this.enterFont = st.font();
        this.enterAnchor = st.anchor();
        this.enterOffsetX = st.offsetX();
        this.enterOffsetY = st.offsetY();
        this.enterScale = st.scale();
        this.enterShadow = st.shadow();
        this.enterBold = st.bold();
        this.enterItalic = st.italic();
        this.enterBackground = st.background();
        this.enterFadeIn = st.fadeIn();
        this.enterStay = st.stay();
        this.enterFadeOut = st.fadeOut();
        this.minX = p.minX();
        this.minY = p.minY();
        this.minZ = p.minZ();
        this.maxX = p.maxX();
        this.maxY = p.maxY();
        this.maxZ = p.maxZ();
    }

    private PromptStyle currentStyle() {
        return new PromptStyle(enterFont, enterAnchor, enterOffsetX, enterOffsetY, enterScale,
            enterShadow, enterBold, enterItalic, enterBackground, enterFadeIn, enterStay, enterFadeOut);
    }

    /** 服务端回传后同步滑块位置与文本框内容（不重建控件，避免拖动滑块时被重置）。 */
    private void refreshFromFields() {
        setSliderSilently("speed", this.smoothSpeed);
        setSliderSilently("light_level", this.lightLevel);
        setSliderSilently("color_exposure", this.colorExposure);
        setSliderSilently("color_contrast", this.colorContrast);
        setSliderSilently("color_saturation", this.colorSaturation);
        setSliderSilently("color_vibrance", this.colorVibrance);
        setSliderSilently("color_temp", this.colorTemp);
        if (this.aiButton != null) {
            this.aiButton.setValue(this.aiEnhance);
        }
        setSliderSilently("enter_offset_x", this.enterOffsetX);
        setSliderSilently("enter_offset_y", this.enterOffsetY);
        setSliderSilently("enter_scale", this.enterScale);
        setSliderSilently("enter_fade_in", this.enterFadeIn);
        setSliderSilently("enter_stay", this.enterStay);
        setSliderSilently("enter_fade_out", this.enterFadeOut);
        if (this.enterTextBox != null && !this.enterTextBox.isFocused()) {
            this.enterTextBox.setValue(this.enterText);
        }
        if (this.fontIdBox != null && !this.fontIdBox.isFocused()) {
            this.fontIdBox.setValue(this.enterFont);
        }
    }

    private void setSliderSilently(String key, double value) {
        SettingSlider s = sliders.get(key);
        if (s != null) {
            s.setValueSilently(value);
        }
    }

    private static int topOf(int screenHeight) {
        return Math.max(2, (screenHeight - CONTENT_HEIGHT) / 2);
    }

    @Override
    protected void init() {
        sliders.clear();
        this.enterTextBox = null;
        this.fontIdBox = null;
        this.fontPresetButton = null;
        this.aiButton = null;
        int left = this.width / 2 - WIDGET_WIDTH / 2;
        int rowY = topOf(this.height) + HEADER_H;
        if (this.page == 0) {
            initBasePage(left, rowY);
        } else if (this.page == 1) {
            initColorPage(left, rowY);
        } else {
            initStylePage(left, rowY);
        }
        int contentH = this.page == 0 ? BASE_CONTENT_H : (this.page == 1 ? COLOR_CONTENT_H : STYLE_CONTENT_H);
        int navY = rowY + contentH + 6;
        int half = (WIDGET_WIDTH - 6) / 2;
        final Component leftLabel;
        final Runnable leftAction;
        final Component rightLabel;
        final Runnable rightAction;
        if (this.page == 0) {
            leftLabel = Component.literal("色彩设置 >");
            leftAction = () -> { this.page = 1; this.rebuildWidgets(); };
            rightLabel = Component.literal("提示样式设置 >");
            rightAction = () -> { this.page = 2; this.rebuildWidgets(); };
        } else if (this.page == 1) {
            leftLabel = Component.literal("< 基础设置");
            leftAction = () -> { this.page = 0; this.rebuildWidgets(); };
            rightLabel = Component.literal("提示样式设置 >");
            rightAction = () -> { this.page = 2; this.rebuildWidgets(); };
        } else {
            leftLabel = Component.literal("< 色彩设置");
            leftAction = () -> { this.page = 1; this.rebuildWidgets(); };
            rightLabel = Component.literal("预览提示");
            rightAction = this::previewPrompt;
        }
        this.addRenderableWidget(Button.builder(leftLabel, b -> leftAction.run())
            .bounds(left, navY, half, ROW_H).build());
        this.addRenderableWidget(Button.builder(rightLabel, b -> rightAction.run())
            .bounds(left + half + 6, navY, half, ROW_H).build());
        this.addRenderableWidget(Button.builder(Component.literal("完成"), b -> this.onClose())
            .bounds(left, navY + ROW_STEP + 4, WIDGET_WIDTH, ROW_H).build());
    }

    private void initBasePage(int left, int rowY) {
        int y = rowY;
        int half = (WIDGET_WIDTH - 6) / 2;

        // 片区规则
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.smooth)
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("平滑过渡"),
                (button, value) -> {
                    this.smooth = value;
                    sendSetting("smooth", value ? 1.0D : 0.0D, "");
                }));
        y += ROW_STEP;
        addSlider("speed", left, y, this.smoothSpeed,
            GammaConfig.MIN_SMOOTH_SPEED, GammaConfig.MAX_SMOOTH_SPEED, 0.1D,
            v -> {
                this.smoothSpeed = v.floatValue();
                sendSetting("speed", v, "");
            },
            v -> Component.literal("平滑过渡速率：" + GammaManager.formatGamma((float) v) + " /秒"));
        y += ROW_STEP;
        this.addRenderableWidget(CycleButton.builder((ShapeOpt s) -> Component.literal(s.label))
            .withValues(ShapeOpt.values())
            .withInitialValue(ShapeOpt.byOrdinal(this.shapeOrdinal))
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("片区形状"),
                (button, value) -> {
                    this.shapeOrdinal = value.ordinal();
                    sendSetting("shape", value.ordinal(), "");
                }));
        y += ROW_STEP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.fullHeight)
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("选取 XZ 矩形全部高度"),
                (button, value) -> {
                    this.fullHeight = value;
                    sendSetting("full_height", value ? 1.0D : 0.0D, "");
                }));

        // 提示、提亮与防刷怪
        y += ROW_STEP + GROUP_GAP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.announce)
            .create(left, y, half, ROW_H, Component.literal("进入提示"),
                (button, value) -> {
                    this.announce = value;
                    sendSetting("announce", value ? 1.0D : 0.0D, "");
                }));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.leaveAnnounce)
            .create(left + half + 6, y, half, ROW_H, Component.literal("离开提示"),
                (button, value) -> {
                    this.leaveAnnounce = value;
                    sendSetting("leave_announce", value ? 1.0D : 0.0D, "");
                }));
        y += ROW_STEP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.visibleBoost)
            .create(left, y, half, ROW_H, Component.literal("视野外提亮"),
                (button, value) -> {
                    this.visibleBoost = value;
                    sendSetting("visible_boost", value ? 1.0D : 0.0D, "");
                }));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.noSpawn)
            .create(left + half + 6, y, half, ROW_H, Component.literal("防刷怪(管理员)"),
                (button, value) -> {
                    this.noSpawn = value;
                    sendSetting("no_spawn", value ? 1.0D : 0.0D, "");
                }));
        y += ROW_STEP;
        this.enterTextBox = new EditBox(this.font, left, y + 1, 150, ROW_H - 2, Component.literal("进入提示文字"));
        this.enterTextBox.setMaxLength(64);
        this.enterTextBox.setValue(this.enterText);
        this.enterTextBox.setHint(Component.literal("自定义进入提示，支持 & 颜色代码"));
        this.addRenderableWidget(this.enterTextBox);
        this.addRenderableWidget(Button.builder(Component.literal("保存文字"), button ->
                sendSetting("enter_text", 0.0D, this.enterTextBox.getValue()))
            .bounds(left + 154, y, 76, ROW_H).build());
        y += ROW_STEP;
        addSlider("light_level", left, y, this.lightLevel,
            0.0D, 15.0D, 1.0D,
            v -> {
                this.lightLevel = (int) Math.round(v);
                sendSetting("light_level", this.lightLevel, "");
            },
            v -> {
                int iv = (int) Math.round(v);
                if (iv <= 0) {
                    int auto = GammaRegion.clampLightLevel(Math.round((this.gamma - 1.0F) * 4.0F));
                    if (auto < 1) auto = 1;
                    return Component.literal("虚拟补光：自动 → 等级 " + auto + (auto <= 7 ? "（偏暗）" : ""));
                }
                return Component.literal("虚拟补光：等级 " + iv + (iv <= 7 ? "（偏暗，光影下可能几乎看不出）" : ""));
            });

        // 本机显示
        y += ROW_STEP + GROUP_GAP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_HUD.get())
            .create(left, y, half, ROW_H, Component.literal("状态显示"),
                (button, value) -> GammaClientConfig.setShowHud(value)));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.SHOW_BOUNDARIES.get())
            .create(left + half + 6, y, half, ROW_H, Component.literal("边界显示"),
                (button, value) -> GammaClientConfig.setShowBoundaries(value)));
        y += ROW_STEP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(GammaClientConfig.NON_SHADER_LIGHT_MODE.get())
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("非光影亮度模式"),
                (button, value) -> GammaClientConfig.setNonShaderLightMode(value)));
    }

    private void initColorPage(int left, int rowY) {
        int y = rowY;
        addSlider("color_exposure", left, y, this.colorExposure,
            -1.0D, 1.0D, 0.05D,
            v -> {
                this.colorExposure = (float) Math.round(v * 100.0D) / 100.0F;
                sendSetting("color_exposure", this.colorExposure, "");
            },
            v -> Component.literal("曝光补偿：" + (v >= 0 ? "+" : "") + String.format(java.util.Locale.ROOT, "%.2f", v) + " EV"));
        y += ROW_STEP;
        addSlider("color_contrast", left, y, this.colorContrast,
            0.5D, 1.5D, 0.05D,
            v -> {
                this.colorContrast = (float) Math.round(v * 100.0D) / 100.0F;
                sendSetting("color_contrast", this.colorContrast, "");
            },
            v -> Component.literal("对比度：" + String.format(java.util.Locale.ROOT, "%.2f", v)));
        y += ROW_STEP;
        addSlider("color_saturation", left, y, this.colorSaturation,
            0.0D, 2.0D, 0.05D,
            v -> {
                this.colorSaturation = (float) Math.round(v * 100.0D) / 100.0F;
                sendSetting("color_saturation", this.colorSaturation, "");
            },
            v -> Component.literal("饱和度：" + String.format(java.util.Locale.ROOT, "%.2f", v)));
        y += ROW_STEP;
        addSlider("color_vibrance", left, y, this.colorVibrance,
            0.0D, 1.0D, 0.05D,
            v -> {
                this.colorVibrance = (float) Math.round(v * 100.0D) / 100.0F;
                sendSetting("color_vibrance", this.colorVibrance, "");
            },
            v -> Component.literal("鲜艳度：" + String.format(java.util.Locale.ROOT, "%.2f", v)));
        y += ROW_STEP;
        addSlider("color_temp", left, y, this.colorTemp,
            -1.0D, 1.0D, 0.05D,
            v -> {
                this.colorTemp = (float) Math.round(v * 100.0D) / 100.0F;
                sendSetting("color_temp", this.colorTemp, "");
            },
            v -> {
                if (Math.abs(v) < 0.005D) return Component.literal("色温：中性");
                return Component.literal("色温：" + String.format(java.util.Locale.ROOT, "%.2f", v) + (v > 0 ? "（暖）" : "（冷）"));
            });
        y += ROW_STEP;
        this.aiButton = CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.aiEnhance)
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("AI 自动亮度与色彩（NPU 原型预留）"),
                (button, value) -> {
                    this.aiEnhance = value;
                    sendSetting("ai_enhance", value ? 1.0D : 0.0D, "");
                });
        this.addRenderableWidget(this.aiButton);
    }

    private void initStylePage(int left, int rowY) {
        int y = rowY;
        int half = (WIDGET_WIDTH - 6) / 2;
        FontPreset preset = FontPreset.fromId(this.enterFont);

        // 字体
        this.fontPresetButton = CycleButton.builder((FontPreset f) -> Component.literal(f.label))
            .withValues(FontPreset.values())
            .withInitialValue(preset)
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("进入提示字体"),
                (button, value) -> {
                    if (value == FontPreset.CUSTOM) {
                        String id = GammaRegion.normalizeFontId(this.fontIdBox == null ? "" : this.fontIdBox.getValue());
                        if (!id.isEmpty()) {
                            this.enterFont = id;
                            sendSetting("enter_font", 0.0D, id);
                        }
                    } else {
                        this.enterFont = value.id;
                        if (this.fontIdBox != null) {
                            this.fontIdBox.setValue(value.id);
                        }
                        sendSetting("enter_font", 0.0D, value.id);
                    }
                });
        this.addRenderableWidget(this.fontPresetButton);
        y += ROW_STEP;
        this.fontIdBox = new EditBox(this.font, left, y + 1, 150, ROW_H - 2, Component.literal("自定义字体 ID"));
        this.fontIdBox.setMaxLength(128);
        this.fontIdBox.setValue(this.enterFont.isEmpty() ? "" : this.enterFont);
        this.fontIdBox.setHint(Component.literal("命名空间:字体名，如 server_pack:my_font"));
        this.addRenderableWidget(this.fontIdBox);
        this.addRenderableWidget(Button.builder(Component.literal("应用字体"), button -> {
                String id = GammaRegion.normalizeFontId(this.fontIdBox.getValue());
                if (id.isEmpty()) {
                    if (this.minecraft != null && this.minecraft.player != null) {
                        this.minecraft.player.displayClientMessage(
                            Component.literal("§c[伽马片区] §r字体 ID 格式应为 命名空间:字体名（小写字母/数字/._-）"), true);
                    }
                    return;
                }
                this.enterFont = id;
                if (this.fontPresetButton != null) {
                    this.fontPresetButton.setValue(FontPreset.CUSTOM);
                }
                sendSetting("enter_font", 0.0D, id);
            })
            .bounds(left + 154, y, 76, ROW_H).build());

        // 位置与大小
        y += ROW_STEP + GROUP_GAP;
        this.addRenderableWidget(CycleButton.builder((GammaRegion.PromptAnchor a) -> Component.literal(a.label))
            .withValues(GammaRegion.PromptAnchor.values())
            .withInitialValue(GammaRegion.PromptAnchor.byOrdinal(this.enterAnchor))
            .create(left, y, WIDGET_WIDTH, ROW_H, Component.literal("屏幕位置"),
                (button, value) -> {
                    this.enterAnchor = value.ordinal();
                    sendSetting("enter_anchor", value.ordinal(), "");
                }));
        y += ROW_STEP;
        addSlider("enter_offset_x", left, y, this.enterOffsetX,
            -GammaRegion.ENTER_OFFSET_LIMIT, GammaRegion.ENTER_OFFSET_LIMIT, 1.0D,
            v -> {
                this.enterOffsetX = (int) Math.round(v);
                sendSetting("enter_offset_x", this.enterOffsetX, "");
            },
            v -> Component.literal("水平偏移：" + ((int) Math.round(v)) + " 像素"));
        y += ROW_STEP;
        addSlider("enter_offset_y", left, y, this.enterOffsetY,
            -GammaRegion.ENTER_OFFSET_LIMIT, GammaRegion.ENTER_OFFSET_LIMIT, 1.0D,
            v -> {
                this.enterOffsetY = (int) Math.round(v);
                sendSetting("enter_offset_y", this.enterOffsetY, "");
            },
            v -> Component.literal("垂直偏移：" + ((int) Math.round(v)) + " 像素"));
        y += ROW_STEP;
        addSlider("enter_scale", left, y, this.enterScale,
            GammaRegion.ENTER_SCALE_MIN, GammaRegion.ENTER_SCALE_MAX, 0.05D,
            v -> {
                this.enterScale = v.floatValue();
                sendSetting("enter_scale", v, "");
            },
            v -> Component.literal("大小缩放：" + GammaManager.formatGamma((float) v) + " 倍"));

        // 文字样式
        y += ROW_STEP + GROUP_GAP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.enterBold)
            .create(left, y, half, ROW_H, Component.literal("粗体"),
                (button, value) -> {
                    this.enterBold = value;
                    sendSetting("enter_bold", value ? 1.0D : 0.0D, "");
                }));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.enterItalic)
            .create(left + half + 6, y, half, ROW_H, Component.literal("斜体"),
                (button, value) -> {
                    this.enterItalic = value;
                    sendSetting("enter_italic", value ? 1.0D : 0.0D, "");
                }));
        y += ROW_STEP;
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.enterShadow)
            .create(left, y, half, ROW_H, Component.literal("阴影"),
                (button, value) -> {
                    this.enterShadow = value;
                    sendSetting("enter_shadow", value ? 1.0D : 0.0D, "");
                }));
        this.addRenderableWidget(CycleButton.booleanBuilder(ON, OFF)
            .withInitialValue(this.enterBackground)
            .create(left + half + 6, y, half, ROW_H, Component.literal("背景条"),
                (button, value) -> {
                    this.enterBackground = value;
                    sendSetting("enter_background", value ? 1.0D : 0.0D, "");
                }));

        // 动画
        y += ROW_STEP + GROUP_GAP;
        addSlider("enter_fade_in", left, y, this.enterFadeIn,
            0.0D, GammaRegion.ENTER_FADE_MAX, 0.05D,
            v -> {
                this.enterFadeIn = v.floatValue();
                sendSetting("enter_fade_in", v, "");
            },
            v -> Component.literal("淡入时长：" + GammaManager.formatGamma((float) v) + " 秒"));
        y += ROW_STEP;
        addSlider("enter_stay", left, y, this.enterStay,
            GammaRegion.ENTER_STAY_MIN, GammaRegion.ENTER_STAY_MAX, 0.25D,
            v -> {
                this.enterStay = v.floatValue();
                sendSetting("enter_stay", v, "");
            },
            v -> Component.literal("停留时长：" + GammaManager.formatGamma((float) v) + " 秒"));
        y += ROW_STEP;
        addSlider("enter_fade_out", left, y, this.enterFadeOut,
            0.0D, GammaRegion.ENTER_FADE_MAX, 0.05D,
            v -> {
                this.enterFadeOut = v.floatValue();
                sendSetting("enter_fade_out", v, "");
            },
            v -> Component.literal("淡出时长：" + GammaManager.formatGamma((float) v) + " 秒"));
    }

    private void addSlider(String key, int x, int y, double initial, double min, double max, double step,
                           Consumer<Double> sender, DoubleFunction<Component> labeler) {
        SettingSlider s = new SettingSlider(x, y, WIDGET_WIDTH, ROW_H, initial, min, max, step, sender, labeler);
        this.sliders.put(key, s);
        this.addRenderableWidget(s);
    }

    private void previewPrompt() {
        String text;
        if (this.enterText != null && !this.enterText.isEmpty()) {
            text = GammaManager.translateColorCodes(this.enterText);
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.player != null) {
                text = text.replace("%player%", mc.player.getGameProfile().getName());
            } else {
                text = text.replace("%player%", "玩家");
            }
        } else {
            text = "§b[伽马片区] §r进入 §e" + (this.displayName == null ? "示例片区" : this.displayName)
                + " §7(γ=" + GammaManager.formatGamma(this.gamma) + ")";
        }
        ClientZoneMessages.preview(text, currentStyle());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int centerX = this.width / 2;
        int y = topOf(this.height);
        graphics.drawCenteredString(this.font, this.title, centerX, y, COLOR_TITLE);
        y += 11;
        String pageText = this.page == 0 ? "    第 1/3 页：基础设置"
            : (this.page == 1 ? "    第 2/3 页：色彩设置" : "    第 3/3 页：提示样式");
        graphics.drawCenteredString(this.font, Component.literal("片区：" + this.displayName + pageText), centerX, y, COLOR_GOLD);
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

    /** 通用片区设置滑块：按步进取值，数值变化时才发包；服务端回传可静默同步。 */
    private static final class SettingSlider extends AbstractSliderButton {
        private final double min;
        private final double max;
        private final double step;
        private final Consumer<Double> sender;
        private final DoubleFunction<Component> labeler;
        private double lastSent;

        SettingSlider(int x, int y, int width, int height, double initial, double min, double max, double step,
                      Consumer<Double> sender, DoubleFunction<Component> labeler) {
            super(x, y, width, height, Component.empty(), toSlider(initial, min, max));
            this.min = min;
            this.max = max;
            this.step = step;
            this.sender = sender;
            this.labeler = labeler;
            this.lastSent = initial;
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

        void setValueSilently(double v) {
            this.lastSent = v;
            this.value = toSlider(v, min, max);
            this.updateMessage();
        }

        @Override
        protected void updateMessage() {
            this.setMessage(labeler.apply(this.actualValue()));
        }

        @Override
        protected void applyValue() {
            double v = this.actualValue();
            if (Math.abs(v - lastSent) > 1.0E-4D) {
                lastSent = v;
                sender.accept(v);
            }
        }
    }
}
