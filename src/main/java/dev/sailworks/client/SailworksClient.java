package dev.sailworks.client;

import dev.sailworks.Sailworks;
import dev.sailworks.index.SailworksBlockEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = Sailworks.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SailworksClient {

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(SailworksBlockEntities.SAIL_CONTROLLER.get(),
                SailControllerRenderer::new);
    }

    private SailworksClient() {
    }
}
