package dev.sailworks.content.mast;

import net.minecraft.world.level.block.Block;

/**
 * The mast head: the point a sail hangs from and furls towards.
 *
 * <p>Like an anchor, this block is stateless. Which controller owns it, and
 * whether it is owned at all, is stored on the controller, so breaking the mast
 * leaves no stale references in the world.
 *
 * <p>Why a separate block rather than "the controller is the yard": a mast in
 * a real rig is a pole, and the yard crosses it high above the deck. Tying the
 * yard to the controller forced the controller to sit at the top of the sail,
 * which is exactly where a kinetic input is hardest to route. With a mast head
 * the yard can be anywhere, and the controller can be bolted to the deck.
 *
 * <p>The block deliberately has no kinetic connection and no facing: it
 * contributes only a position. The yard's direction still comes from the
 * controller's shaft, because that is what the furling rotation turns about.
 */
public class SailMastBlock extends Block {

    public SailMastBlock(Properties properties) {
        super(properties);
    }
}
