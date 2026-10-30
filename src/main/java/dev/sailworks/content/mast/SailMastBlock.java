package dev.sailworks.content.mast;

import net.minecraft.world.level.block.Block;

/**
 * One end of the yard: a sail hangs from the line between two mast heads and
 * furls back onto it.
 *
 * <p>Like an anchor, this block is stateless. Which controller owns it, and
 * whether it is owned at all, is stored on the controller, so breaking the mast
 * leaves no stale references in the world.
 *
 * <p>Why a separate block rather than "the controller is the yard": a mast in a
 * real rig is a pole, and the yard crosses it high above the deck. Tying the
 * yard to the controller forced the controller to sit at the top of the sail,
 * which is exactly where a kinetic input is hardest to route. With mast heads
 * the spar can be anywhere, and the controller can be bolted to the deck.
 *
 * <p>Why two of them: a yard is a segment, and two points define it. That single
 * fact replaces every inference the mod used to make about where a sail is —
 * the furling axis, the plane the cloth hangs in and the top edge of the cloth
 * all come from these two blocks, so a rig built at any angle works without the
 * player having to line the controller up with anything.
 *
 * <p>The block deliberately has no kinetic connection and no facing: it
 * contributes only a position. Rotation still arrives at the controller, which
 * is what decides how fast the sail runs out and hauls in.
 */
public class SailMastBlock extends Block {

    public SailMastBlock(Properties properties) {
        super(properties);
    }
}
