package com.gammazone.client;

import java.util.ArrayList;
import java.util.List;

import com.gammazone.GammaManager;
import com.gammazone.GammaNetwork.ZoneEntry;
import com.gammazone.GammaNetwork.ZoneManageActionPayload;
import com.gammazone.GammaRegion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 伽马片区管理界面（纯中文，无图标）：列出当前维度的片区，每行提供
 * 传送 / 复制到此 / 移到此 / 删除 操作，由服务端在权限校验后执行并回传最新列表。
 */
public class ZoneManagerScreen extends Screen {
    private static final int ROWS_PER_PAGE = 5;
    private static final int ROW_HEIGHT = 30;
    private static final int PANEL_WIDTH = 240;
    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_TEXT = 0xFFE0E0E0;
    private static final int COLOR_MUTED = 0xFFA8A8A8;
    private static final int[] BTN_WIDTHS = {46, 62, 62, 46};
    private static final String[] ACTIONS = {"teleport", "copy_here", "move_here", "delete"};
    private static final String[] LABELS = {"传送", "复制到此", "移到此", "删除"};

    private List<ZoneEntry> entries = new ArrayList<>();
    private int page = 0;

    private ZoneManagerScreen(List<ZoneEntry> entries) {
        super(Component.literal("伽马片区管理"));
        this.entries = new ArrayList<>(entries);
    }

    /** 服务端下发列表：已打开则原地刷新，否则新开界面。 */
    public static void open(List<ZoneEntry> entries) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        List<ZoneEntry> copy = entries == null ? new ArrayList<>() : new ArrayList<>(entries);
        if (mc.screen instanceof ZoneManagerScreen current) {
            current.entries = copy;
            int maxPage = current.maxPage();
            if (current.page > maxPage) {
                current.page = maxPage;
            }
            current.rebuildWidgets();
        } else {
            mc.setScreen(new ZoneManagerScreen(copy));
        }
    }

    private int maxPage() {
        return entries.isEmpty() ? 0 : (entries.size() - 1) / ROWS_PER_PAGE;
    }

    private static int topOf(int screenHeight) {
        return Math.max(2, (screenHeight - 238) / 2);
    }

    @Override
    protected void init() {
        int left = this.width / 2 - PANEL_WIDTH / 2;
        int top = topOf(this.height);
        int startY = top + 16;
        int start = this.page * ROWS_PER_PAGE;
        for (int row = 0; row < ROWS_PER_PAGE; row++) {
            int idx = start + row;
            if (idx >= entries.size()) {
                break;
            }
            ZoneEntry e = entries.get(idx);
            int rowY = startY + row * ROW_HEIGHT;
            int x = left;
            for (int i = 0; i < 4; i++) {
                int bw = BTN_WIDTHS[i];
                final String action = ACTIONS[i];
                final String zoneId = e.zoneId();
                this.addRenderableWidget(Button.builder(Component.literal(LABELS[i]), b ->
                        PacketDistributor.sendToServer(new ZoneManageActionPayload(zoneId, action)))
                    .bounds(x, rowY + 10, bw, 20).build());
                x += bw + 4;
            }
        }
        int pagerY = startY + ROWS_PER_PAGE * ROW_HEIGHT + 2;
        Button prev = Button.builder(Component.literal("上一页"), b -> {
            if (page > 0) {
                page--;
                rebuildWidgets();
            }
        }).bounds(left, pagerY, 54, 20).build();
        prev.active = this.page > 0;
        this.addRenderableWidget(prev);
        Button next = Button.builder(Component.literal("下一页"), b -> {
            if (page < maxPage()) {
                page++;
                rebuildWidgets();
            }
        }).bounds(left + PANEL_WIDTH - 54, pagerY, 54, 20).build();
        next.active = this.page < maxPage();
        this.addRenderableWidget(next);
        this.addRenderableWidget(Button.builder(Component.literal("关闭"), b -> this.onClose())
            .bounds(left + PANEL_WIDTH / 2 - 40, pagerY + 24, 80, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        int left = this.width / 2 - PANEL_WIDTH / 2;
        int centerX = this.width / 2;
        int top = topOf(this.height);
        graphics.drawCenteredString(this.font, this.title, centerX, top, COLOR_TITLE);
        int startY = top + 16;
        int start = this.page * ROWS_PER_PAGE;
        if (entries.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.literal("当前维度还没有伽马片区"), centerX, startY + 24, COLOR_MUTED);
        } else {
            for (int row = 0; row < ROWS_PER_PAGE; row++) {
                int idx = start + row;
                if (idx >= entries.size()) {
                    break;
                }
                ZoneEntry e = entries.get(idx);
                int dx = e.maxX() - e.minX() + 1;
                int dy = e.maxY() - e.minY() + 1;
                int dz = e.maxZ() - e.minZ() + 1;
                String line = e.displayName()
                    + "   伽马 " + GammaManager.formatGamma(e.gamma())
                    + "   " + GammaRegion.Shape.byOrdinal(e.shape()).label
                    + "   " + dx + "×" + dy + "×" + dz
                    + (e.fullHeight() ? "  全高" : "");
                graphics.drawString(this.font, line, left, startY + row * ROW_HEIGHT, COLOR_TEXT, true);
            }
        }
        int pagerY = startY + ROWS_PER_PAGE * ROW_HEIGHT + 2;
        graphics.drawCenteredString(this.font, Component.literal(this.page + 1 + " / " + (maxPage() + 1) + " 页 · 共 " + entries.size() + " 个"),
            centerX, pagerY + 6, COLOR_MUTED);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
