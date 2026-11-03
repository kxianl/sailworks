package dev.sailworks.content.controller;

import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import dev.sailworks.client.ClientHooks;
import dev.sailworks.index.SailworksBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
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
 *
 * <p>{@link #FACING} also points the sail: whichever way the controller faces
 * is the way the cloth bellies and the way it pushes. That is the one thing a
 * player can rotate after the rig is built, so it is what an arrow on the block
 * would mean.
 *
 * <p>Anchors are bound with the sail link, not by this block. The only
 * empty-hand interactions left are the rigging screen (plain use) and clearing
 * the bindings (shift-use), which are there so a controller can be tuned and
 * reset without fishing the link out of a chest.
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
        // Both ends of the rotation axis connect, the way every Create machine
        // behaves, so a drive line can come in from either side of the mast.
        // The four radial faces stay inert: the block is a mast head, not a
        // hub that joins everything touching it.
        return face.getAxis() == state.getValue(FACING).getAxis();
    }

    /**
     * Plain use opens the rigging screen, shift-use clears every binding.
     *
     * <p>The screen is client-only and the unbind is server-only, so the two
     * branches run on different sides of the same call; both return success so
     * the other hand's item does not also fire.
     *
     * <p>An empty hand is required. The block sees this call before the held
     * item gets its {@code useOn}, and consuming here would stop the sail link
     * from ever binding to a controller.
     */
    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                            BlockHitResult hitResult) {
        if (!player.getMainHandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!(level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller)) {
            return super.useWithoutItem(state, level, pos, player, hitResult);
        }

        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                controller.unbindAll();
                player.displayClientMessage(Component.translatable("sailworks.message.unbound"), true);
            }
            return InteractionResult.SUCCESS;
        }

        if (level.isClientSide) {
            // Guarded by isClientSide on purpose: ClientHooks is a client-only
            // class and must never be loaded on a dedicated server.
            ClientHooks.openRigging(pos);
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * Item interactions, in priority order:
     * <ol>
     *   <li>any dye recolours the cloth;</li>
     *   <li>a banner copies its base colour and pattern layers onto the cloth;</li>
     *   <li>the M1 probe hook, kept out of the way on a stick.</li>
     * </ol>
     *
     * <p>{@link DyeColor#getColor(ItemStack)} is the canonical way to ask "is this
     * a dye, and which one"; it returns null for everything else, so it cannot
     * swallow unrelated items. Dyeing does not require bound anchors — a furled
     * sail can be coloured before the anchors go up.
     *
     * <p>The base colour follows the banner, so the result looks like the banner
     * stretched onto the sail: a white banner with a red cross gives white cloth
     * with a red cross. A plain banner (no pattern layers) still repaints the
     * cloth in its own colour and clears the pattern, which is the only way to
     * get back to plain cloth without breaking the controller. The banner is not
     * consumed: it is being used as a stamp, not as material, and a player
     * copying a pattern should not have to craft a second banner to adjust the
     * sail again.
     */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                           Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (!(level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
        }

        DyeColor color = DyeColor.getColor(stack);
        if (color != null) {
            if (!level.isClientSide) {
                controller.setDyeColor(color);
                if (!player.isCreative()) {
                    stack.shrink(1);
                }
                level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1.0f, 1.0f);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        // Banner patterns are a data component, so this works for every banner
        // colour and for patterns added by datapacks: the item does not have to
        // be matched against a list. The whole banner is stamped, base colour
        // included: the banner's colour comes from the item (and ultimately the
        // wool it was crafted from), not from a data component, so it has to be
        // read here rather than copied with the layers.
        if (stack.getItem() instanceof BannerItem banner) {
            BannerPatternLayers patterns = stack.getOrDefault(DataComponents.BANNER_PATTERNS,
                    BannerPatternLayers.EMPTY);
            if (!level.isClientSide) {
                controller.setDyeColor(banner.getColor());
                controller.setBannerPatterns(patterns);
                boolean cleared = patterns.layers().isEmpty();
                player.displayClientMessage(cleared
                        ? Component.translatable("sailworks.message.banner_cleared")
                        : Component.translatable("sailworks.message.banner_applied", patterns.layers().size()),
                        true);
                level.playSound(null, pos,
                        cleared ? SoundEvents.ITEM_FRAME_REMOVE_ITEM : SoundEvents.ITEM_FRAME_ADD_ITEM,
                        SoundSource.BLOCKS, 0.7f, 1.1f);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        if (acceptsProbe() && stack.is(Items.STICK) && player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                controller.queueProbeImpulse(10.0);
                player.displayClientMessage(Component.literal("Sailworks: probe impulse queued (10 N*s)"), true);
            }
            return ItemInteractionResult.SUCCESS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    /**
     * Whether the shift-stick M1 probe applies to this block.
     *
     * <p>The decorative controller has no force to probe, so it overrides this
     * to false rather than letting the block promise an impulse that the block
     * entity will silently drop.
     */
    protected boolean acceptsProbe() {
        return true;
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
