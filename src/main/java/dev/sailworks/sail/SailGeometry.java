package dev.sailworks.sail;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fits a sail frame and its cloth outline to a controller and its anchors.
 *
 * <p>Everything here is relative to the controller's centre, in blocks; the
 * caller adds its own world-space origin. One block is one unit, so an area of
 * {@code 12.0} means twelve blocks squared.
 *
 * <p>Why the plane is fitted from the anchors rather than from the direction
 * "controller to anchor centroid": a square sail hung symmetrically under its
 * yard has its centroid on the yard line. That direction is then zero, and the
 * old formula produced no "down" at all. The anchors themselves always carry
 * the information — the plane that contains the yard and captures the most of
 * their spread is the cloth's plane.
 *
 * <p>Model:
 * <ul>
 *   <li>{@code axis} (u) is the furling yard: the line through the two mast
 *       heads, or the controller's rotation axis when no yard is bound;</li>
 *   <li>{@code down} (d) is the in-plane direction the anchors spread along;</li>
 *   <li>{@code normal} (n = u x d, flipped when the controller faces the other
 *       way) is the sail normal, i.e. the thrust axis;</li>
 *   <li>the cloth outline is the convex hull of the anchors and mast heads
 *       projected onto that plane, in (a, b) coordinates along u and d;</li>
 *   <li>each hull corner also keeps its distance <em>from</em> the plane,
 *       because a real anchor is never exactly coplanar with the others: the
 *       cloth has to reach that block, not the point it projects to;</li>
 *   <li>{@code area} is the hull's area, which is the area that pays stress
 *       and scales thrust.</li>
 * </ul>
 */
public final class SailGeometry {

    /**
     * Below three distinct outline points there is no enclosed area.
     *
     * <p>The count is anchors <em>plus</em> mast heads, not anchors alone: the
     * mast heads are part of the outline (see {@link #fit}), so two mast heads
     * and one anchor already form a triangular sail, and so do one mast head
     * and two anchors. Three anchors were only required before mast heads
     * existed, when they were the only points a player could place.
     */
    public static final int MIN_OUTLINE_POINTS = 3;

    /**
     * Scatter (blocks squared, summed over anchors) below which the anchors are
     * treated as lying on the yard line. One anchor half a block off the line
     * scores 0.25, so this only rejects genuinely degenerate layouts.
     */
    private static final double MIN_SPREAD = 1.0e-4;

    /**
     * How far the controller facing has to lean out of the sail plane before it
     * is allowed to decide which side of the cloth is the front.
     *
     * <p>{@code sin(6 deg)}: below this the facing is essentially in the plane
     * and flipping the sail on floating-point noise would make the normal flicker.
     */
    private static final double FACE_ALIGNMENT_MIN = 0.1;

    /**
     * How much cloth one sail may carry, as a multiple of the outline's area.
     *
     * <p>1.0 means "just enough cloth to cover the outline flat": the sheet is
     * taut. Above that the cloth is slack and has to go somewhere, and the only
     * place it can go is out along the sail normal, so the belly is a direct
     * consequence of how much cloth there is instead of a magic constant.
     */
    public static final double MIN_CLOTH = 1.0;
    public static final double MAX_CLOTH = 2.0;

    /** Enough slack out of the box that a fresh sail reads as a sail. */
    public static final double DEFAULT_CLOTH = 1.1;

    /**
     * Extra surface area per block squared of belly height, dimensionless.
     *
     * <p>From the bulge profile the mesh uses, {@code z(r) = h cos(pi r / 2R)}:
     * {@code A = A0 + 1/2 * integral |grad z|^2 = A0 + 2.72 h^2} to second
     * order (the coefficient is {@code 1.104 * (pi/2)^2}). It is size
     * independent, which is why a big sail with the same cloth fraction has a
     * deeper belly: h grows as the square root of the extra cloth.
     */
    private static final double AREA_PER_BELLY = 2.7239;

    /**
     * Hard cap on the belly as a fraction of the sheet's smaller extent.
     *
     * <p>1.0 means the dome may be as deep as the sheet is wide. Anything below
     * that made the top of the cloth slider inert: a 10x10 sail at 200% cloth
     * asks for a belly of about six blocks, and the old fixed cap of 1.5 blocks
     * flattened every setting above roughly 110% onto the same shape.
     *
     * <p>The fraction is a game-feel number, not a physical one. It is scale
     * free on purpose, so the slider spans the same visual range on a dinghy
     * sail and on a ship-of-the-line sail.
     */
    private static final double MAX_BULGE_FRACTION = 1.0;

