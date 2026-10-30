package dev.sailworks.sail;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
 *   <li>{@code normal} (n = u x d) is the sail normal, i.e. the thrust axis;</li>
 *   <li>the cloth outline is the convex hull of the anchors and mast heads
 *       projected onto that plane, in (a, b) coordinates along u and d;</li>
 *   <li>{@code area} is the hull's area, which is the area that pays stress
 *       and scales thrust.</li>
 * </ul>
 */
public final class SailGeometry {

    /** Below three distinct points there is no enclosed area. */
    public static final int MIN_ANCHORS = 3;

    /**
     * Scatter (blocks squared, summed over anchors) below which the anchors are
     * treated as lying on the yard line. One anchor half a block off the line
     * scores 0.25, so this only rejects genuinely degenerate layouts.
     */
    private static final double MIN_SPREAD = 1.0e-4;

    /** Cloth belly at the centre, as a fraction of the sheet's smaller extent. */
    private static final double BULGE_FRACTION = 0.08;

    /** Hard cap on the belly in blocks, so a huge sail does not billow absurdly. */
    private static final double MAX_BULGE = 1.0;

    /**
     * Fits the frame of one sail.
     *
     * @param axis    the yard direction, any length, non-zero
     * @param offsets anchor centres minus the frame origin, same space
     * @return the frame, or {@code null} when the anchors enclose no area
     *         (fewer than three, collinear, or all sitting on the yard line)
     */
    public static SailFrame fit(Vec3 axis, List<Vec3> offsets) {
        return fit(axis, offsets, 0);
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
        if (offsets.size() < MIN_ANCHORS || axis.lengthSqr() < 1.0e-12) {
            return null;
        }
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

        List<Point2> projected = new ArrayList<>(offsets.size());
        for (Vec3 offset : offsets) {
            projected.add(new Point2(offset.dot(u), offset.dot(down)));
        }

        List<Point2> hull = convexHull(projected);
        if (hull.size() < MIN_ANCHORS) {
            return null;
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
        double bulge = Math.min(MAX_BULGE, BULGE_FRACTION * Math.min(width, height));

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

        return new SailFrame(u, down, normal, List.copyOf(hull),
                minA, maxA, minB, maxB, yardMinA, yardMaxA, shoelaceArea(hull), bulge);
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
     * repeated closing point. {@code minA}/{@code maxA} bound the cloth;
     * {@code yardMinA}/{@code yardMaxA} bound the spar, which is the segment
     * between the mast heads and may be shorter than the cloth.
     */
    public record SailFrame(Vec3 axis, Vec3 down, Vec3 normal,
                            List<Point2> hull, double minA, double maxA,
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
