package dev.sailworks.content.controller;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Decorative sail controller: the same rig, with no kinetic input and no thrust.
 *
 * <p>It exists so a ship can carry a sail that is pure scenery — a sail on a
 * model, a market stall awning, a wreck — without paying for a kinetic network
 * and without the sheet trying to move the sub-level it sits on.
 *
 * <p>Extending {@link SailControllerBlock} rather than writing a second block
 * from scratch keeps placement, the rigging screen, dyeing, the sail link's
 * binding flow and the block entity renderer identical between the two. The
 * actual behaviour change is small and lives where it belongs:
 * <ul>
 *   <li>{@link #hasShaftTowards} returns false, so no shaft can attach and
 *       Create never offers the block a speed;</li>
 *   <li>{@link SailControllerBlockEntity#isDecorative()} recognises this block
 *       and makes it ignore RPM, report zero stress, refuse thrust and draw
 *       the sheet fully spread.</li>
 * </ul>
 *
 * <p>The facing still matters: it is the direction the cloth bellies, and the
 * arrows the renderer paints on the sides still point that way.
 */
public class SailDecorControllerBlock extends SailControllerBlock {

    public SailDecorControllerBlock(Properties properties) {
        super(properties);
    }

    /**
     * No shaft on any face.
     *
     * <p>This is the single reason the decorative variant is inert. A
     * {@link com.simibubi.create.content.kinetics.base.DirectionalKineticBlock}
     * with no shaft face is not discovered as a connection by any neighbouring
     * shaft, so it never joins a network, never rotates, and never charges
     * stress; the sail therefore cannot furl and is drawn at full spread.
     */
    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return false;
    }

    /** There is no thrust here, so the M1 probe has nothing to prove. */
    @Override
    protected boolean acceptsProbe() {
        return false;
    }
}
