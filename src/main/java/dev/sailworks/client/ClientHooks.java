package dev.sailworks.client;

import dev.sailworks.content.controller.SailControllerBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Client-only entry points called from common code.
 *
 * <p>The controller block is common code and cannot reference
 * {@link SailSettingsScreen} directly without dragging client classes onto a
 * dedicated server's class path. Every call site here is already inside an
 * {@code level.isClientSide} branch, so the class is only loaded on a client.
 * That is the whole reason this two-line class exists.
 */
public final class ClientHooks {

    /** Opens the rigging screen for the controller at {@code pos}, if it exists. */
    public static void openRigging(BlockPos pos) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        if (minecraft.level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller) {
            minecraft.setScreen(new SailSettingsScreen(controller));
        }
    }

    private ClientHooks() {
    }
}
