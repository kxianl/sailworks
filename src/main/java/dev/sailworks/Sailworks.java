package dev.sailworks;

import dev.sailworks.config.SailworksClientConfig;
import dev.sailworks.config.SailworksConfig;
import dev.sailworks.index.SailworksBlockEntities;
import dev.sailworks.index.SailworksBlocks;
import dev.sailworks.index.SailworksCreativeTabs;
import dev.sailworks.index.SailworksItems;
import dev.sailworks.index.SailworksStress;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

/**
 * Entry point. Keep this class free of feature logic: registration lives in
 * {@code index}, gameplay in {@code content}, client-only code in {@code client}.
 */
@Mod(Sailworks.MOD_ID)
public final class Sailworks {

    public static final String MOD_ID = "sailworks";

    public Sailworks(IEventBus modBus, ModContainer container) {
        SailworksBlocks.register(modBus);
        SailworksBlockEntities.register(modBus);
        SailworksItems.register(modBus);
        SailworksCreativeTabs.register(modBus);
        SailworksStress.register(modBus);

        // Server-side gameplay settings. Rendering must never depend on these
        // without a client-side fallback, because SERVER configs are not synced.
        container.registerConfig(ModConfig.Type.SERVER, SailworksConfig.SPEC);
        // Purely visual settings. Safe to differ per client: the geometry the
        // server reasons about (area, unfurl) is not affected by any of them.
        container.registerConfig(ModConfig.Type.CLIENT, SailworksClientConfig.SPEC);
    }
}
