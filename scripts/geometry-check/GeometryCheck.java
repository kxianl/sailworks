import dev.sailworks.sail.SailGeometry;
import dev.sailworks.sail.SailGeometry.Point2;
import dev.sailworks.sail.SailGeometry.SailFrame;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Standalone sanity check for {@link SailGeometry}.
 *
 * <p>Not a JUnit test: the build has no test source set wired to Minecraft, and
 * the geometry is the one part of the mod that can be checked without a game.
 * Compile and run it against Gradle's compile classpath (see run.sh).
 */
public final class GeometryCheck {

    private static int failures;

    public static void main(String[] args) {
        // 2 blocks wide, 3 blocks tall square sail hung under a horizontal
        // yard: the controller sits at the middle of the head, the anchors are
        // the four corners.
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));

        SailFrame horizontal = SailGeometry.fit(new Vec3(1, 0, 0), square);
        check("square: a frame exists", horizontal != null, null);
        if (horizontal != null) {
            check("square: area is width * height", near(horizontal.area(), 12.0), horizontal.area());
            check("square: hull keeps four corners", horizontal.hull().size() == 4, horizontal.hull().size());
            // The yard is +X and the sail hangs -Y, so the normal is +X x -Y.
            expectVector("square: down", horizontal.down(), new Vec3(0, -1, 0));
            expectVector("square: normal", horizontal.normal(), new Vec3(0, 0, -1));
            check("square: width", near(horizontal.width(), 4.0), horizontal.width());
            check("square: height", near(horizontal.height(), 3.0), horizontal.height());
            check("square: outward vertices sit on their anchors",
                    outlineMatchesAnchors(horizontal, square), horizontal.hull());
        }

        // The same cloth on a vertical stay: the plane still comes from the
        // anchors, which is the case the old centroid-based code could not
        // handle at all.
        SailFrame vertical = SailGeometry.fit(new Vec3(0, 1, 0), square);
        check("vertical stay: a frame exists", vertical != null, null);
        if (vertical != null) {
            check("vertical stay: area", near(vertical.area(), 12.0), vertical.area());
            check("vertical stay: hull keeps four corners", vertical.hull().size() == 4,
                    vertical.hull().size());
            check("vertical stay: normal is perpendicular to the axis",
                    near(vertical.normal().dot(new Vec3(0, 1, 0)), 0.0),
                    vertical.normal().dot(new Vec3(0, 1, 0)));
            check("vertical stay: normal stays in the sail's plane",
                    near(Math.abs(vertical.normal().z), 1.0), vertical.normal());
        }

        // Three anchors: a 3x3 right triangle, half the enclosing square.
        SailFrame triangle = SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                new Vec3(0, 0, 0), new Vec3(0, -3, 0), new Vec3(3, -3, 0)));
        check("triangle: a frame exists", triangle != null, null);
        if (triangle != null) {
            check("triangle: area is half the box", near(triangle.area(), 4.5), triangle.area());
            check("triangle: hull keeps three corners", triangle.hull().size() == 3,
                    triangle.hull().size());
        }

        // An interior anchor must not inflate the hull or the area.
        SailFrame withInterior = SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0),
                new Vec3(0, -1.5, 0)));
        check("interior anchor: area unchanged",
                withInterior != null && near(withInterior.area(), 12.0),
                withInterior == null ? null : withInterior.area());
        check("interior anchor: hull still four points",
                withInterior != null && withInterior.hull().size() == 4,
                withInterior == null ? null : withInterior.hull().size());

        // Anchors offset along the sail normal: the fitted plane drops that
        // component, so the sail area is the projected area and does not grow
        // just because a block was placed half a block deep.
        SailFrame offPlane = SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                new Vec3(-2, 0, 0.5), new Vec3(2, 0, -0.5),
                new Vec3(-2, -3, 0.5), new Vec3(2, -3, -0.5)));
        check("off-plane anchors: area is the projected area",
                offPlane != null && near(offPlane.area(), 12.0),
                offPlane == null ? null : offPlane.area());

        // Degenerate layouts: on the yard line, and fewer than three anchors.
        check("anchors on the yard line: no frame",
                SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                        new Vec3(0, 0, 0), new Vec3(1, 0, 0), new Vec3(2, 0, 0))) == null, null);
        check("two anchors: no frame",
                SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                        new Vec3(0, -1, 0), new Vec3(0, -2, 0))) == null, null);

        // Flipping the controller around reverses the thrust direction but not
        // the sail itself.
        SailFrame flipped = SailGeometry.fit(new Vec3(-1, 0, 0), square);
        check("flipped controller: frame exists", flipped != null, null);
        if (flipped != null && horizontal != null) {
            expectVector("flipped controller: normal reverses", flipped.normal(),
                    horizontal.normal().scale(-1));
            check("flipped controller: area unchanged", near(flipped.area(), horizontal.area()),
                    flipped.area());
        }

        // Hull of a triangle keeps every corner.
        List<Point2> hull = SailGeometry.convexHull(List.of(
                new Point2(0, 0), new Point2(2, 0), new Point2(0, 2)));
        check("triangle hull keeps three points", hull.size() == 3, hull.size());

        System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
        if (failures != 0) {
            System.exit(1);
        }
    }

    /**
     * Every hull vertex must map back onto one of the anchor offsets: that is
     * the "the cloth edge touches the anchor blocks" property.
     */
    private static boolean outlineMatchesAnchors(SailFrame frame, List<Vec3> anchors) {
        for (Point2 point : frame.hull()) {
            Vec3 mapped = frame.point(point.x(), point.y(), 0.0);
            boolean matched = false;
            for (Vec3 anchor : anchors) {
                if (mapped.distanceTo(anchor) < 1.0e-9) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    private static boolean near(double actual, double expected) {
        return Math.abs(actual - expected) < 1.0e-9;
    }

    private static void expectVector(String name, Vec3 actual, Vec3 expected) {
        check(name, actual.distanceTo(expected) < 1.0e-9, actual + " (expected " + expected + ")");
    }

    private static void check(String name, boolean ok, Object detail) {
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name + ": " + detail);
        } else {
            System.out.println("ok   " + name);
        }
    }

    private GeometryCheck() {
    }
}
