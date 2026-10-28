import dev.sailworks.sail.SailGeometry;
import dev.sailworks.sail.SailGeometry.Point2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Standalone sanity check for {@link SailGeometry}.
 *
 * <p>Not a JUnit test: the build has no test source set wired to Minecraft, and
 * the geometry is the one part of the mod that can be checked without a game.
 * Compile and run it against the merged Minecraft jar (see run.sh).
 */
public final class GeometryCheck {

    private static int failures;

    public static void main(String[] args) {
        // 3-4-5 triangle in the XY plane, origin at the corner.
        areaCase("3-4-5 triangle", 6.0,
                Vec3.ZERO, new Vec3(0, 0, 1),
                List.of(Vec3.ZERO, new Vec3(3, 0, 0), new Vec3(0, 4, 0)));

        // 2x2 square, origin at its centre, normal along Y.
        areaCase("2x2 square", 4.0,
                Vec3.ZERO, new Vec3(0, 1, 0),
                List.of(new Vec3(-1, 0, -1), new Vec3(1, 0, -1),
                        new Vec3(1, 0, 1), new Vec3(-1, 0, 1)));

        // Same square, but the anchors are half a block off the plane: the
        // normal component must be dropped, not counted.
        areaCase("2x2 square with plane offsets", 4.0,
                Vec3.ZERO, new Vec3(0, 1, 0),
                List.of(new Vec3(-1, 0.5, -1), new Vec3(1, -0.5, -1),
                        new Vec3(1, 0.5, 1), new Vec3(-1, -0.5, 1)));

        // Collinear anchors enclose nothing.
        areaCase("collinear", 0.0,
                Vec3.ZERO, new Vec3(0, 1, 0),
                List.of(new Vec3(0, 0, 0), new Vec3(1, 0, 0), new Vec3(2, 0, 0)));

        // Interior points must not inflate the hull.
        areaCase("square with an interior point", 4.0,
                Vec3.ZERO, new Vec3(0, 1, 0),
                List.of(new Vec3(-1, 0, -1), new Vec3(1, 0, -1), new Vec3(1, 0, 1),
                        new Vec3(-1, 0, 1), new Vec3(0, 0, 0)));

        // Plane normal is axis x towards: axis +Z, towards +X -> +Y. The sign is
        // what decides which way the sail pushes, and flipping the controller's
        // facing flips it.
        Vec3 normal = SailGeometry.planeNormal(new Vec3(0, 0, 1), Vec3.ZERO, new Vec3(1, 0, 0));
        expectVector("normal of (Z, +X)", normal, new Vec3(0, 1, 0));

        // Degenerate: the centroid lies on the axis. Still a unit vector.
        Vec3 degenerate = SailGeometry.planeNormal(new Vec3(0, 1, 0), Vec3.ZERO, new Vec3(0, 5, 0));
        check("degenerate normal is unit length", Math.abs(degenerate.length() - 1.0) < 1.0e-9, degenerate);
        check("degenerate normal is perpendicular to the axis",
                Math.abs(degenerate.dot(new Vec3(0, 1, 0))) < 1.0e-9, degenerate);

        // Hull of a triangle keeps every corner, in either winding.
        List<Point2> hull = SailGeometry.convexHull(List.of(
                new Point2(0, 0), new Point2(2, 0), new Point2(0, 2)));
        check("triangle hull keeps three points", hull.size() == 3, hull.size());

        System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
        if (failures != 0) {
            System.exit(1);
        }
    }

    private static void areaCase(String name, double expected, Vec3 origin, Vec3 normal, List<Vec3> anchors) {
        double actual = SailGeometry.enclosedArea(new ArrayList<>(anchors), origin, normal);
        check("area: " + name, Math.abs(actual - expected) < 1.0e-9, actual + " (expected " + expected + ")");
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