    /**
     * Fits the frame of one sail.
     *
     * @param axis    the yard direction, any length, non-zero
     * @param offsets anchor centres minus the frame origin, same space
     * @return the frame, or {@code null} when the anchors enclose no area
     *         (fewer than three, collinear, or all sitting on the yard line)
     */
    public static SailFrame fit(Vec3 axis, List<Vec3> offsets) {
        return fit(axis, offsets, SailOptions.DEFAULT);
    }

    /**
     * Fits the frame of one sail, with the yard given explicitly.
     *
     * <p>The yard is the physical spar the cloth hangs from, so where it starts
     * and ends is a property of the rig, not of the anchor hull: a sail whose
     * anchors reach past both mast heads still has a yard only as long as the
     * masts. Pass the mast offsets as the first {@code yardCount} entries of
     * {@link #offsets} — keeping them in the same list means the yard points and
     * the hull can never disagree about which blocks they are.
     *
     * @param axis     the yard direction, any length, non-zero
     * @param offsets  anchor centres minus the frame origin, same space; the
     *                 first {@code yardCount} entries are the mast heads
     * @param yardCount how many leading entries of {@code offsets} are mast
     *                  heads; below two there is no yard and the whole hull
     *                  width is used, which is what a sail hung from a single
     *                  point did before masts existed
     * @return the frame, or {@code null} when the anchors enclose no area
     */
    public static SailFrame fit(Vec3 axis, List<Vec3> offsets, int yardCount) {
        return fit(axis, offsets, new SailOptions(yardCount, null, DEFAULT_CLOTH));
    }

