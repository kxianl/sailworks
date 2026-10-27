package dev.sailworks.index;

import dev.sailworks.Sailworks;
import net.minecraft.world.item.BlockItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SailworksItems {

    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(Sailworks.MOD_ID);

    public static final DeferredItem<BlockItem> SAIL_ANCHOR =
            ITEMS.registerSimpleBlockItem(SailworksBlocks.SAIL_ANCHOR);

    public static final DeferredItem<BlockItem> SAIL_CONTROLLER =
            ITEMS.registerSimpleBlockItem(SailworksBlocks.SAIL_CONTROLLER);

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }

    private SailworksItems() {
    }
}
