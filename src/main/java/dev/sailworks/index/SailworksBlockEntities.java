package dev.sailworks.index;

import dev.sailworks.Sailworks;
import dev.sailworks.content.controller.SailControllerBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SailworksBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Sailworks.MOD_ID);

    /**
     * The supplier is deferred, so reading {@code SAIL_CONTROLLER.get()} inside
     * it is safe: it only runs when a block entity is instantiated, after the
     * type has been registered.
     *
     * <p>The factory body lives in a method rather than the field initialiser:
     * javac rejects a simple-name reference to a field inside that field's own
     * initialiser even when it is wrapped in a lambda.
     */
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SailControllerBlockEntity>> SAIL_CONTROLLER =
            BLOCK_ENTITIES.register("sail_controller", SailworksBlockEntities::createControllerType);

    private static BlockEntityType<SailControllerBlockEntity> createControllerType() {
        // One type for both variants: the decorative controller is the same
        // block entity with every kinetic path short-circuited (see
        // SailControllerBlockEntity#isDecorative). Registering it here is what
        // lets the decor block have a block entity and the same renderer.
        return BlockEntityType.Builder
                .of((pos, state) -> new SailControllerBlockEntity(SAIL_CONTROLLER.get(), pos, state),
                        SailworksBlocks.SAIL_CONTROLLER.get(),
                        SailworksBlocks.SAIL_CONTROLLER_DECOR.get())
                .build(null);
    }

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
    }

    private SailworksBlockEntities() {
    }
}
