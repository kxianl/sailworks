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
 * the radius so that no triangle edge is longer than {@link #MAX_EDGE}: the
 * surface then deforms smoothly, and a single vertex moving cannot open a
 * large gap.
 *
 * <p>Build order, which is also the physical story of the cloth:
 * <ol>
 *   <li>outline: the convex hull of the anchors, every edge split into
 *       segments no longer than {@link #MAX_EDGE};</li>
 *   <li>rings: straight lines from the sheet centre to each outline point,
 *       spaced no further than {@link #MAX_EDGE} apart radially;</li>
 *   <li>billow: a membrane profile that is zero on the outline and largest at
 *       the centre, so the edge stays pinned to the anchors;</li>
 *   <li>routing: any cloth vertex that lands inside a solid block is pushed
 *       along the sail normal until it is in air — the same "go around the
 *       obstacle" rule a rope segment uses;</li>
 *   <li>relaxation: a few Laplacian passes, which is the discrete version of
 *       minimising the cloth's bending energy (a catenary-like sag rather than
 *       a cone), followed by one more routing pass so the relaxation cannot
 *       push the cloth back into a block.</li>
 * </ol>
 *
 * <p>Nothing here is specific to rendering, Sable or Create: the class takes a
 * {@link SolidQuery} callback so the same mesh can be checked without a game
 * running (see {@code scripts/geometry-check}).
 */
public final class SailMesh {

    /** Longest triangle edge, blocks. Small enough that a hole cannot be large. */
    public static final double MAX_EDGE = 1.0;

    /** Cap on radial subdivisions; bounds the vertex count on huge sails. */
    public static final int MAX_RINGS = 10;

    /** Cap on outline subdivisions, i.e. the number of spokes. */
    public static final int MAX_SPOKES = 72;

    /** Hard vertex budget; a ring is dropped until the mesh fits. */
    public static final int MAX_VERTICES = 900;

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

    /** How far a vertex may be pushed to get around a block, blocks. */
    private static final double MAX_ROUTE = 2.5;

    /** Laplacian smoothing passes; 3 removes the cone artefact without over-flattening. */
    private static final int SMOOTH_PASSES = 3;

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
        double thickness = Mth.clamp(halfThickness, MIN_HALF_THICKNESS, MAX_HALF_THICKNESS);
        List<Point2> hull = frame.hull();
        if (hull.size() < SailGeometry.MIN_ANCHORS) {
            return Mesh.EMPTY;
        }

        Subdivided subdivided = subdivide(hull);
        List<Point2> outline = subdivided.points();
        boolean[] pinned = subdivided.pinned();
        int spokes = outline.size();

        double centreA = 0.0;
        double centreB = 0.0;
        for (Point2 point : outline) {
            centreA += point.x();
            centreB += point.y();
        }
        centreA /= spokes;
        centreB /= spokes;
        Point2 centre = new Point2(centreA, centreB);

        double maxRadius = 0.0;
        for (Point2 point : outline) {
            maxRadius = Math.max(maxRadius, Math.hypot(point.x() - centreA, point.y() - centreB));
        }
        if (maxRadius < 1.0e-6) {
            return Mesh.EMPTY;
        }

        int rings = Mth.clamp((int) Math.ceil(maxRadius / MAX_EDGE), 2, MAX_RINGS);
        while (rings > 2 && (rings + 1) * spokes > MAX_VERTICES) {
            rings--;
        }

        int rows = rings + 1;
        double[] a = new double[rows * spokes];
        double[] b = new double[rows * spokes];
        double[] offset = new double[rows * spokes];

        double yard = frame.minB();
        double belly = frame.bulge() * unfurl;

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
                // sin over [0, pi/2]: 0 at the outline, 1 at the centre.
                offset[k] = belly * Math.sin(Math.PI * 0.5 * (1.0 - t));
            }
        }

        route(frame, a, b, offset, spokes, rings, pinned, solid, thickness);
        smooth(offset, spokes, rings);
        // The relaxation can drag a vertex back into the block it had just been
        // pushed out of, so routing runs once more, afterwards.
        route(frame, a, b, offset, spokes, rings, pinned, solid, thickness);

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
     * The outline, plus which of its points are anchor corners.
     *
     * @param points the outline, counter-clockwise
     * @param pinned {@code pinned[i]} is true where {@code points[i]} is a hull
     *               vertex, i.e. an anchor: those are the points that must not
     *               move no matter what is in the way
     */
    private record Subdivided(List<Point2> points, boolean[] pinned) {
    }

    /**
     * Splits every hull edge so no segment exceeds {@link #MAX_EDGE}.
     *
     * <p>Also enforces {@link #MAX_SPOKES} by lengthening the target edge for
     * every edge, so a very large sail degrades to slightly coarser triangles
     * instead of an unbounded vertex count.
     */
    private static Subdivided subdivide(List<Point2> hull) {
        int n = hull.size();
        double total = 0.0;
        for (int i = 0; i < n; i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % n);
            total += Math.hypot(to.x() - from.x(), to.y() - from.y());
        }
        double target = MAX_EDGE;
        if (total > 0.0 && total / target > MAX_SPOKES) {
            target = total / MAX_SPOKES;
        }

        List<Point2> points = new ArrayList<>();
        List<Boolean> pinned = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % n);
            double length = Math.hypot(to.x() - from.x(), to.y() - from.y());
            int segments = Math.max(1, (int) Math.ceil(length / target));
            // The end point belongs to the next edge, so only the interior
            // points are emitted here. s == 0 emits the hull vertex itself,
            // which is the anchor corner and therefore pinned.
            for (int s = 0; s < segments; s++) {
                points.add(lerp(from, to, (double) s / segments));
                pinned.add(s == 0);
            }
        }
        boolean[] flags = new boolean[pinned.size()];
        for (int i = 0; i < flags.length; i++) {
            flags[i] = pinned.get(i);
        }
        return new Subdivided(points, flags);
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
    private static void route(SailFrame frame, double[] a, double[] b, double[] offset,
                              int spokes, int rings, boolean[] pinned, SolidQuery solid,
                              double thickness) {
        for (int r = 0; r <= rings; r++) {
            boolean outline = r == rings;
            for (int i = 0; i < spokes; i++) {
                if (outline && pinned[i]) {
                    continue;
                }
                int k = r * spokes + i;
                offset[k] = routeOne(frame, a[k], b[k], offset[k], solid, thickness);
            }
        }
    }

    /**
     * Returns the nearest normal offset at which the whole sheet thickness
     * clears every block.
     *
     * <p>Both sides are tried, starting with the side the vertex already
     * billows towards, so the cloth routes around an obstacle the way a rope
     * does: over the nearer face rather than through the block. The step is
     * deliberately small: a coarse step lands the vertex wherever the first
     * free sample happened to be, which makes the cloth hug obstacles in
     * visible stair-steps.
     */
    private static double routeOne(SailFrame frame, double a, double b, double offset, SolidQuery solid,
                                   double thickness) {
        if (fits(frame, a, b, offset, solid, thickness)) {
            return offset;
        }
        double preferred = offset >= 0.0 ? 1.0 : -1.0;
        for (double step = ROUTE_STEP; step <= MAX_ROUTE; step += ROUTE_STEP) {
            double near = offset + preferred * step;
            if (fits(frame, a, b, near, solid, thickness)) {
                return near + preferred * ROUTE_MARGIN;
            }
            double far = offset - preferred * step;
            if (fits(frame, a, b, far, solid, thickness)) {
                return far - preferred * ROUTE_MARGIN;
            }
        }
        // Enclosed on both sides: leave the vertex where the cloth put it. The
        // cloth will be hidden inside the block, which is the honest result.
        return offset;
    }

    /**
     * True when neither face of the sheet, at this centre-line offset, is
     * inside a block.
     */
    private static boolean fits(SailFrame frame, double a, double b, double offset, SolidQuery solid,
                                double thickness) {
        return !solid.isSolid(frame.point(a, b, offset + thickness))
                && !solid.isSolid(frame.point(a, b, offset - thickness));
    }

    /**
     * Laplacian smoothing of the billow field, outline fixed.
     *
     * <p>This is the cheap discrete stand-in for minimising the cloth's energy:
     * every vertex moves towards the average of its four grid neighbours, which
     * turns the conical profile of step 3 into a rounded, catenary-like belly.
     * The outline ring is skipped so the cloth stays tied to the anchors.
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

    private static Point2 lerp(Point2 from, Point2 to, double t) {
        return new Point2(from.x() + (to.x() - from.x()) * t, from.y() + (to.y() - from.y()) * t);
    }

    private SailMesh() {
    }
}
