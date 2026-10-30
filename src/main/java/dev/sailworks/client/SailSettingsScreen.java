package dev.sailworks.client;

import dev.sailworks.content.controller.SailControllerBlockEntity;
import dev.sailworks.net.SailSettingsPayload;
import dev.sailworks.sail.SailGeometry;
import dev.sailworks.sail.SailMesh;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The rigging screen: two values, cloth and thickness.
 *
 * <p>Why a hand-rolled screen and not Create's value-setting widget: the widget
 * lives in Create's client packages, which are not part of its public API and
 * change between versions. Two rows and a scroll wheel are ours, cannot break
 * when Create updates, and stay readable.
 *
 * <p>The panel is deliberately small and drawn without a background, and the
 * game is not paused ({@link #isPauseScreen()}). You open this to look at the
 * sail, so covering the screen with dirt to change a number would defeat it.
 *
 * <p>Every change is sent immediately. The server clamps and echoes the value
 * back through the block entity's normal update packet, so what you see after a
 * scroll is what the server stored, not what the client hoped for.
 */
public class SailSettingsScreen extends Screen {

    private static final int PANEL_WIDTH = 220;
    private static final int PANEL_HEIGHT = 104;

    /** Top of the first row, from the panel's top edge. */
    private static final int ROW_TOP = 26;
    private static final int ROW_HEIGHT = 22;

    /** How far from the panel edge the row text starts. */
    private static final int PADDING = 10;

    private static final int BACKDROP = 0xC0101010;
    private static final int TRACK = 0xFF2A2A2A;
    private static final int TEXT = 0xFFB0B0B0;
    private static final int TEXT_ACTIVE = 0xFFFFD45E;
    private static final int FILL = 0xFF7A5C2E;
    private static final int FILL_ACTIVE = 0xFFFFD45E;

    private static final int ROW_CLOTH = 0;
    private static final int ROW_THICKNESS = 1;
    private static final int ROWS = 2;

    /** Fine steps; shift multiplies them by {@link #COARSE}. */
    private static final double CLOTH_STEP = 0.05;
    private static final double THICKNESS_STEP = 0.0025;
    private static final double COARSE = 4.0;

    private final BlockPos pos;
    private float cloth;
    private float thickness;

    /** Row under the mouse last frame, or -1. */
    private int hoveredRow = -1;

    public SailSettingsScreen(SailControllerBlockEntity controller) {
        super(Component.translatable("sailworks.screen.rigging.title"));
        this.pos = controller.getBlockPos();
        this.cloth = controller.getCloth();
        this.thickness = controller.getHalfThickness();
    }

    /** Tuning a sail is something you do while watching it move. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // No super.render(): its background would hide the sail we are tuning.
        int x = panelX();
        int y = panelY();
        graphics.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, BACKDROP);
        graphics.drawCenteredString(font, title, x + PANEL_WIDTH / 2, y + 8, 0xFFFFFFFF);

        hoveredRow = rowAt(mouseX, mouseY);

        drawRow(graphics, ROW_CLOTH,
                Component.translatable("sailworks.screen.rigging.cloth").getString(),
                Math.round(cloth * 100.0f) + "%",
                (cloth - SailGeometry.MIN_CLOTH) / (SailGeometry.MAX_CLOTH - SailGeometry.MIN_CLOTH));
        drawRow(graphics, ROW_THICKNESS,
                Component.translatable("sailworks.screen.rigging.thickness").getString(),
                Component.translatable("sailworks.screen.rigging.thickness_value",
                        String.format("%.3f", thickness)).getString(),
                (thickness - SailMesh.MIN_HALF_THICKNESS) / (SailMesh.MAX_HALF_THICKNESS - SailMesh.MIN_HALF_THICKNESS));

        Component hint = Component.translatable("sailworks.screen.rigging.hint");
        graphics.drawCenteredString(font, hint, x + PANEL_WIDTH / 2, y + PANEL_HEIGHT - 14, 0xFF707070);
    }

    private void drawRow(GuiGraphics graphics, int row, String label, String value, double fraction) {
        int x = panelX() + PADDING;
        int y = panelY() + ROW_TOP + row * ROW_HEIGHT;
        int width = PANEL_WIDTH - 2 * PADDING;
        boolean active = hoveredRow == row;
        int colour = active ? TEXT_ACTIVE : TEXT;

        graphics.drawString(font, label, x, y, colour, false);
        graphics.drawString(font, value, x + width - font.width(value), y, colour, false);

        int barY = y + 11;
        graphics.fill(x, barY, x + width, barY + 3, TRACK);
        int filled = (int) Math.round(width * Mth.clamp(fraction, 0.0, 1.0));
        graphics.fill(x, barY, x + filled, barY + 3, active ? FILL_ACTIVE : FILL);
    }

    private int panelX() {
        return (width - PANEL_WIDTH) / 2;
    }

    private int panelY() {
        return height - PANEL_HEIGHT - 24;
    }

    /** Which row the given screen point is on, or -1. */
    private int rowAt(double mouseX, double mouseY) {
        int x = panelX();
        if (mouseX < x || mouseX > x + PANEL_WIDTH) {
            return -1;
        }
        for (int row = 0; row < ROWS; row++) {
            int top = panelY() + ROW_TOP + row * ROW_HEIGHT - 4;
            if (mouseY >= top && mouseY < top + ROW_HEIGHT) {
                return row;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // Input
    // ------------------------------------------------------------------

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int row = rowAt(mouseX, mouseY);
        if (row < 0 || scrollY == 0.0) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        adjust(row, Math.signum(scrollY));
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int row = rowAt(mouseX, mouseY);
        if (row >= 0 && (button == 0 || button == 1)) {
            adjust(row, button == 0 ? 1.0 : -1.0);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void adjust(int row, double direction) {
        double coarse = hasShiftDown() ? COARSE : 1.0;
        if (row == ROW_CLOTH) {
            cloth = step(cloth, direction * CLOTH_STEP * coarse,
                    SailGeometry.MIN_CLOTH, SailGeometry.MAX_CLOTH);
        } else {
            thickness = step(thickness, direction * THICKNESS_STEP * coarse,
                    SailMesh.MIN_HALF_THICKNESS, SailMesh.MAX_HALF_THICKNESS);
        }
        send();
    }

    /**
     * Moves a float by {@code delta}, snapped to the step grid so repeated small
     * adjustments cannot drift into values like 1.1000001.
     */
    private static float step(float value, double delta, double min, double max) {
        double moved = Mth.clamp(value + delta, min, max);
        // Sub-milli-block precision is below anything the mesh can show.
        double snapped = Math.round(moved * 1000.0) / 1000.0;
        return (float) Mth.clamp(snapped, min, max);
    }

    private void send() {
        PacketDistributor.sendToServer(new SailSettingsPayload(pos, cloth, thickness));
    }
}
