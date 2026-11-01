package dev.sailworks.index;

import dev.sailworks.Sailworks;
import dev.sailworks.content.link.SailLinkItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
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

    public static final DeferredItem<BlockItem> SAIL_CONTROLLER_DECOR =
            ITEMS.registerSimpleBlockItem(SailworksBlocks.SAIL_CONTROLLER_DECOR);

    public static final DeferredItem<BlockItem> SAIL_MAST =
            ITEMS.registerSimpleBlockItem(SailworksBlocks.SAIL_MAST);

    /**
     * One link per player is the intended flow (select, then commit), and the
     * selection is stack state, so a single non-stackable item is correct
     * rather than limiting.
     */
    public static final DeferredItem<SailLinkItem> SAIL_LINK = ITEMS.register(
            "sail_link",
            () -> new SailLinkItem(new Item.Properties().stacksTo(1)));

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }

    private SailworksItems() {
    }
}