    /**
     * Fits the frame with everything the player can adjust.
     *
     * @param options the yard length, the controller facing and the cloth
     *                amount; see {@link SailOptions}
     * @return the frame, or {@code null} when the anchors enclose no area
     */
    public static SailFrame fit(Vec3 axis, List<Vec3> offsets, SailOptions options) {
        if (offsets.size() < MIN_OUTLINE_POINTS || axis.lengthSqr() < 1.0e-12) {
            return null;
        }
        int yardCount = options.yardCount();
        Vec3 u = axis.normalize();

        // Work in the plane perpendicular to the yard: the sail plane must
        // contain u, so the only freedom left is which direction "down" takes.
        Vec3 e1 = perpendicular(u);
        Vec3 e2 = u.cross(e1);

        List<Vec3> across = new ArrayList<>(offsets.size());
        double s11 = 0.0;
        double s12 = 0.0;
        double s22 = 0.0;
        for (Vec3 offset : offsets) {
            Vec3 w = offset.subtract(u.scale(offset.dot(u)));
            across.add(w);
            double p = w.dot(e1);
            double q = w.dot(e2);
            s11 += p * p;
            s12 += p * q;
            s22 += q * q;
        }

        // Principal axes of the 2x2 scatter matrix. The major axis is the
        // direction the anchors spread along; the minor axis is the direction
        // the sail plane drops, which is exactly the plane's normal.
        double trace = s11 + s22;
        double diff = s11 - s22;
        double root = Math.sqrt(diff * diff + 4.0 * s12 * s12);
        double major = 0.5 * (trace + root);
        if (major < MIN_SPREAD) {
            return null;
        }
        double[] direction = majorAxis(s11, s12, s22, major);
        Vec3 down = e1.scale(direction[0]).add(e2.scale(direction[1])).normalize();

        // Point the frame at the anchors. A sail that is symmetric about the
        // yard sums to zero; fall back to "prefer downwards" so the normal is
        // still deterministic and identical on client and server.
        double sum = 0.0;
        for (Vec3 w : across) {
            sum += w.dot(down);
        }
        boolean flip = Math.abs(sum) > 1.0e-6 ? sum < 0.0 : down.y > 0.0;
        if (flip) {
            down = down.scale(-1.0);
        }
        Vec3 normal = u.cross(down).normalize();

        // The controller's facing decides which side is the front: it is the
        // one part of the rig a player can rotate after the fact, and "the sail
        // pushes the way the controller points" is a rule you can see without
        // reading a manual. Only the normal flips — `down` still points from
        // the yard towards the cloth, because the cloth hangs from the yard no
        // matter which way the controller happens to face. That makes the frame
        // left-handed when it flips, which is harmless: nothing derives the
        // normal from the winding, and the renderer supplies it per vertex.
        //
        // Facing is ignored when it lies in the sail plane (alignment ~ 0): it
        // then says nothing about which side is front, and following it would
        // just be noise.
        Vec3 facing = options.facing();
        if (facing != null && facing.lengthSqr() > 1.0e-12) {
            double alignment = normal.dot(facing.normalize());
            if (Math.abs(alignment) > FACE_ALIGNMENT_MIN && alignment < 0.0) {
                normal = normal.scale(-1.0);
            }
        }

        List<Point2> projected = new ArrayList<>(offsets.size());
        for (Vec3 offset : offsets) {
            projected.add(new Point2(offset.dot(u), offset.dot(down)));
        }

        List<Point2> hull = convexHull(projected);
        if (hull.size() < MIN_OUTLINE_POINTS) {
            return null;
        }

        // The projection above dropped every anchor's component along the
        // normal, which is precisely the gap between a cloth corner and the
        // block it is tied to. An anchor far above or below the plane of the
        // others projected to a corner that floats in front of it — the cloth
        // reached the right (a, b) but the wrong depth. Carry that component
        // per hull corner so the mesh can pull each corner onto its block.
        //
        // Two anchors cannot project to the same (a, b) unless they are stacked
        // along the normal. The cloth can only be at one depth there, so the
        // larger displacement wins: it is the block the player can see the
        // cloth missing.
        Map<Point2, Double> normalOffset = new HashMap<>();
        for (Vec3 offset : offsets) {
            Point2 projectedPoint = new Point2(offset.dot(u), offset.dot(down));
            double along = offset.dot(normal);
            normalOffset.merge(projectedPoint, along,
                    (first, second) -> Math.abs(second) > Math.abs(first) ? second : first);
        }
        List<Double> hullOffsets = new ArrayList<>(hull.size());
        for (Point2 point : hull) {
            hullOffsets.add(normalOffset.getOrDefault(point, 0.0));
        }

        double minA = Double.MAX_VALUE;
        double maxA = -Double.MAX_VALUE;
        double minB = Double.MAX_VALUE;
        double maxB = -Double.MAX_VALUE;
        for (Point2 point : hull) {
            minA = Math.min(minA, point.x());
            maxA = Math.max(maxA, point.x());
            minB = Math.min(minB, point.y());
            maxB = Math.max(maxB, point.y());
        }

        double width = maxA - minA;
        double height = maxB - minB;
        double area = shoelaceArea(hull);

        // Slack cloth has nowhere to go but out of the plane. Solving
        // (cloth - 1) * area = AREA_PER_BELLY * h^2 for h is the whole
        // quantification of "how much cloth does this sail have": doubling the
        // cloth fraction quadruples the belly.
        double extra = Math.max(0.0, Math.min(MAX_CLOTH, options.cloth()) - 1.0) * area;
        double bulge = Math.sqrt(extra / AREA_PER_BELLY);
        // The only cap left is the sheet's own size: a bag deeper than the
        // cloth is wide stops reading as cloth and starts reading as a balloon,
        // and one depth in blocks cannot serve both a 3-block and a 30-block
        // sail. See MAX_BULGE_FRACTION for why the old fixed cap was removed.
        bulge = Math.min(bulge, MAX_BULGE_FRACTION * Math.min(width, height));

        // The yard is the span between the mast heads, not the hull width: the
        // spar is something the player placed, and a cloth that overhangs it
        // still hangs from the spar.
        double yardMinA = minA;
        double yardMaxA = maxA;
        if (yardCount >= 2 && yardCount <= offsets.size()) {
            yardMinA = Double.MAX_VALUE;
            yardMaxA = -Double.MAX_VALUE;
            for (int i = 0; i < yardCount; i++) {
                double a = offsets.get(i).dot(u);
                yardMinA = Math.min(yardMinA, a);
                yardMaxA = Math.max(yardMaxA, a);
            }
        }

        return new SailFrame(u, down, normal, List.copyOf(hull), List.copyOf(hullOffsets),
                minA, maxA, minB, maxB, yardMinA, yardMaxA, area, bulge);
    }

    /**
     * The parts of the rig the player can change without moving a block.
     *
     * @param yardCount how many leading entries of the offsets are mast heads
     * @param facing    the controller's facing, or {@code null} to let the
     *                  anchors decide which side of the cloth is the front;
     *                  when it is not parallel to the sail plane, the sail
     *                  bellies and pushes along it
     * @param cloth     cloth carried, as a multiple of the outline area; 1.0 is
     *                  a taut flat sheet, 2.0 is twice the cloth the outline
     *                  needs. Clamped to {@code [MIN_CLOTH, MAX_CLOTH]}
     */
    public record SailOptions(int yardCount, @Nullable Vec3 facing, double cloth) {

        /** What a sail with no yard and no cloth setting used to get. */
        public static final SailOptions DEFAULT = new SailOptions(0, null, DEFAULT_CLOTH);
    }

    /**
     * The furling axis implied by a yard: the direction from one mast head to
     * the other.
     *
     * <p>Falls back to {@code fallback} when the two masts are in the same
     * place, which cannot happen with two distinct blocks but does happen while
     * only one mast is bound and the second slot is empty.
     *
     * @param from centre of the first mast head
     * @param to   centre of the second mast head
     * @param fallback direction to use when the yard is degenerate
     */
    public static Vec3 yardAxis(Vec3 from, Vec3 to, Vec3 fallback) {
        Vec3 along = to.subtract(from);
        return along.lengthSqr() > 1.0e-12 ? along : fallback;
    }

