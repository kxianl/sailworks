package dev.sailworks.content.anchor;

import net.minecraft.world.level.block.Block;

/**
 * A single vertex of the sail polygon.
 *
 * <p>Anchors are intentionally state-free: which controller owns an anchor is
 * stored on the controller, so breaking a controller never leaves stale state
 * inside the world. The block exists to give players a physical, placeable
 * reference point and to bound the sail area.
 */
public class SailAnchorBlock extends Block {

    public SailAnchorBlock(Properties properties) {
        super(properties);
    }
}
