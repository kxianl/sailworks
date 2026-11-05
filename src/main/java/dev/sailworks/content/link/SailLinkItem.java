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
 * Binds sail anchors and the two mast heads to a controller by hand, the way
 * Create's stock link binds inventories to a stock ticker.
 *
 * <p>Flow:
 * <ol>
 *   <li>right-click anchors to toggle them in the link's selection;</li>
 *   <li>right-click two mast heads — the yard is the line between them;</li>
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
    private static final String TAG_MASTS = "Masts";

    /** Single-mast tag written by versions before the yard took two blocks. */
    private static final String TAG_LEGACY_MAST = "Mast";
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

        // Both controller variants accept a sail: the decorative one is a
        // different block with the same block entity, so this must not test the
        // powered block's identity alone.
        if (SailworksBlocks.isController(level.getBlockState(pos))) {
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
     * <p>The masts are bound first so that the axis, the anchor projection and
     * therefore the area reported in the message are all measured against the
     * final yard line.
     */
    private static void useOnController(Level level, Player player, ItemStack stack,
                                        SailControllerBlockEntity controller) {
        if (player.isShiftKeyDown()) {
            controller.unbindAll();
            player.displayClientMessage(Component.translatable("sailworks.message.unbound"), true);
            return;
        }

        List<BlockPos> selected = selection(stack);
        List<BlockPos> masts = mastSelection(stack);
        if (selected.isEmpty() && masts.isEmpty()) {
            player.displayClientMessage(Component.translatable("sailworks.message.status",
                    controller.getAnchorCount(), String.format("%.1f", controller.getSailArea())), true);
            return;
        }

        int boundMasts = masts.isEmpty() ? controller.getMasts().size() : controller.bindMasts(masts);
        int before = controller.getAnchorCount();
        int bound = before;
        SailControllerBlockEntity.BindReport report = SailControllerBlockEntity.BindReport.EMPTY;
        if (!selected.isEmpty()) {
            bound = controller.bindAnchors(selected);
            // Read immediately: the next bind overwrites it, and it belongs to
            // this interaction only.
            report = controller.getLastBindReport();
        }
        clearSelection(stack);

        // One message, not two: the action bar would overwrite the first.
        // Every skipped anchor has a reason, and the reason is what tells the
        // player what to do next (move closer, drop a duplicate, split the sail,
        // or that the controller is already full). Say all of them rather than
        // dropping the selection silently.
        MutableComponent message = Component.translatable("sailworks.message.link_bound", bound,
                String.format("%.1f", controller.getSailArea()));
        if (report.skipped() > 0) {
            message.append(Component.translatable("sailworks.message.link_skipped", report.skipped()));
            appendReason(message, "sailworks.message.skip_not_anchor", report.notAnchor());
            appendReason(message, "sailworks.message.skip_duplicate", report.duplicate());
            appendReason(message, "sailworks.message.skip_far", report.far());
            appendReason(message, "sailworks.message.skip_area", report.area());
            appendReason(message, "sailworks.message.skip_full", report.full());
        }
        message.append(Component.translatable("sailworks.message.link_mast", boundMasts,
                SailControllerBlockEntity.MAST_SLOTS));
        player.displayClientMessage(message, true);
        level.playSound(null, controller.getBlockPos(), SoundEvents.ITEM_FRAME_ADD_ITEM,
                SoundSource.PLAYERS, 0.7f, 1.0f);
    }

    /**
     * Appends one skip reason, but only when it happened.
     *
     * <p>Each reason is its own parenthetical rather than one joined sentence:
     * the separators and word order differ per language, and a component per
     * reason keeps every language in charge of its own punctuation.
     */
    private static void appendReason(MutableComponent message, String key, int count) {
        if (count > 0) {
            message.append(Component.translatable(key, count));
        }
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
     * Toggles one mast head in the link's selection.
     *
     * <p>A sail takes exactly {@link SailControllerBlockEntity#MAST_SLOTS} mast
     * heads, so a third one is refused rather than silently replacing one of
     * the first two: which end of the yard the player meant is not something
     * the link can guess. Right-clicking a selected mast again drops it.
     * Anchors are kept either way.
     */
    private static void toggleMast(Level level, Player player, ItemStack stack, BlockPos pos) {
        String dimension = level.dimension().location().toString();
        boolean sameLevel = dimension.equals(dimensionOf(stack));
        List<BlockPos> anchors = sameLevel ? selection(stack) : List.of();
        List<BlockPos> masts = sameLevel ? new ArrayList<>(mastSelection(stack)) : new ArrayList<>();

        BlockPos mast = pos.immutable();
        String message;
        if (masts.remove(mast)) {
            message = "sailworks.message.mast_cleared";
        } else if (masts.size() >= SailControllerBlockEntity.MAST_SLOTS) {
            message = "sailworks.message.mast_full";
        } else {
            masts.add(mast);
            message = "sailworks.message.mast_selected";
        }
        store(stack, anchors, masts, dimension);

        player.displayClientMessage(Component.translatable(message, masts.size(),
                SailControllerBlockEntity.MAST_SLOTS), true);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.PLAYERS, 0.6f, 1.2f);
    }

    private static List<BlockPos> selection(ItemStack stack) {
        return readPositions(tag(stack), TAG_ANCHORS, Integer.MAX_VALUE);
    }

    private static List<BlockPos> mastSelection(ItemStack stack) {
        CompoundTag tag = tag(stack);
        List<BlockPos> masts = readPositions(tag, TAG_MASTS, SailControllerBlockEntity.MAST_SLOTS);
        if (masts.isEmpty() && tag.contains(TAG_LEGACY_MAST)) {
            masts.add(BlockPos.of(tag.getLong(TAG_LEGACY_MAST)));
        }
        return masts;
    }

    private static List<BlockPos> readPositions(CompoundTag tag, String key, int limit) {
        ListTag list = tag.getList(key, Tag.TAG_LONG);
        List<BlockPos> positions = new ArrayList<>(Math.min(list.size(), limit));
        for (int i = 0; i < list.size() && positions.size() < limit; i++) {
            positions.add(BlockPos.of(((LongTag) list.get(i)).getAsLong()));
        }
        return positions;
    }

    private static String dimensionOf(ItemStack stack) {
        return tag(stack).getString(TAG_DIMENSION);
    }

    private static void store(ItemStack stack, List<BlockPos> anchors, List<BlockPos> masts,
                              String dimension) {
        CompoundTag tag = tag(stack);
        tag.put(TAG_ANCHORS, writePositions(anchors));
        tag.put(TAG_MASTS, writePositions(masts));
        tag.remove(TAG_LEGACY_MAST);
        tag.putString(TAG_DIMENSION, dimension);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    private static ListTag writePositions(List<BlockPos> positions) {
        ListTag list = new ListTag();
        for (BlockPos pos : positions) {
            list.add(LongTag.valueOf(pos.asLong()));
        }
        return list;
    }

    private static void clearSelection(ItemStack stack) {
        CompoundTag tag = tag(stack);
        tag.remove(TAG_ANCHORS);
        tag.remove(TAG_MASTS);
        tag.remove(TAG_LEGACY_MAST);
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
        List<BlockPos> masts = mastSelection(stack);
        if (!masts.isEmpty()) {
            tooltip.add(Component.translatable("sailworks.tooltip.link_mast", masts.size(),
                    SailControllerBlockEntity.MAST_SLOTS).withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("sailworks.tooltip.link_usage")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
