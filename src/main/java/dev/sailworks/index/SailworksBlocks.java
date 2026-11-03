package dev.sailworks.index;

import dev.sailworks.Sailworks;
import dev.sailworks.content.anchor.SailAnchorBlock;
import dev.sailworks.content.controller.SailControllerBlock;
import dev.sailworks.content.controller.SailDecorControllerBlock;
import dev.sailworks.content.mast.SailMastBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class SailworksBlocks {

    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(Sailworks.MOD_ID);

    /**
     * Structural support point. Defines one vertex of the sail polygon.
     * No block entity: all sail state lives on the controller.
     */
    public static final DeferredBlock<SailAnchorBlock> SAIL_ANCHOR = BLOCKS.register(
            "sail_anchor",
            () -> new SailAnchorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(2.0f)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()));

    /**
     * Mast head: the point the sail hangs from and furls towards.
     * No block entity: all sail state lives on the controller.
     */
    public static final DeferredBlock<SailMastBlock> SAIL_MAST = BLOCKS.register(
            "sail_mast",
            () -> new SailMastBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f)
                    .sound(SoundType.WOOD)
                    .requiresCorrectToolForDrops()));

    /**
     * Kinetic consumer: the only block that stores unfurl state and applies
     * thrust. The shaft connects on {@code FACING}.
     */
    public static final DeferredBlock<SailControllerBlock> SAIL_CONTROLLER = BLOCKS.register(
            "sail_controller",
            () -> new SailControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()
                    .requiresCorrectToolForDrops()));

    /**
     * Decoration-only controller: same rig, same state and same renderer, but no
     * shaft face and no thrust. See {@link SailDecorControllerBlock}.
     */
    public static final DeferredBlock<SailDecorControllerBlock> SAIL_CONTROLLER_DECOR = BLOCKS.register(
            "sail_controller_decor",
            () -> new SailDecorControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(2.0f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()
                    .requiresCorrectToolForDrops()));

    /**
     * True for either controller variant: the powered one and the decorative
     * one.
     *
     * <p>They are different blocks sharing one block entity type, so any code
     * that recognises "a controller you can bind a sail to" has to test both.
     * Routing that test through this method means a future third variant only
     * has to be added here; checking {@code SAIL_CONTROLLER} directly in the
     * sail link is exactly how the decorative controller ended up not
     * accepting a sail at all.
     */
    public static boolean isController(BlockState state) {
        return state.is(SAIL_CONTROLLER.get()) || state.is(SAIL_CONTROLLER_DECOR.get());
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    private SailworksBlocks() {
    }
}
