package dev.sailworks.index;

import com.simibubi.create.api.stress.BlockStressValues;
import dev.sailworks.config.SailworksConfig;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * Publishes the controller's kinetic load to Create.
 *
 * <p>Create asks a consumer for its <em>impact</em> and then charges
 * {@code impact * |RPM|} stress units for it, so the rotation speed that furls
 * the sail also drives its stress cost, exactly like every other Create machine.
 *
 * <p>The value registered here is the per-block-area factor. The block entity
 * overrides {@code calculateStressApplied()} to multiply it by the real sail area;
 * the registry entry exists so other mods' tooltips and mass checks that
 * read {@link BlockStressValues} see a sane number instead of "no data".
 */
public final class SailworksStress {

    private SailworksStress() {
    }

    public static void register(IEventBus modBus) {
        // Common setup rather than construction: Create builds its registries
        // during its own construction, and NeoForge only guarantees that all
        // mods finished constructing by the time this listener runs.
        modBus.addListener(SailworksStress::onCommonSetup);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> BlockStressValues.IMPACTS.register(
                SailworksBlocks.SAIL_CONTROLLER.get(),
                () -> SailworksConfig.STRESS_IMPACT_PER_BLOCK_AREA.get()));
    }
}
