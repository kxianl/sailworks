package dev.sailworks.content.link;

import dev.sailworks.content.controller.SailControllerBlockEntity;
import dev.sailworks.index.SailworksBlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * Binds sail anchors and a mast head to a controller by hand, the way Create's
 * stock link binds inventories to a stock ticker.
 *
 * <p>Flow:
 * <ol>
 *   <li>right-click anchors to toggle them in the link's selection;</li>
 *   <li>optionally right-click one mast head to carry it along;</li>
 *   <li>right-click the controller to hand the selection over;</li>
 *   <li>shift-right-click the controller to clear every binding it has.</li>
 * </ol>
 *
 * <p>A plain right-click on a controller with an empty selection prints the
 * controller's status instead, so the link doubles as an inspection tool.
 *
 * <p>The selection lives on the stack ({@link DataComponents#CUSTOM_DATA}), not
 * in a static map: it survives dropping the link in a chest and cannot leak
 * between players. The dimension is stored with it so a selection made in one
 * world does not silently apply in another.
 */
public class SailLinkItem extends Item {

    private static final String TAG_ANCHORS = "Anchors";
    private static final String TAG_MAST = "Mast";
    private static final String TAG_DIMENSION = "Dimension";

    public SailLinkItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();

        if (level.getBlockState(pos).is(SailworksBlocks.SAIL_ANCHOR.get())) {
            if (player != null && !level.isClientSide) {
                toggleAnchor(level, player, stack, pos);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockState(pos).is(SailworksBlocks.SAIL_MAST.get())) {
            if (player != null && !level.isClientSide) {
                toggleMast(level, player, stack, pos);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        if (level.getBlockState(pos).is(SailworksBlocks.SAIL_CONTROLLER.get())) {
            if (player != null && !level.isClientSide
                    && level.getBlockEntity(pos) instanceof SailControllerBlockEntity controller) {
                useOnController(level, player, stack, controller);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        return InteractionResult.PASS;
    }

    /**
     * Commits whatever the link carries to a controller.
     *
     * <p>The mast is bound first so that the anchor projection, and therefore
     * the area reported in the message, is already measured from the final
     * yard line.
     */
    private static void useOnController(Level level, Player player, ItemStack stack,
                                        SailControllerBlockEntity controller) {
        if (player.isShiftKeyDown()) {
            controller.unbindAll();
            player.displayClientMessage(Component.translatable("sailworks.message.unbound"), true);
            return;
        }

        List<BlockPos> selected = selection(stack);
        BlockPos mast = mastSelection(stack);
        if (selected.isEmpty() && mast == null) {
            player.displayClientMessage(Component.translatable("sailworks.message.status",
                    controller.getAnchorCount(), String.format("%.1f", controller.getSailArea())), true);
            return;
        }

        boolean mastBound = mast != null && controller.bindMast(mast);
        int before = controller.getAnchorCount();
        int bound = selected.isEmpty() ? before : controller.bindAnchors(selected);
        int added = bound - before;
        int skipped = selected.size() - added;
        clearSelection(stack);

        // One message, not two: the action bar would overwrite the first.
        // Skipped anchors were not anchors in this controller's space, were
        // further than maxSpan, or were already bound; say so rather than
        // dropping them silently.
        MutableComponent message = Component.translatable("sailworks.message.link_bound", bound,
                String.format("%.1f", controller.getSailArea()));
        if (skipped > 0) {
            message.append(Component.translatable("sailworks.message.link_skipped", skipped));
        }
        if (mastBound) {
            message.append(Component.translatable("sailworks.message.link_mast"));
        }
        player.displayClientMessage(message, true);
        level.playSound(null, controller.getBlockPos(), SoundEvents.ITEM_FRAME_ADD_ITEM,
                SoundSource.PLAYERS, 0.7f, 1.0f);
    }

    /** Toggles one anchor in the selection, resetting it if it came from another level. */
    private static void toggleAnchor(Level level, Player player, ItemStack stack, BlockPos pos) {
        String dimension = level.dimension().location().toString();
        List<BlockPos> selected = dimension.equals(dimensionOf(stack)) ? new ArrayList<>(selection(stack))
                : new ArrayList<>();

        BlockPos anchor = pos.immutable();
        if (!selected.remove(anchor)) {
            selected.add(anchor);
        }
        store(stack, selected, mastSelection(stack), dimension);

        player.displayClientMessage(Component.translatable("sailworks.message.link_selected",
                selected.size()), true);
        // Same cue as an item frame, which is the vanilla "that got attached"
        // sound and reads clearly over machine noise.
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.PLAYERS, 0.6f, 1.5f);
    }

    /**
     * Toggles the mast head carried by the link.
     *
     * <p>A controller has exactly one mast, so a second right-click replaces
     * the first; right-clicking the same mast again drops it. Anchors are kept,
     * because a player who changes their mind about the mast has not changed
     * their mind about the sail.
     */
    private static void toggleMast(Level level, Player player, ItemStack stack, BlockPos pos) {
        String dimension = level.dimension().location().toString();
        boolean sameLevel = dimension.equals(dimensionOf(stack));
        List<BlockPos> anchors = sameLevel ? selection(stack) : List.of();
        BlockPos current = sameLevel ? mastSelection(stack) : null;

        BlockPos selected = pos.immutable().equals(current) ? null : pos.immutable();
        store(stack, anchors, selected, dimension);

        player.displayClientMessage(Component.translatable(
                selected == null ? "sailworks.message.mast_cleared" : "sailworks.message.mast_selected"), true);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.PLAYERS, 0.6f, 1.2f);
    }

    private static List<BlockPos> selection(ItemStack stack) {
        ListTag list = tag(stack).getList(TAG_ANCHORS, Tag.TAG_LONG);
        List<BlockPos> anchors = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            anchors.add(BlockPos.of(((LongTag) list.get(i)).getAsLong()));
        }
        return anchors;
    }

    private static BlockPos mastSelection(ItemStack stack) {
        CompoundTag tag = tag(stack);
        return tag.contains(TAG_MAST) ? BlockPos.of(tag.getLong(TAG_MAST)) : null;
    }

    private static String dimensionOf(ItemStack stack) {
        return tag(stack).getString(TAG_DIMENSION);
    }

    private static void store(ItemStack stack, List<BlockPos> anchors, BlockPos mast, String dimension) {
        CompoundTag tag = tag(stack);
        ListTag list = new ListTag();
        for (BlockPos anchor : anchors) {
            list.add(LongTag.valueOf(anchor.asLong()));
        }
        tag.put(TAG_ANCHORS, list);
        if (mast != null) {
            tag.putLong(TAG_MAST, mast.asLong());
        } else {
            tag.remove(TAG_MAST);
        }
        tag.putString(TAG_DIMENSION, dimension);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static void clearSelection(ItemStack stack) {
        CompoundTag tag = tag(stack);
        tag.remove(TAG_ANCHORS);
        tag.remove(TAG_MAST);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    /** A copy, so mutations never write through to the component in place. */
    private static CompoundTag tag(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("sailworks.tooltip.link_selected", selection(stack).size())
                .withStyle(ChatFormatting.GRAY));
        if (mastSelection(stack) != null) {
            tooltip.add(Component.translatable("sailworks.tooltip.link_mast")
                    .withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("sailworks.tooltip.link_usage")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
