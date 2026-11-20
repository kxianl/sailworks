package dev.sailworks.sail;

import dev.sailworks.sail.SailGeometry.Point2;
import dev.sailworks.sail.SailGeometry.SailFrame;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Triangular cloth mesh for one sail.
 *
 * <p>Coordinates are the {@link SailFrame} plane coordinates: {@code a} runs
 * along the yard (the line through the two mast heads), {@code b} runs from the yard
 * down towards the anchors, and {@code offset} is the billow along the frame
 * normal. One unit is one block. The caller turns an (a, b, offset) triple into
 * a position with {@link SailFrame#point}.
 *
 * <p>Why a polar grid instead of "one triangle per pair of anchors": the
 * anchors are the outline, not the surface. A four-corner sail has four hull
 * points, so a fan from the centre would draw four huge triangles, and any
 * large triangle that is slightly non-planar (because the cloth bellies, or
 * because routing pushes a corner off the plane) tears away from its
 * neighbours and leaves a visible hole. This mesh subdivides the outline and
 * the radius so that no triangle edge is longer than the requested edge length
 * ({@link #MAX_EDGE} by default): the surface then deforms smoothly, and a
 * single vertex moving cannot open a large gap.
 *
 * <p>Build order, which is also the physical story of the cloth:
 * <ol>
 *   <li>outline: the convex hull of the anchors, every edge split into
 *       segments no longer than the requested edge length, carrying each corner's
 *       distance from the sail plane so the corner can reach its block even
 *       when the anchors are not coplanar. A free edge bows outward by the
 *       slack (see {@link #EDGE_BOW_FRACTION}), except the yard edge, which
 *       is laced to the spar and must stay straight;</li>
 *   <li>rings: straight lines from the sheet centre to each outline point,
 *       spaced no further than the requested edge length apart radially;</li>
 *   <li>billow: a membrane profile that is zero on the outline and largest at
 *       the centre, so the edge stays pinned to the anchors;</li>
 *   <li>routing: any cloth vertex that lands inside a solid block is pushed
 *       along the sail normal until it is in air — the same "go around the
 *       obstacle" rule a rope segment uses;</li>
 *   <li>relaxation: a few Laplacian passes, which is the discrete version of
 *       minimising the cloth's bending energy (a catenary-like sag rather than
 *       a cone), followed by one more routing pass so the relaxation cannot
 *       push the cloth back into a block;</li>
 *   <li>dilation: the difference the routing made is spread over its
 *       neighbourhood, so a vertex pushed clear of a block pulls the cloth
 *       into a bow instead of leaving a spike beside it.</li>
 * </ol>
 *
 * <p>Nothing here is specific to rendering, Sable or Create: the class takes a
 * {@link SolidQuery} callback so the same mesh can be checked without a game
 * running (see {@code scripts/geometry-check}).
 */
public final class SailMesh {

    /**
     * Longest triangle edge, blocks.
     *
     * <p>Half a block, not a whole one. The routing can only see the blocks it
     * samples, so a one-block edge could straddle a one-block obstacle and miss
     * it at both ends — the cloth then cut straight through the block even
     * though every vertex it had was in air. Half a block, plus the probes at
     * {@link #PROBE} either side of each vertex, leaves no gap a block can hide
     * in.
     */
    public static final double MAX_EDGE = 0.5;

    /**
     * Caps on the grid, per axis.
     *
     * <p>They are hard limits on the final grid. Exceeding one of them makes
     * the subdivision loop grow the cell, so the mesh coarsens uniformly
     * instead of silently clamping the ring count: a clamped ring count is how
     * a 30-block sail used to end up with long radial steps while its spokes
     * stayed fine, which is what "the vertices are skipped" looked like.
     *
     * <p>Sized for a 16x16 sail at the half-block cell (about 5,700 vertices)
     * and raised from the old 2,400-vertex budget, which started coarsening at
     * roughly 13 blocks across.
     */
    public static final int MAX_RINGS = 48;
    public static final int MAX_SPOKES = 256;

    /**
     * Gravity sag of a free edge, as a fraction of the visible belly depth.
     *
     * <p>Always applied — this is not a client option. The sag runs along the
     * in-plane component of world gravity, projected off the edge, so a
     * vertical leech (gravity running along the edge) does not move and a
     * horizontal foot droops. Zero on a taut sail because it is proportional to
     * the belly, which is zero there. 0.4 is uncalibrated: it puts about a
     * block of droop in the foot of a 10x10 sail at 110% cloth.
     */
    public static final double GRAVITY_SAG_FRACTION = 0.4;

    /**
     * Cap on the gravity sag as a fraction of the edge it acts on, dimensionless.
     *
     * <p>Without it a short foot on a very slack sail would sag further than it
     * is long and fold into a loop.
     */
    public static final double GRAVITY_SAG_MAX_FRACTION = 0.25;

    /**
     * Optional bulge of a free edge along the sail normal, as a fraction of
     * the belly depth.
     *
     * <p>This is the client option: between two anchors, the edge leaves the
     * sail plane and curves towards the force (the frame normal, which is also
     * the thrust direction). The existing edge bow stays in the sail plane;
     * this is the out-of-plane half, and it is what makes a loaded foot look
     * pushed rather than merely wide.
     *
     * <p>0.5 is an uncalibrated feel value: on a 10x10 sail at 200% cloth the
     * foot midpoint moves about two blocks towards the force. The direction is
     * always +normal: the sail pushes one way, and cloth under load bows the
     * same way.
     */
    public static final double EDGE_BILLOW_FRACTION = 0.5;

    /**
     * Cap on that normal bulge as a fraction of the edge length, dimensionless.
     *
     * <p>Same reason as {@link #GRAVITY_SAG_MAX_FRACTION}: a short edge should
     * not be able to bow further than it is long.
     */
    public static final double EDGE_BILLOW_MAX_FRACTION = 0.2;

    /**
     * Hard vertex budget.
     *
     * <p>The mesh is built once per unfurl step and cached, so the budget buys
     * geometry with render cost: every vertex is emitted twice (two layers) and
     * again for the rim, every frame. When the budget is exceeded the cell size
     * is grown evenly rather than dropping rings, because dropping rings alone
     * left the tangentially dense and radially sparse grid that made the
     * subdivision of a big sail unpredictable.
     *
     * <p>6,000 vertices is a 16x16 sail at the full half-block resolution; a
     * larger sail still gets a uniform (coarser) cell. This is a render-cost
     * limit, not a geometry limit, and is the number to raise if bigger sails
     * are wanted at full detail.
     */
    public static final int MAX_VERTICES = 6000;

    /**
     * Smallest clearance sample offset, blocks.
     *
     * <p>Half of {@link #MAX_EDGE}, so on a normal sail the sample squares of
     * neighbouring vertices overlap and between them cover the whole surface.
     * A big sail gets a coarser cell (see the subdivision loop in {@link
     * #build}), and the probe grows with it: a fixed probe would leave a gap
     * between two far-apart vertices for a block to hide in — the very defect
     * this test exists to prevent.
     */
    private static final double MIN_PROBE = MAX_EDGE * 0.5;

    /**
     * Step used to find the free side before {@link #ROUTE_STEP} refines it.
     *
     * <p>A blocked vertex can be 2.5 blocks from air; searching that at 0.05
     * costs fifty samples per side per probe. The coarse pass finds the region,
     * the fine pass places the vertex smoothly inside it.
     */
    private static final double COARSE_STEP = 0.25;

    /**
     * Half the sheet's thickness, blocks.
     *
     * <p>Cloth has no volume in reality, but a surface with none cannot be
     * drawn without z-fighting a block face it lies against, and at a grazing
     * angle it reads as a razor blade. Two layers this far apart give the sheet
     * a visible edge without turning it into a board. Every routing test uses
     * this as clearance, so the *outer* surface of the cloth is what clears the
     * block, not some invisible centre line — that is the difference between
     * "the edge looks like it is in the beam" and it actually being outside.
     */
    public static final double HALF_THICKNESS = 0.025;

    /**
     * Range a sail's thickness may be set to, blocks.
     *
     * <p>The lower end is thick enough to draw without z-fighting, the upper end
     * is about as thick as a sail can be before it stops reading as cloth and
     * starts reading as a plank. Both are clamped by the controller, so a packet
     * or an old save cannot put the mesh outside this range.
     */
    public static final double MIN_HALF_THICKNESS = 0.005;
    public static final double MAX_HALF_THICKNESS = 0.1;

    /** Step used while searching for free space along the normal, blocks. */
    private static final double ROUTE_STEP = 0.05;

    /**
     * How far past a block surface a routed vertex is placed, blocks.
     *
     * <p>Half the thickness is already accounted for by {@link #fits}, so this
     * is the visible air gap on top of it.
     */
    private static final double ROUTE_MARGIN = 0.04;

    /**
     * How far a vertex may be pushed to get around a block, blocks.
     *
     * <p>The search runs from both faces of the sheet, so this covers an
     * obstacle just under four blocks thick along the normal. A player can
     * build a sail through a hull wall, and a wall thicker than this is the one
     * case where the cloth has nowhere to go; the search stops and leaves the
     * vertex where it was rather than flinging the cloth across the world.
     */
    public static final double MAX_ROUTE = 4.0;

    /** Laplacian smoothing passes; 3 removes the cone artefact without over-flattening. */
    private static final int SMOOTH_PASSES = 3;

    /**
     * Passes used to spread a routing detour into a bow; see {@link #dilate}.
     *
     * <p>Each pass moves only about a quarter of a neighbour's value, so a bow
     * spanning the four or so blocks the eye reads as a curve takes around a
     * dozen passes. The pass is a cheap in-place sweep over the grid — a few
     * tens of thousands of arithmetic operations per rebuild — so this is far
     * below the cost of the block lookups the routing itself does.
     */
    private static final int DILATE_PASSES = 16;

    /**
     * Passes used to round off the rim of a patch pressed against a block.
     *
     * <p>Lower-only and arithmetic-only; the routing pass that follows restores
     * clearance, so this can be cheap enough to run on every rebuild.
     */
    private static final int PRESS_PASSES = 8;

    /**
     * How much a free hull edge bows outward when the cloth is slack.
     *
     * <p>Unit: the sagitta at the edge midpoint, as a fraction of the belly
     * depth {@link SailFrame#bulge()}. It is zero on a taut sheet, so a sail at
     * 100% cloth still has ruler-straight edges.
     *
     * <p>The dome model already spends all the extra cloth on the interior
     * (see {@code SailGeometry.AREA_PER_BELLY}); this bow is a shape effect on
     * top of it, not a second area budget. It exists because a real slack sail
     * does not have straight seams: the foot and the leeches visibly curve, and
     * without that a 200% sail reads as a dome with a rigid outline.
     *
     * <p>0.35 is an uncalibrated feel number: large enough to see on the foot of
     * a big sail, small enough that the edge still reads as an edge. It is
     * capped again per edge by {@link #EDGE_BOW_MAX_FRACTION}, so a short edge
     * cannot bow further than it is long.
     */
    public static final double EDGE_BOW_FRACTION = 0.35;

    /**
     * Cap on an edge bow as a fraction of that edge's length, dimensionless.
     *
     * <p>Also a feel number, and the one that matters on small sails: without
     * it the 0.35 belly fraction would let a two-block foot bow by 0.7 blocks.
     * The renderer can override both fractions from the client config, which is
     * why they are parameters of {@link #edgeBow(double, double, double, double)}
     * rather than read here.
     */
    public static final double EDGE_BOW_MAX_FRACTION = 0.15;

    /**
     * Sagitta of the outward bow on one hull edge, blocks, at the defaults.
     *
     * @param edgeLength edge length in the sail plane, blocks
     * @param slack      belly depth at the same unfurl, blocks; 0 gives a
     *                   straight edge
     */
    public static double edgeBow(double edgeLength, double slack) {
        return edgeBow(edgeLength, slack, EDGE_BOW_FRACTION, EDGE_BOW_MAX_FRACTION);
    }

    /**
     * Sagitta of the outward bow on one hull edge, blocks.
     *
     * @param edgeLength      edge length in the sail plane, blocks
     * @param slack           belly depth at the same unfurl, blocks; 0 gives a
     *                        straight edge
     * @param slackFraction   sagitta as a fraction of {@code slack}, dimensionless
     * @param maxLengthFraction cap as a fraction of {@code edgeLength}, dimensionless
     */
    public static double edgeBow(double edgeLength, double slack,
                                 double slackFraction, double maxLengthFraction) {
        return Math.min(slackFraction * slack, maxLengthFraction * edgeLength);
    }

    /**
     * "Is this point inside something solid?"
     *
     * <p>The point is in frame space (relative to the frame origin, i.e. the
     * mast or the controller centre), so the implementation only has to add its
     * own world origin. Returning {@code true} for the controller, the masts and
     * the anchor blocks themselves would push the cloth away from the very
     * points it is tied to, so the caller excludes them.
     */
    @FunctionalInterface
    public interface SolidQuery {
        boolean isSolid(Vec3 framePoint);
    }

    /** For geometry checks and for builds with no world to test against. */
    public static final SolidQuery OPEN_AIR = point -> false;

    /**
     * One cloth vertex.
     *
     * @param a      position along the yard, blocks
     * @param b      position away from the yard, blocks (already scaled by unfurl)
     * @param offset billow along the frame normal, blocks
     */
    public record Vertex(double a, double b, double offset) {
    }

    /** Indices into {@link Mesh#vertices()}, counter-clockwise in the (a, b) plane. */
    public record Triangle(int i0, int i1, int i2) {
    }

    /**
     * A finished mesh.
     *
     * @param vertices vertex positions, in frame space
     * @param triangles triangles, three indices each
     * @param rings    radial subdivisions, exposed for the geometry check
     * @param spokes   outline subdivisions, exposed for the geometry check
     */
    public record Mesh(List<Vertex> vertices, List<Triangle> triangles, int rings, int spokes) {

        public static final Mesh EMPTY = new Mesh(List.of(), List.of(), 0, 0);

        public boolean isEmpty() {
            return triangles.isEmpty();
        }
    }

    /**
     * How finely to cut the sheet.
     *
     * <p>Both values come from the client config (a player can trade detail for
     * frame rate), which is why they are passed in rather than read here: this
     * class has to stay runnable outside the game for the geometry check.
     *
     * @param maxEdge     longest triangle edge, blocks; smaller = finer mesh.
     *                    The routing needs this to be at most a block, otherwise
     *                    a block-sized obstacle can hide between two vertices.
     * @param maxVertices hard vertex budget for the whole sheet. The grid
     *                    coarsens evenly once rings * spokes would exceed it.
     */
    public record Detail(double maxEdge, int maxVertices) {

        public static final Detail DEFAULT = new Detail(MAX_EDGE, MAX_VERTICES);

        /** Config values are clamped here so a hand-edited file cannot hang the loop. */
        public Detail {
            maxEdge = Mth.clamp(maxEdge, 0.125, 2.0);
            maxVertices = Mth.clamp(maxVertices, 200, 40000);
        }
    }

    /**
     * Builds the mesh for one frame at one unfurl value.
     *
     * @param frame  the fitted sail; its hull is the cloth outline
     * @param unfurl 0 = furled (everything collapsed onto the yard), 1 = full
     * @param solid  block test used for routing; {@link #OPEN_AIR} to skip it
     */
    public static Mesh build(SailFrame frame, float unfurl, SolidQuery solid) {
        return build(frame, unfurl, solid, HALF_THICKNESS);
    }

    /**
     * Builds the mesh with an explicit sheet thickness.
     *
     * <p>The thickness only changes the routing, never the grid: it is the
     * clearance each side needs from a block. The renderer draws the same two
     * layers, so a sail set to be thick is also routed to be thick — the two
     * must never disagree, or the visible edge goes back inside a beam.
     *
     * @param halfThickness half the sheet's thickness, blocks; clamped to
     *                      {@code [MIN_HALF_THICKNESS, MAX_HALF_THICKNESS]}
     */
    public static Mesh build(SailFrame frame, float unfurl, SolidQuery solid, double halfThickness) {
        return build(frame, unfurl, solid, halfThickness, EDGE_BOW_FRACTION, EDGE_BOW_MAX_FRACTION);
    }

    /**
     * Builds the mesh with explicit sheet thickness and edge-bow tuning.
     *
     * <p>The two bow fractions are how much a free edge curves outward; see
     * {@link #edgeBow(double, double, double, double)}. They are passed in
     * rather than read from a config here so this class stays runnable outside
     * the game (the geometry check builds real meshes) and so the renderer,
     * which owns the client config, is the only place that knows about it.
     *
     * @param halfThickness       half the sheet's thickness, blocks
     * @param edgeBowSlackFraction sagitta as a fraction of the belly, dimensionless
     * @param edgeBowMaxFraction  cap as a fraction of the edge length, dimensionless
     */
    public static Mesh build(SailFrame frame, float unfurl, SolidQuery solid, double halfThickness,
                             double edgeBowSlackFraction, double edgeBowMaxFraction) {
        return build(frame, unfurl, solid, halfThickness, Detail.DEFAULT,
                edgeBowSlackFraction, edgeBowMaxFraction, false);
    }

    /**
     * Builds the mesh with explicit density as well, with the optional edge
     * billow off.
     *
     * <p>The ring and spoke caps scale with {@code detail.maxEdge()}: they exist
     * as a safety stop for the subdivision loop, and leaving them fixed would
     * make anything below the default edge length silently stop getting finer.
     * The vertex budget remains the real limit.
     *
     * @param detail mesh density; see {@link Detail}
     */
    public static Mesh build(SailFrame frame, float unfurl, SolidQuery solid, double halfThickness,
                             Detail detail, double edgeBowSlackFraction, double edgeBowMaxFraction) {
        return build(frame, unfurl, solid, halfThickness, detail,
                edgeBowSlackFraction, edgeBowMaxFraction, false);
    }

    /**
     * Builds the mesh with explicit density, and chooses whether free edges
     * also bulge along the sail normal.
     *
     * <p>Gravity sag is always applied; this flag only adds {@link
     * #EDGE_BILLOW_FRACTION}. The outline, the routing and the anchors are the
     * same either way. The geometry check exercises both, and the renderer
     * picks one from the client config.
     *
     * @param edgeBillow whether a free edge bows towards the force direction,
     *                   on top of its in-plane bow and gravity sag
     */
    public static Mesh build(SailFrame frame, float unfurl, SolidQuery solid, double halfThickness,
                             Detail detail, double edgeBowSlackFraction, double edgeBowMaxFraction,
                             boolean edgeBillow) {
        double thickness = Mth.clamp(halfThickness, MIN_HALF_THICKNESS, MAX_HALF_THICKNESS);
        List<Point2> hull = frame.hull();
        if (hull.size() < SailGeometry.MIN_OUTLINE_POINTS) {
            return Mesh.EMPTY;
        }

        // One cell size for the whole grid. Growing it evenly is what keeps the
        // subdivision of a large sail predictable: the old code capped the
        // rings and then dropped more of them to fit the budget, so a sail just
        // past the cap got long radial steps while its spokes stayed fine.
        double perimeter = 0.0;
        for (int i = 0; i < hull.size(); i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % hull.size());
            perimeter += Math.hypot(to.x() - from.x(), to.y() - from.y());
        }

        // Belly depth at this unfurl, blocks. Also the slack that drives the
        // outward bow of the free edges; declared before the subdivision loop
        // because the outline shape depends on it.
        double yard = frame.minB();
        double belly = frame.bulge() * unfurl;

        // World gravity (0, -1, 0) expressed in the frame's in-plane axes.
        // The normal component is deliberately dropped: it would move cloth
        // into blocks that the routing, which only searches along the normal,
        // already cleared. A horizontal sail therefore keeps its dome; its
        // in-plane gravity is zero, which is the honest limit of this model.
        double gravityA = -frame.axis().y;
        double gravityB = -frame.down().y;

        // Caps for the subdivision loop. They grow with a finer requested edge
        // so the setting is not silently cancelled by the old fixed limits; the
        // vertex budget still bounds the result.
        double edge = detail.maxEdge();
        double finer = Math.max(1.0, MAX_EDGE / edge);
        int ringCap = (int) Math.ceil(MAX_RINGS * finer);
        int spokeCap = (int) Math.ceil(MAX_SPOKES * finer);

        double cell = Math.max(edge, perimeter / spokeCap);
        Subdivided subdivided;
        List<Point2> outline;
        boolean[] pinned;
        double[] base;
        double[] billow;
        int spokes;
        int rings;
        double centreA;
        double centreB;
        double maxRadius;
        for (int attempt = 0; ; attempt++) {
            subdivided = subdivide(frame, hull, frame.hullOffsets(), cell, belly, unfurl, yard,
                    edgeBowSlackFraction, edgeBowMaxFraction, gravityA, gravityB, edgeBillow,
                    solid, thickness);
            outline = subdivided.points();
            pinned = subdivided.pinned();
            base = subdivided.base();
            billow = subdivided.billow();
            spokes = outline.size();

            centreA = 0.0;
            centreB = 0.0;
            for (Point2 point : outline) {
                centreA += point.x();
                centreB += point.y();
            }
            centreA /= spokes;
            centreB /= spokes;

            maxRadius = 0.0;
            for (Point2 point : outline) {
                maxRadius = Math.max(maxRadius, Math.hypot(point.x() - centreA, point.y() - centreB));
            }
            if (maxRadius < 1.0e-6) {
                return Mesh.EMPTY;
            }

            rings = Math.max(2, (int) Math.ceil(maxRadius / cell));
            // All three caps make the loop coarsen the whole grid. Clamping
            // the rings after this loop, as the old code did, is what left a
            // large sail with fine spokes and long radial steps — vertices
            // skipped along the radius while the outline stayed dense.
            if (((rings + 1) * spokes <= detail.maxVertices()
                    && rings <= ringCap
                    && spokes <= spokeCap)
                    || attempt >= 64) {
                break;
            }
            cell *= 1.1;
        }
        // Only reachable if the loop hit its iteration cap; with the 1.1 growth
        // it cannot be, but an unbounded array is not worth the risk.
        rings = Math.min(rings, ringCap);
        Point2 centre = new Point2(centreA, centreB);
        // The grid never comes out exactly square — the last segment of an
        // edge and the outer ring are shorter than `cell` — so the clearance
        // probe follows the spacing that was actually used. With a fixed probe
        // a block could still hide between two far-apart vertices on a big
        // sail, which is exactly the case this pass exists to catch.
        double probe = Math.max(Math.min(MIN_PROBE, edge * 0.5),
                0.5 * Math.max(Math.max(perimeter / spokes, maxRadius / rings), cell));

        int rows = rings + 1;
        double[] a = new double[rows * spokes];
        double[] b = new double[rows * spokes];
        double[] offset = new double[rows * spokes];

        // Each outline point carries the normal offset of its anchor corner
        // (zero for a coplanar rig), so a corner lands on its block even when
        // that block is far above or below the plane of the others. It is
        // blended towards the sheet's mean at the centre, which keeps the
        // surface continuous instead of pulling every anchor into a cone at the
        // pole. Scaled by unfurl together with the rest of the geometry: a
        // furled sheet is gathered onto the spar, where no corner is anywhere
        // near its anchor.
        double meanBase = 0.0;
        for (double value : base) {
            meanBase += value;
        }
        meanBase /= base.length;

        // The optional normal bulge of the free edges (zero when the client
        // option is off). Like the anchor offset it is carried by the outline
        // and blended to the mean at the centre; unlike it, it is already
        // scaled by unfurl (it was derived from the bellying slack), so it is
        // not multiplied by unfurl again.
        double meanBillow = 0.0;
        for (double value : billow) {
            meanBillow += value;
        }
        meanBillow /= billow.length;

        for (int r = 0; r <= rings; r++) {
            double t = (double) r / rings;
            for (int i = 0; i < spokes; i++) {
                int k = r * spokes + i;
                Point2 point = lerp(centre, outline.get(i), t);
                // Furling gathers the cloth onto the yard *segment*, not onto
                // one end of it: a point beyond either mast head slides
                // sideways towards that mast as well as down towards the spar.
                // Leaving it where it was, as a vertical-only collapse did,
                // left the overhang hanging in the air beside the spar and made
                // a sail with anchors on both sides of the mast look like it
                // was furling onto the rightmost anchor.
                double gatherA = Mth.clamp(point.x(), frame.yardMinA(), frame.yardMaxA());
                a[k] = gatherA + (point.x() - gatherA) * unfurl;
                b[k] = yard + (point.y() - yard) * unfurl;
                // sin over [0, pi/2]: 0 at the outline, 1 at the centre. The
                // anchor offset is added to it, not smoothed with it: the belly
                // is the same dome on every sail, the anchor offset is where the
                // rig happens to be crooked.
                offset[k] = (meanBase + (base[i] - meanBase) * t) * unfurl
                        + belly * Math.sin(Math.PI * 0.5 * (1.0 - t))
                        + meanBillow + (billow[i] - meanBillow) * t;
            }
        }

        // The belly the cloth would have with nothing in the way. Everything
        // the routing and the relaxation add is measured against this, so the
        // final dilation spreads only that difference and cannot inflate the
        // belly itself — see {@link #dilate}. It has to be taken here, before
        // the first routing pass: a snapshot taken afterwards already contains
        // the detour, which is exactly the part the dilation is meant to see.
        double[] bellyOnly = offset.clone();
        boolean routed = route(frame, a, b, offset, spokes, rings, pinned, solid, thickness, probe);
        smooth(offset, spokes, rings);
        // The relaxation can drag a vertex back into the block it had just been
        // pushed out of, so routing runs once more, afterwards.
        routed |= route(frame, a, b, offset, spokes, rings, pinned, solid, thickness, probe);
        // A patch pressed flat against a block has a one-cell step at its rim,
        // which at a large cloth amount reads as a dent. Spread that step into
        // a shallow dimple, then route once more so the lowering cannot leave
        // cloth inside the block.
        if (routed) {
            press(offset, spokes, rings, pinned);
            route(frame, a, b, offset, spokes, rings, pinned, solid, thickness, probe);
        }
        // Finally a detour is spread out until it is a bow rather than a spike.
        // This runs after the last routing pass, so it may only *raise*
        // offsets: anything it raises was already in air.
        dilate(offset, bellyOnly, spokes, rings, pinned);
        if (routed) {
            // dilate can raise a pressed (lowered) vertex through a neighbour's
            // detour, so clearance is restored once more.
            route(frame, a, b, offset, spokes, rings, pinned, solid, thickness, probe);
        }

        List<Vertex> vertices = new ArrayList<>(rows * spokes);
        for (int k = 0; k < rows * spokes; k++) {
            vertices.add(new Vertex(a[k], b[k], offset[k]));
        }

        List<Triangle> triangles = new ArrayList<>(2 * rings * spokes);
        for (int r = 0; r < rings; r++) {
            for (int i = 0; i < spokes; i++) {
                int j = (i + 1) % spokes;
                int innerI = r * spokes + i;
                int innerJ = r * spokes + j;
                int outerI = (r + 1) * spokes + i;
                int outerJ = (r + 1) * spokes + j;
                // Ring 0 is the centre duplicated once per spoke, so its own
                // quad is degenerate; only the triangle that reaches ring 1 is
                // real. That is what welds the fan to the grid without a
                // special-cased centre vertex.
                if (r > 0) {
                    triangles.add(new Triangle(innerI, innerJ, outerJ));
                }
                triangles.add(new Triangle(innerI, outerJ, outerI));
            }
        }

        return new Mesh(List.copyOf(vertices), List.copyOf(triangles), rings, spokes);
    }

    /**
     * The outline, plus which of its points are anchor corners and where each
     * point sits relative to the sail plane.
     *
     * @param points the outline, counter-clockwise
     * @param pinned {@code pinned[i]} is true where {@code points[i]} is a hull
     *               vertex, i.e. an anchor: those are the points that must not
     *               move no matter what is in the way
     * @param base   {@code base[i]} is the normal offset, in blocks, that
     *               {@code points[i]} must keep: a hull corner's own anchor
     *               offset, interpolated along the edge between two corners
     * @param billow {@code billow[i]} is the optional extra normal offset of a
     *               free edge towards the force direction, zero at corners
     */
    private record Subdivided(List<Point2> points, boolean[] pinned, double[] base, double[] billow) {
    }

    /**
     * Splits every hull edge so no segment exceeds {@code target}, carrying the
     * anchors' out-of-plane offsets along the edge.
     *
     * <p>The target is chosen once for the whole mesh by {@link #build}, so a
     * very large sail degrades to slightly coarser segments everywhere rather
     * than in one direction only.
     *
     * <p>{@code hullOffsets} is parallel to {@code hull}; interpolating it
     * linearly along each edge is what lets a cloth corner stay on an anchor
     * that is not in the same plane as its neighbours, without bending the rest
     * of the edge into a step.
     *
     * <p>Every edge except the yard edge also bows outward, away from the sheet
     * centre, by {@link #edgeBow}. The bow is zero at both corners (the
     * {@code sin} profile), so the anchors stay exact; it is a displacement in
     * the (a, b) plane, not along the normal, because it changes the silhouette
     * of the edge rather than the billow. The yard edge is exempt: the cloth is
     * laced to the spar there, and bowing it would lift the head of the sail off
     * the yard it hangs from.
     *
     * <p>A free edge also sags towards world gravity, always. The gravity
     * vector's in-plane part is projected off the edge direction, so a
     * horizontal foot drops and a vertical leech (gravity running along it)
     * does not move. The profile is the same {@code sin(pi t)} as the bow, so
     * the corners stay exact. If {@code edgeBillow} is set, the same edge also
     * bows along the sail normal, towards the force direction.
     *
     * @param slack belly depth at this unfurl, blocks; 0 gives straight edges
     * @param unfurl 0 = furled, 1 = full; scales the anchor offsets
     * @param yardB b of the yard line (the frame's {@code minB}), blocks
     * @param slackFraction sagitta as a fraction of {@code slack}, dimensionless
     * @param maxLengthFraction cap as a fraction of the edge length, dimensionless
     * @param gravityA in-plane gravity along the yard, dimensionless; 0 = no sag
     * @param gravityB in-plane gravity away from the yard, dimensionless
     * @param edgeBillow whether free edges also bow towards the force direction
     * @param solid block test used to stop an in-plane move before it enters a
     *              block; {@link #OPEN_AIR} when there is no world
     * @param thickness half the sheet thickness, blocks; both faces are tested
     */
    private static Subdivided subdivide(SailFrame frame, List<Point2> hull, List<Double> hullOffsets,
                                        double target, double slack, float unfurl, double yardB,
                                        double slackFraction, double maxLengthFraction,
                                        double gravityA, double gravityB, boolean edgeBillow,
                                        SolidQuery solid, double thickness) {
        int n = hull.size();
        // The in-plane displacement (bow + gravity sag) is collected before the
        // points are built, because it has to be clamped against blocks first:
        // routing can only move cloth along the normal, so a foot sagging into
        // a deck would otherwise be pushed a block sideways or left inside it.
        List<Double> baseX = new ArrayList<>();
        List<Double> baseY = new ArrayList<>();
        List<Double> dispX = new ArrayList<>();
        List<Double> dispY = new ArrayList<>();
        List<Double> scales = new ArrayList<>();
        List<Boolean> pinned = new ArrayList<>();
        List<Double> base = new ArrayList<>();
        List<Double> billow = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % n);
            double dx = to.x() - from.x();
            double dy = to.y() - from.y();
            double length = Math.hypot(dx, dy);
            int segments = Math.max(1, (int) Math.ceil(length / target));
            double fromOffset = hullOffsets.get(i);
            double toOffset = hullOffsets.get((i + 1) % n);
            boolean onYard = Math.abs(from.y() - yardB) < 1.0e-9
                    && Math.abs(to.y() - yardB) < 1.0e-9;
            double bow = onYard || length < 1.0e-12
                    ? 0.0
                    : edgeBow(length, slack, slackFraction, maxLengthFraction);
            // The hull is counter-clockwise, so (dy, -dx) is the outward
            // normal of the edge. A zero-length edge cannot happen in a convex
            // hull, but dividing by it would poison every point on the edge.
            double outA = length < 1.0e-12 ? 0.0 : dy / length;
            double outB = length < 1.0e-12 ? 0.0 : -dx / length;
            // Gravity sag, likewise zero on the yard edge (laced to the spar)
            // and on a degenerate edge. Only the part perpendicular to the
            // edge moves: that is what a rope between two tied points does.
            double sag = onYard || length < 1.0e-12
                    ? 0.0
                    : Math.min(GRAVITY_SAG_FRACTION * slack,
                            GRAVITY_SAG_MAX_FRACTION * length);
            // Gravity sag, projected onto the edge's outward normal and clamped
            // to the outward side. A full perpendicular projection can point
            // into the sheet on a slanted leech; the outline then becomes
            // concave, and the fan from the centre folds over it — which is
            // what large cloth used to show as a dent in the canvas. The part
            // that reads as a droop is the outward part.
            double gravityOut = gravityA * outA + gravityB * outB;
            double outwardSag = Math.max(0.0, gravityOut) * sag;
            double sagA = outA * outwardSag;
            double sagB = outB * outwardSag;
            // Optional out-of-plane billow towards the force (+normal). Same
            // sin profile, so it is zero at both corners too.
            double billowAmount = edgeBillow && !onYard && length > 1.0e-12
                    ? Math.min(EDGE_BILLOW_FRACTION * slack, EDGE_BILLOW_MAX_FRACTION * length)
                    : 0.0;
            // The end point belongs to the next edge, so only the interior
            // points are emitted here. s == 0 emits the hull vertex itself,
            // which is the anchor corner and therefore pinned.
            for (int s = 0; s < segments; s++) {
                double t = (double) s / segments;
                // sin(pi*t): 0 at both corners, 1 at the middle of the edge.
                double wave = Math.sin(Math.PI * t);
                baseX.add(from.x() + dx * t);
                baseY.add(from.y() + dy * t);
                dispX.add((outA * bow + sagA) * wave);
                dispY.add((outB * bow + sagB) * wave);
                scales.add(1.0);
                pinned.add(s == 0);
                base.add(fromOffset + (toOffset - fromOffset) * t);
                billow.add(billowAmount * wave);
            }
        }

        int count = baseX.size();
        double[] scale = new double[count];
        for (int i = 0; i < count; i++) {
            double dA = dispX.get(i);
            double dB = dispY.get(i);
            if (dA * dA + dB * dB < 1.0e-18) {
                scale[i] = 1.0;
                continue;
            }
            // Where the edge actually sits along the normal at this unfurl.
            // The clamp has to test that position, not the sail plane: when
            // the cloth bulges out of the plane far enough to clear the block,
            // the in-plane move is free again and the clamp must release,
            // instead of pinning the edge for as long as the block exists.
            double normalOffset = base.get(i) * unfurl + billow.get(i);
            // March out from the straight edge and stop before the first
            // blocked sample, so the cloth hangs on top of a deck instead of
            // sagging through it. Sixteen steps over the displacement is far
            // finer than the one-block obstacles this model cares about.
            double found = 1.0;
            for (int step = 1; step <= 16; step++) {
                double s = (double) step / 16.0;
                if (pointBlocked(frame, baseX.get(i) + dA * s, baseY.get(i) + dB * s,
                        normalOffset, solid, thickness)) {
                    found = (double) (step - 1) / 16.0;
                    break;
                }
            }
            scale[i] = found;
        }
        // A clamp at one point must not leave a step beside it. Lowering the
        // neighbours towards it can only move cloth closer to the straight
        // edge, which is the side the march already proved free.
        for (int pass = 0; pass < 3; pass++) {
            double[] next = new double[count];
            for (int i = 0; i < count; i++) {
                int left = (i + count - 1) % count;
                int right = (i + 1) % count;
                next[i] = Math.min(scale[i], (scale[left] + 2.0 * scale[i] + scale[right]) / 4.0);
            }
            scale = next;
        }

        List<Point2> points = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            points.add(new Point2(baseX.get(i) + dispX.get(i) * scale[i],
                    baseY.get(i) + dispY.get(i) * scale[i]));
        }

        boolean[] flags = new boolean[count];
        for (int i = 0; i < count; i++) {
            flags[i] = pinned.get(i);
        }
        double[] baseValues = new double[count];
        double[] billowValues = new double[count];
        for (int i = 0; i < count; i++) {
            baseValues[i] = base.get(i);
            billowValues[i] = billow.get(i);
        }
        return new Subdivided(points, flags, baseValues, billowValues);
    }

    /**
     * True when either face of the sheet would be inside a block at this
     * in-plane point and normal offset.
     *
     * <p>A two-point test, not the 3x3 probe the routing uses: this only has
     * to stop an in-plane move, and the routing still samples the surface
     * afterwards. {@code normalOffset} is where the cloth actually sits: an
     * edge that has billowed clear of a block must not stay clamped to the
     * plane by that block.
     */
    private static boolean pointBlocked(SailFrame frame, double a, double b, double normalOffset,
                                        SolidQuery solid, double thickness) {
        return solid.isSolid(frame.point(a, b, normalOffset + thickness))
                || solid.isSolid(frame.point(a, b, normalOffset - thickness));
    }

    /**
     * Pushes cloth vertices out of solid blocks along the sail normal.
     *
     * <p>Anchor corners are pinned, everything else may move — including the
     * rest of the outline. That asymmetry is the whole point: a sail is laced
     * to its anchors but hangs free between them, so when a beam or a railing
     * crosses the edge the cloth should bow around it rather than run straight
     * through it. Only the corners have to touch their block exactly.
     */
    private static boolean route(SailFrame frame, double[] a, double[] b, double[] offset,
                                 int spokes, int rings, boolean[] pinned, SolidQuery solid,
                                 double thickness, double probe) {
        boolean moved = false;
        for (int r = 0; r <= rings; r++) {
            boolean outline = r == rings;
            for (int i = 0; i < spokes; i++) {
                if (outline && pinned[i]) {
                    continue;
                }
                int k = r * spokes + i;
                double routed = routeOne(frame, a[k], b[k], offset[k], solid, thickness, probe);
                if (Math.abs(routed - offset[k]) > 1.0e-9) {
                    moved = true;
                }
                offset[k] = routed;
            }
        }
        return moved;
    }

    /**
     * Returns the nearest normal offset, on the <em>same side of the sail
     * plane</em>, at which the whole sheet thickness clears every block.
     *
     * <p>Staying on the same side is the important part. The old search also
     * tried the opposite side, so a belly pressed into a block could flip that
     * vertex through the plane: at a large cloth amount the patch showed as a
     * dent on one face and a spike on the other. Cloth is a surface, not a
     * rope; it may be pressed flat against an obstacle, but it does not jump
     * to the other side of itself.
     *
     * <p>Order: outward first (over the obstacle, the way the cloth was
     * already billowing), then inward towards the sail plane (pressed flat
     * against it). A vertex that cannot escape either way stays where the
     * cloth put it.
     */
    private static double routeOne(SailFrame frame, double a, double b, double offset, SolidQuery solid,
                                   double thickness, double probe) {
        if (fits(frame, a, b, offset, solid, thickness, probe)) {
            return offset;
        }
        double side = offset >= 0.0 ? 1.0 : -1.0;
        double outward = findFreeOffset(frame, a, b, offset, side, solid, thickness, probe);
        if (!Double.isNaN(outward)) {
            return outward;
        }
        double inward = findFreeOffset(frame, a, b, offset, -side, solid, thickness, probe);
        if (!Double.isNaN(inward)) {
            return inward;
        }
        // Enclosed on both sides of this half: leave the vertex where the cloth
        // put it. The cloth will be hidden inside the block, which is the
        // honest result.
        return offset;
    }

    /**
     * Searches one direction from {@code offset}, stopping before the plane.
     *
     * @param direction {@code +1} or {@code -1} along the sail normal
     * @return the offset just clear of the first obstacle, or {@link Double#NaN}
     *         when that half has no free position within {@link #MAX_ROUTE}
     */
    private static double findFreeOffset(SailFrame frame, double a, double b, double offset,
                                         double direction, SolidQuery solid, double thickness, double probe) {
        double side = offset >= 0.0 ? 1.0 : -1.0;
        for (double step = COARSE_STEP; step <= MAX_ROUTE + 1.0e-9; step += COARSE_STEP) {
            double coarse = direction * step;
            double candidate = offset + coarse;
            if (candidate * side < 0.0) {
                // This direction crosses the sail plane; the other half of the
                // sheet's own thickness is not a place this vertex can go.
                return Double.NaN;
            }
            if (!fits(frame, a, b, candidate, solid, thickness, probe)) {
                continue;
            }
            // Back off towards the block until it would be hit, so the vertex
            // lands just clear of it instead of a quarter block away.
            double refined = coarse;
            for (double back = ROUTE_STEP; back < COARSE_STEP; back += ROUTE_STEP) {
                double closer = coarse - Math.signum(coarse) * back;
                if ((offset + closer) * side < 0.0) {
                    break;
                }
                if (!fits(frame, a, b, offset + closer, solid, thickness, probe)) {
                    break;
                }
                refined = closer;
            }
            double result = offset + refined + direction * ROUTE_MARGIN;
            if (result * side < 0.0) {
                // The air margin would carry the vertex through the plane; the
                // refined position itself was already free.
                result = offset + refined;
            }
            return result;
        }
        return Double.NaN;
    }

    /**
     * True when the sheet is in air everywhere it would occupy at this
     * centre-line offset: both faces at the vertex, and at the probes around it.
     *
     * <p>Testing the probes as well as the vertex is what makes the result a
     * surface test rather than a point test. Without them a block could sit
     * exactly between two vertices, be seen by neither, and have the cloth cut
     * straight through it — which is precisely what a one-block edge did.
     */
    private static boolean fits(SailFrame frame, double a, double b, double offset, SolidQuery solid,
                                double thickness, double probe) {
        // The whole 3x3 grid around the vertex, not just the vertex and the
        // two axes through it. An axis-only cross leaves its four diagonal
        // corners unsampled, and a block corner landing exactly there slipped
        // between the probes — which on the edge of the cloth is the common
        // case, because the obstacle's face is what the edge runs along.
        for (int sa = -1; sa <= 1; sa++) {
            for (int sb = -1; sb <= 1; sb++) {
                double pa = a + sa * probe;
                double pb = b + sb * probe;
                if (solid.isSolid(frame.point(pa, pb, offset + thickness))
                        || solid.isSolid(frame.point(pa, pb, offset - thickness))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Laplacian smoothing of the billow field, outline fixed.
     *
     * <p>This is the cheap discrete stand-in for minimising the cloth's energy:
     * every vertex moves towards the average of its four grid neighbours, which
     * turns the conical profile of step 3 into a rounded, catenary-like belly.
     * The outline ring is skipped so the cloth stays tied to the anchors; its
     * own curvature is dealt with by {@link #dilate}, after the last routing
     * pass.
     */
    private static void smooth(double[] offset, int spokes, int rings) {
        double[] next = offset.clone();
        for (int pass = 0; pass < SMOOTH_PASSES; pass++) {
            for (int r = 0; r < rings; r++) {
                for (int i = 0; i < spokes; i++) {
                    int k = r * spokes + i;
                    int inward = r == 0 ? k : (r - 1) * spokes + i;
                    int outward = (r + 1) * spokes + i;
                    int left = r * spokes + (i + spokes - 1) % spokes;
                    int right = r * spokes + (i + 1) % spokes;
                    next[k] = (4.0 * offset[k] + offset[inward] + offset[outward]
                            + offset[left] + offset[right]) / 8.0;
                }
            }
            System.arraycopy(next, 0, offset, 0, offset.length);
            // Ring 0 is the same point repeated; smoothing would give each copy
            // a slightly different value and tear the fan apart.
            double centre = 0.0;
            for (int i = 0; i < spokes; i++) {
                centre += offset[spokes + i];
            }
            centre /= spokes;
            for (int i = 0; i < spokes; i++) {
                offset[i] = centre;
            }
        }
    }

    /**
     * Spreads a routing detour into a bow, over the whole sheet.
     *
     * <p>Routing is a per-vertex decision: a vertex that happens to land in a
     * beam is pushed out, while its neighbours stay where the belly put them.
     * The triangles between them still cut the beam, and the cloth reads as a
     * row of spikes. This pass spreads the detour over {@link #DILATE_PASSES}
     * passes until it is a curve — on the edge, where the eye notices the
     * silhouette, and in the interior, where a spike is just as visible.
     *
     * <p>The pass runs on the <em>difference</em> from {@code belly}, the
     * relaxed belly snapshot taken before the last routing pass, and adds it
     * back afterwards. Dilating the raw offset would instead inflate the belly
     * itself: its concave centre sits below its neighbours, so a raise-only
     * average grows it every pass and the outline creeps away from the anchors.
     * On the difference, untouched belly is exactly zero and cannot grow.
     *
     * <p>It only ever raises an offset ({@code max} of the old value and the
     * local average), which is what makes it safe to run *after* the last
     * routing pass: raising a vertex that is already in air along the normal
     * cannot put cloth back inside a block. A plain averaging pass would lower
     * the routed vertices instead and undo the routing.
     *
     * <p>Anchor corners are neither raised nor moved: they are where the sail
     * is tied.
     */
    private static void dilate(double[] offset, double[] belly, int spokes, int rings, boolean[] pinned) {
        int count = offset.length;
        double[] detour = new double[count];
        for (int k = 0; k < count; k++) {
            detour[k] = Math.max(0.0, offset[k] - belly[k]);
        }
        for (int pass = 0; pass < DILATE_PASSES; pass++) {
            for (int r = 0; r <= rings; r++) {
                boolean outline = r == rings;
                for (int i = 0; i < spokes; i++) {
                    if (outline && pinned[i]) {
                        continue;
                    }
                    int k = r * spokes + i;
                    int left = r * spokes + (i + spokes - 1) % spokes;
                    int right = r * spokes + (i + 1) % spokes;
                    // The outline spreads along the ring only. It has no
                    // neighbour beyond the edge, and the one *inside* it belongs
                    // to the belly: letting its detour in raised the edge off
                    // the anchors, which broke the outline checks outright.
                    double average;
                    if (outline) {
                        average = (2.0 * detour[k] + detour[left] + detour[right]) / 4.0;
                    } else {
                        int inward = r == 0 ? k : (r - 1) * spokes + i;
                        int outward = (r + 1) * spokes + i;
                        // Weights sum to ten and are divided by ten: any divisor
                        // smaller than the weight sum turns this raise-only pass
                        // into an amplifier, and the detour grows by that factor
                        // every pass until the cloth is metres off the frame.
                        average = (4.0 * detour[k] + 2.0 * (detour[left] + detour[right])
                                + detour[inward] + detour[outward]) / 10.0;
                    }
                    detour[k] = Math.max(detour[k], average);
                }
            }
            // Ring 0 is one point repeated; the copies must stay equal, or the
            // fan tears where it meets ring 1. Re-centring happens once per
            // pass, after the ring has been raised.
            double centre = 0.0;
            for (int i = 0; i < spokes; i++) {
                centre += detour[spokes + i];
            }
            centre /= spokes;
            for (int i = 0; i < spokes; i++) {
                detour[i] = centre;
            }
        }
        for (int k = 0; k < count; k++) {
            offset[k] = belly[k] + detour[k];
        }
    }

    /**
     * Spreads a pressed-flat patch into a shallow dimple.
     *
     * <p>Routing that flattens a blocked vertex leaves its free neighbours at
     * the full belly, which is a one-cell step; at a large cloth amount that
     * step reads as a dent at the rim of the obstacle. Lowering a vertex
     * towards its neighbours' average, never raising it, rounds that rim off.
     * Clearance is restored by the routing pass that follows, so this pass
     * does not test blocks itself.
     */
    private static void press(double[] offset, int spokes, int rings, boolean[] pinned) {
        double[] next = offset.clone();
        for (int pass = 0; pass < PRESS_PASSES; pass++) {
            for (int r = 0; r <= rings; r++) {
                boolean outline = r == rings;
                for (int i = 0; i < spokes; i++) {
                    if (outline && pinned[i]) {
                        continue;
                    }
                    int k = r * spokes + i;
                    int inward = r == 0 ? k : (r - 1) * spokes + i;
                    int outward = r == rings ? k : (r + 1) * spokes + i;
                    int left = r * spokes + (i + spokes - 1) % spokes;
                    int right = r * spokes + (i + 1) % spokes;
                    double average;
                    if (outline) {
                        average = (2.0 * offset[k] + offset[left] + offset[right]) / 4.0;
                    } else {
                        average = (4.0 * offset[k] + 2.0 * (offset[left] + offset[right])
                                + offset[inward] + offset[outward]) / 10.0;
                    }
                    next[k] = Math.min(offset[k], average);
                }
            }
            System.arraycopy(next, 0, offset, 0, offset.length);
            // Ring 0 is one point repeated per spoke; keep the copies equal.
            double centre = Double.MAX_VALUE;
            for (int i = 0; i < spokes; i++) {
                centre = Math.min(centre, offset[i]);
            }
            for (int i = 0; i < spokes; i++) {
                offset[i] = centre;
            }
        }
    }

    private static Point2 lerp(Point2 from, Point2 to, double t) {
        return new Point2(from.x() + (to.x() - from.x()) * t, from.y() + (to.y() - from.y()) * t);
    }

    private SailMesh() {
    }
}
