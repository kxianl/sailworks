package dev.sailworks.content.controller;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import dev.sailworks.index.SailworksBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Kinetic consumer and sail owner.
 *
 * <p>The shaft connects on {@link #FACING}. Positive RPM unfurls the sail,
 * negative RPM furls it; zero RPM holds the current unfurl value. Stress use is
 * Create's native {@code base impact * |RPM|}: this block only registers a
 * base impact, the kinetic network does the rest.
 */
public class SailControllerBlock extends DirectionalKineticBlock implements IBE<SailControllerBlockEntity> {

    public SailControllerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        // Only the facing side is a shaft connection. This keeps the controller
        // usable as a "mast head" without accidentally joining every adjacent
        // kinetic block on all six sides.
        return face == state.getValue(FACING);
    }

    /**
     * Shift-use with an empty hand claims nearby sail anchors. The controller
     * looks for anchors it does not own yet within {@code MAX_SPAN}, nearest
     * first, and reports how many it holds and the enclosed area.
     */
    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                            BlockHitResult hitResult) {
        if (player.isShiftKeyDown()
                && level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller) {
            if (!level.isClientSide) {
                int count = controller.bindAnchors();
                player.displayClientMessage(Component.translatable("sailworks.message.anchors_bound",
                        count, String.format("%.1f", controller.getSailArea())), true);
            }
            return InteractionResult.SUCCESS;
        }
        return super.useWithoutItem(state, level, pos, player, hitResult);
    }

    /**
     * M1 probe hook, kept out of the way on a stick: shift-use queues one impulse
     * so the sub-level coordinate frame and force units can be checked in game.
     * This has no gameplay role and goes away once thrust is calibrated.
     */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                           Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (stack.is(Items.STICK) && player.isShiftKeyDown()
                && level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller) {
            if (!level.isClientSide) {
                controller.queueProbeImpulse(10.0);
                player.displayClientMessage(Component.literal("Sailworks: probe impulse queued (10 N*s)"), true);
            }
            return ItemInteractionResult.SUCCESS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    @Override
    public Class<SailControllerBlockEntity> getBlockEntityClass() {
        return SailControllerBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends SailControllerBlockEntity> getBlockEntityType() {
        return SailworksBlockEntities.SAIL_CONTROLLER.get();
    }
}