    /**
     * The fitted sail, all vectors relative to the frame origin (the first mast
     * head, or the controller when no yard is bound).
     *
     * <p>{@code hull} is counter-clockwise in the (a, b) plane and has no
     * repeated closing point. {@code hullOffsets} is parallel to it: the
     * normal component of the anchor that produced each corner, in blocks, so
     * {@code point(hull[i].x, hull[i].y, hullOffsets[i])} is the anchor's
     * centre itself. It is zero for a rig whose anchors all lie in one plane.
     * {@code minA}/{@code maxA} bound the cloth; {@code yardMinA}/{@code
     * yardMaxA} bound the spar, which is the segment between the mast heads and
     * may be shorter than the cloth.
     */
    public record SailFrame(Vec3 axis, Vec3 down, Vec3 normal,
                            List<Point2> hull, List<Double> hullOffsets,
                            double minA, double maxA,
                            double minB, double maxB, double yardMinA, double yardMaxA,
                            double area, double bulge) {

        /** Sheet extent along the yard, blocks. */
        public double width() {
            return maxA - minA;
        }

        /** Spar length, blocks. */
        public double yardLength() {
            return yardMaxA - yardMinA;
        }

        /** Sheet extent away from the yard, blocks. */
        public double height() {
            return maxB - minB;
        }

        /** Maps an (a, b) point plus a normal offset to a position. */
        public Vec3 point(double a, double b, double normalOffset) {
            return axis.scale(a).add(down.scale(b)).add(normal.scale(normalOffset));
        }
    }

    /**
     * Andrew's monotone chain. Returns the hull counter-clockwise in the
     * (x, y) plane with the leftmost-lowest point first and no repeated closing
     * point. Collinear points are dropped, so a degenerate set returns fewer
     * than three points rather than a zero-area polygon.
     */
    public static List<Point2> convexHull(List<Point2> points) {
        List<Point2> sorted = new ArrayList<>(points);
        sorted.sort(Comparator.comparingDouble(Point2::x).thenComparingDouble(Point2::y));
        if (sorted.size() < 3) {
            return sorted;
        }

        List<Point2> lower = new ArrayList<>();
        for (Point2 p : sorted) {
            while (lower.size() >= 2 && cross(lower.get(lower.size() - 2), lower.get(lower.size() - 1), p) <= 0) {
                lower.remove(lower.size() - 1);
            }
            lower.add(p);
        }

        List<Point2> upper = new ArrayList<>();
        for (int i = sorted.size() - 1; i >= 0; i--) {
            Point2 p = sorted.get(i);
            while (upper.size() >= 2 && cross(upper.get(upper.size() - 2), upper.get(upper.size() - 1), p) <= 0) {
                upper.remove(upper.size() - 1);
            }
            upper.add(p);
        }

        // Drop the duplicated endpoints shared by the two chains.
        lower.remove(lower.size() - 1);
        upper.remove(upper.size() - 1);
        lower.addAll(upper);
        return lower;
    }

    static double shoelaceArea(List<Point2> hull) {
        double doubled = 0.0;
        for (int i = 0; i < hull.size(); i++) {
            Point2 a = hull.get(i);
            Point2 b = hull.get((i + 1) % hull.size());
            doubled += a.x() * b.y() - b.x() * a.y();
        }
        return Math.abs(doubled) * 0.5;
    }

    /** Any unit vector orthogonal to {@code n}. */
    public static Vec3 perpendicular(Vec3 n) {
        Vec3 candidate = Math.abs(n.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        return n.cross(candidate).normalize();
    }

    /**
     * Unit eigenvector of the symmetric matrix {@code [[s11, s12], [s12, s22]]}
     * for the (already known) larger eigenvalue.
     */
    private static double[] majorAxis(double s11, double s12, double s22, double major) {
        double x = s12;
        double y = major - s11;
        if (Math.abs(x) < 1.0e-12 && Math.abs(y) < 1.0e-12) {
            // Diagonal matrix: the larger diagonal entry is the major axis.
            return s11 >= s22 ? new double[]{1.0, 0.0} : new double[]{0.0, 1.0};
        }
        double length = Math.hypot(x, y);
        return new double[]{x / length, y / length};
    }

    private static double cross(Point2 o, Point2 a, Point2 b) {
        return (a.x() - o.x()) * (b.y() - o.y()) - (a.y() - o.y()) * (b.x() - o.x());
    }

    /** A point in the 2D sail plane, in blocks. */
    public record Point2(double x, double y) {
    }

    private SailGeometry() {
    }
}
