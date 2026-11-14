package dev.sailworks.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Client-only visual tuning.
 *
 * <p>Everything here changes what a sail looks like, never what it does: the
 * server keeps its own {@link SailworksConfig} for thrust, stress and furling,
 * and the geometry that is drawn is built on the client from a frame the server
 * also understands. That split is deliberate — a client could otherwise edit a
 * value that changes area or force and get a free advantage.
 *
 * <p>NeoForge's config screen edits this file in-game (Mods -> Sailworks ->
 * Config), and the file is {@code config/sailworks-client.toml}.
 */
public final class SailworksClientConfig {

    public static final ModConfigSpec SPEC;

    /**
     * Whether to paint the brass facing arrows on the controller's sides.
     *
     * <p>They are a build aid: before a single anchor is bound, they answer
     * "which way will this sail belly, and which way will it push". Off is for
     * finished builds and screenshots, where the decal is noise.
     */
    public static final ModConfigSpec.BooleanValue SHOW_FACING_ARROWS;

    /**
     * Blocks of sail per texture repeat.
     *
     * <p>The cloth canvas is one tile with a panel seam every half tile, so 2.0
     * puts a seam every block — the panel width a real sail would have. Lower
     * values make the weave and seams denser, higher values larger. This is the
     * knob to turn if the repetition reads too strongly on a big sail; it does
     * not change the mesh.
     */
    public static final ModConfigSpec.DoubleValue TEXTURE_BLOCKS;

    /**
     * Longest triangle edge of the cloth mesh, blocks.
     *
     * <p>Smaller means a finer grid: the belly deforms more smoothly and the
     * routing can follow a block more closely, at a cost that grows with the
     * square of the density. The routing samples the sheet in squares half this
     * long, so raising it above the shipped 0.5 leaves a gap a one-block
     * obstacle can hide in — the cloth can cut through that block. Lowering it
     * is always safe; the vertex budget below is what stops a huge sail from
     * becoming a lag machine.
     */
    public static final ModConfigSpec.DoubleValue MESH_MAX_EDGE;

    /**
     * Hard vertex budget for one sail's cloth mesh.
     *
     * <p>Every vertex is drawn twice (front and back) and once more for the rim,
     * every frame. When a sail needs more than this, the whole grid is coarsened
     * evenly rather than dropping rings, so the shape stays predictable. Raise
     * it together with a lower {@link #MESH_MAX_EDGE} if big sails look faceted.
     */
    public static final ModConfigSpec.IntValue MESH_MAX_VERTICES;

    /**
     * How far free sail edges bow outward, as a fraction of belly depth.
     *
     * <p>Unit: sagitta at the middle of an edge, divided by the cloth's belly
     * depth at that unfurl. Zero makes slack sails keep straight seams; the
     * default 0.35 is an uncalibrated feel number (see {@code SailMesh}).
     * The yard edge is never bowed, whatever this is set to.
     */
    public static final ModConfigSpec.DoubleValue EDGE_BOW_FRACTION;

    /**
     * Hard cap on an edge bow as a fraction of that edge's length.
     *
     * <p>Stops the belly-relative bow from turning a short foot into a loop:
     * whatever {@link #EDGE_BOW_FRACTION} asks for, the sagitta never exceeds
     * this fraction of the edge it is on.
     */
    public static final ModConfigSpec.DoubleValue EDGE_BOW_MAX_FRACTION;

    /**
     * Whether a free sail edge bulges towards the force direction.
     *
     * <p>Gravity sag is always on and is not this option. What this adds is the
     * out-of-plane half of a loaded edge: between two anchors, the foot or
     * leech leaves the sail plane and curves the way the sail pushes, instead
     * of only widening within the plane. The dome depth itself is not changed.
     *
     * <p>Visual only: thrust and stress are still paid on the flat outline
     * area, and the server never sees this setting.
     */
    public static final ModConfigSpec.BooleanValue EDGE_BILLOW;

    /**
     * How far banner patterns sit outside the cloth face, blocks.
     *
     * <p>They must be in front of the cloth or they z-fight it. 0.003 is also
     * the lift the facing arrows use. Raise it if a shader pack or a very large
     * view distance makes patterns flicker; the cost is a pattern that visibly
     * floats off the cloth.
     */
    public static final ModConfigSpec.DoubleValue PATTERN_LIFT;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Sail rendering").push("rendering");
        SHOW_FACING_ARROWS = builder
                .comment("Draw the brass facing arrows on the controller's sides.",
                        "They show which way the sail bellies and pushes; turn them off",
                        "once a rig is finished.")
                .define("showFacingArrows", true);
        TEXTURE_BLOCKS = builder
                .comment("Blocks of sail per cloth texture repeat.",
                        "The canvas has a panel seam every half tile, so 2.0 gives a seam",
                        "every block. Lower = denser weave, higher = larger weave.",
                        "Does not change the mesh.")
                .defineInRange("textureBlocks", 2.0, 0.5, 8.0);
        MESH_MAX_EDGE = builder
                .comment("Longest triangle edge of the cloth mesh, in blocks.",
                        "0.5 is the shipped value and the safest: the routing samples",
                        "in half-edge squares, so values above 0.5 can let the cloth cut",
                        "through a one-block obstacle. Lower = smoother belly, more cost.")
                .defineInRange("meshMaxEdge", 0.5, 0.125, 1.0);
        MESH_MAX_VERTICES = builder
                .comment("Hard vertex budget per sail.",
                        "Big sails coarsen evenly once they would exceed it. Raise this",
                        "together with a lower meshMaxEdge if large sails look faceted;",
                        "every vertex is submitted three times per frame (two faces",
                        "and the rim), so the cost is real.")
                .defineInRange("meshMaxVertices", 6000, 500, 30000);
        builder.pop();

        builder.comment("Slack cloth shape").push("cloth");
        EDGE_BOW_FRACTION = builder
                .comment("Outward bow of a free sail edge, as a fraction of the belly depth.",
                        "0 keeps slack seams straight; 0.35 is the shipped feel value.",
                        "The yard edge never bows.")
                .defineInRange("edgeBowFraction", 0.35, 0.0, 2.0);
        EDGE_BOW_MAX_FRACTION = builder
                .comment("Hard cap on that bow as a fraction of the edge length.",
                        "Stops a short edge from curling into a loop on very slack cloth.")
                .defineInRange("edgeBowMaxFraction", 0.15, 0.0, 1.0);
        EDGE_BILLOW = builder
                .comment("Let a free sail edge bulge towards the force direction.",
                        "Between two anchors the foot or leech curves out of the sail",
                        "plane the way the sail pushes, on top of its in-plane bow.",
                        "Gravity sag is always on and is not controlled here. The belly",
                        "depth is unchanged. Visual only: thrust and stress still use",
                        "the flat outline area.")
                .define("edgeBillow", true);
        builder.pop();

        builder.comment("Banner patterns").push("patterns");
        PATTERN_LIFT = builder
                .comment("Distance the pattern sits outside the cloth face, in blocks.",
                        "Raise it if patterns flicker (shader packs, large view distances).")
                .defineInRange("patternLift", 0.003, 0.0, 0.05);
        builder.pop();

        SPEC = builder.build();
    }

    private SailworksClientConfig() {
    }
}
