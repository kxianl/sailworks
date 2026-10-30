package dev.sailworks.net;

import dev.sailworks.Sailworks;
import dev.sailworks.content.controller.SailControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Payload registration and the server half of the rigging screen.
 *
 * <p>There is no menu (and therefore no {@code MenuType}) here: the screen is
 * drawn entirely on the client and every change is a single fire-and-forget
 * packet. That keeps the server free of GUI state — the block entity already
 * syncs its own values to everyone watching, so the "reply" the client needs is
 * just the normal block update.
 */
@EventBusSubscriber(modid = Sailworks.MOD_ID)
public final class SailworksNetwork {

    /**
     * Squared reach allowed between player and controller, blocks squared
     * (8 blocks). The screen is opened by interacting with the block, so a
     * packet from further away is either lag or forgery; both are refused.
     */
    private static final double MAX_REACH_SQ = 64.0;

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        // Version string: bump it if the payload ever changes shape.
        event.registrar("1").playToServer(
                SailSettingsPayload.TYPE, SailSettingsPayload.STREAM_CODEC, SailworksNetwork::handleRigging);
    }

    private static void handleRigging(SailSettingsPayload payload, IPayloadContext context) {
        // Network handlers may run off-thread; touching a block entity from
        // there is a data race, so everything moves onto the main thread.
        context.enqueueWork(() -> applyRigging(context.player(), payload));
    }

    private static void applyRigging(Player player, SailSettingsPayload payload) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos pos = payload.pos();
        if (!level.isLoaded(pos)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller)) {
            return;
        }
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > MAX_REACH_SQ) {
            return;
        }
        controller.applyRigging(payload.cloth(), payload.thickness());
    }

    private SailworksNetwork() {
    }
}
