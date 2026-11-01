package dev.sailworks.index;

import dev.sailworks.Sailworks;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SailworksCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Sailworks.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.sailworks"))
                    .icon(() -> new ItemStack(SailworksItems.SAIL_CONTROLLER.get()))
                    .displayItems((params, output) -> {
                        output.accept(SailworksItems.SAIL_CONTROLLER.get());
                        output.accept(SailworksItems.SAIL_CONTROLLER_DECOR.get());
                        output.accept(SailworksItems.SAIL_MAST.get());
                        output.accept(SailworksItems.SAIL_ANCHOR.get());
                        output.accept(SailworksItems.SAIL_LINK.get());
                    })
                    .build());

    public static void register(IEventBus bus) {
        TABS.register(bus);
    }

    private SailworksCreativeTabs() {
    }
}
