package dev.sailworks.sail;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Plane geometry for the anchor polygon.
 *
 * <p>All inputs are in sub-level block space; one block is one unit, so an area
 * of {@code 12.0} means twelve blocks squared. The sail *surface* is the convex
 * hull of the projected anchor centres; anchors do not have to be coplanar,
 * only roughly in plane.
 *
 * <p>The sail plane is the plane that contains the controller's rotation axis
 * (the furling "yard", which is what the kinetic input turns) and the direction
 * from the controller to the anchor centroid. That is why the anchors, not a
 * fixed block face, decide which way the sail hangs. Thrust acts along this
 * plane's normal.
 */
public final class SailGeometry {

    /** Below three distinct points there is no enclosed area. */
    public static final int MIN_ANCHORS = 3;

    /**
     * Normal of the plane spanned by the rotation axis and the direction towards
     * the anchor centroid.
     *
     * @return unit normal; when the centroid lies on the axis (degenerate, the
     *         anchors give no "down" direction) any perpendicular of the axis is
     *         returned so callers still get a usable frame.
     */
    public static Vec3 planeNormal(Vec3 axis, Vec3 origin, Vec3 centroid) {
        Vec3 along = centroid.subtract(origin);
        Vec3 cross = axis.normalize().cross(along);
        return cross.lengthSqr() < 1.0e-6 ? perpendicular(axis) : cross.normalize();
    }

    /**
     * Area enclosed by the anchor centres, projected onto the plane through
     * {@code origin} with normal {@code normal}.
     *
     * @return area in blocks squared, never negative; {@code 0} when fewer than
     *         three anchors are present or all of them are collinear.
     */
    public static double enclosedArea(List<Vec3> anchors, Vec3 origin, Vec3 normal) {
        if (anchors.size() < MIN_ANCHORS) {
            return 0.0;
        }

        // Project onto a 2D basis of the sail plane. Coplanarity is not required:
        // projecting drops the distance along the normal, which is exactly the
        // component the sail cannot span.
        Vec3 n = normal.normalize();
        Vec3 u = perpendicular(n);
        Vec3 v = n.cross(u);

        List<Point2> projected = new ArrayList<>(anchors.size());
        for (Vec3 anchor : anchors) {
            Vec3 relative = anchor.subtract(origin);
            projected.add(new Point2(relative.dot(u), relative.dot(v)));
        }

        List<Point2> hull = convexHull(projected);
        return hull.size() < MIN_ANCHORS ? 0.0 : shoelaceArea(hull);
    }

    /**
     * Andrew's monotone chain. Returns the hull counter-clockwise with the
     * leftmost-lowest point first and no repeated closing point.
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
    static Vec3 perpendicular(Vec3 n) {
        Vec3 candidate = Math.abs(n.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        return n.cross(candidate).normalize();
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
