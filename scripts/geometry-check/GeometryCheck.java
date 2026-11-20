import dev.sailworks.sail.SailGeometry;
import dev.sailworks.sail.SailGeometry.Point2;
import dev.sailworks.sail.SailGeometry.SailFrame;
import dev.sailworks.sail.SailMesh;
import dev.sailworks.sail.SailMesh.Mesh;
import dev.sailworks.sail.SailMesh.Triangle;
import dev.sailworks.sail.SailMesh.Vertex;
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

        // Two mast heads plus one anchor: the yard ends are outline points as
        // well, so three points in total already enclose a triangle. This is
        // the layout the goggles used to call "not enough anchors".
        SailFrame yardTriangle = SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0), new Vec3(0, -3, 0)),
                new SailGeometry.SailOptions(2, null, SailGeometry.DEFAULT_CLOTH));
        check("two masts plus one anchor: a frame exists", yardTriangle != null, null);
        if (yardTriangle != null) {
            check("two masts plus one anchor: area is half the yard box",
                    near(yardTriangle.area(), 6.0), yardTriangle.area());
            check("two masts plus one anchor: hull keeps three points",
                    yardTriangle.hull().size() == 3, yardTriangle.hull().size());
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

        checkMesh(horizontal);
        checkDetail();
        checkRouting(horizontal);
        checkEdgeBow();
        checkClothShape();
        checkGravityAgainstBlocks();
        checkClampRelease();
        checkNoFlipRouting();
        checkSlantedSag();
        checkOffPlaneAnchor();
        checkLargeSail();
        checkYard();
        checkRigging();

        System.out.println(failures == 0 ? "ALL CHECKS PASSED" : failures + " CHECK(S) FAILED");
        if (failures != 0) {
            System.exit(1);
        }
    }

    /**
     * The cloth mesh has to be a triangulation of the outline: covered exactly
     * once (no holes, no doubled triangles), no degenerate triangles, all
     * triangles small, and the outline still tied to the anchors.
     *
     * <p>The "covered exactly once" check is the one that matters: the sum of
     * the projected triangle areas can only equal the outline polygon's area if
     * nothing is missing and nothing is drawn twice, which is exactly the
     * failure the first radial mesh showed in game. The outline polygon, not
     * the anchor hull, because slack cloth bows its free edges outward (see
     * {@link #checkEdgeBow}); a taut sail still makes the two identical.
     */
    /**
     * The two client-config mesh knobs really change the mesh.
     *
     * <p>A finer edge must buy more vertices, a coarser one must stay inside
     * its vertex budget, and both must keep every triangle near the requested
     * size (the grid diagonal is the bound, as in {@link #checkMesh}). This is
     * the only part of the config that reaches the geometry code, so it is the
     * one worth pinning down outside the game.
     */
    private static void checkDetail() {
        SailFrame frame = SailGeometry.fit(new Vec3(1, 0, 0), List.of(
                new Vec3(-5, 0, 0), new Vec3(5, 0, 0),
                new Vec3(-5, -10, 0), new Vec3(5, -10, 0)));
        if (frame == null) {
            check("detail: frame available", false, null);
            return;
        }

        Mesh coarse = SailMesh.build(frame, 1.0f, SailMesh.OPEN_AIR, SailMesh.HALF_THICKNESS,
                new SailMesh.Detail(1.0, 6000), 0.0, 0.0);
        Mesh fine = SailMesh.build(frame, 1.0f, SailMesh.OPEN_AIR, SailMesh.HALF_THICKNESS,
                new SailMesh.Detail(0.25, 30000), 0.0, 0.0);
        Mesh shipped = SailMesh.build(frame, 1.0f, SailMesh.OPEN_AIR);

        check("detail: coarse respects its vertex budget", coarse.vertices().size() <= 6000,
                coarse.vertices().size());
        check("detail: fine respects its vertex budget", fine.vertices().size() <= 30000,
                fine.vertices().size());
        check("detail: a finer edge buys vertices",
                fine.vertices().size() > shipped.vertices().size()
                        && shipped.vertices().size() > coarse.vertices().size(),
                fine.vertices().size() + " / " + shipped.vertices().size() + " / "
                        + coarse.vertices().size());
        check("detail: coarse edges stay near 1.0 block", longestEdge(coarse) <= 2.0,
                longestEdge(coarse));
        check("detail: fine edges stay near 0.25 block", longestEdge(fine) <= 0.5,
                longestEdge(fine));
    }

    private static double longestEdge(Mesh mesh) {
        double longest = 0.0;
        for (Triangle triangle : mesh.triangles()) {
            Vertex v0 = mesh.vertices().get(triangle.i0());
            Vertex v1 = mesh.vertices().get(triangle.i1());
            Vertex v2 = mesh.vertices().get(triangle.i2());
            longest = Math.max(longest,
                    Math.max(distance(v0, v1), Math.max(distance(v1, v2), distance(v2, v0))));
        }
        return longest;
    }

    private static void checkMesh(SailFrame frame) {
        if (frame == null) {
            check("mesh: frame available", false, null);
            return;
        }

        Mesh mesh = SailMesh.build(frame, 1.0f, SailMesh.OPEN_AIR);
        check("mesh: builds", !mesh.isEmpty(), mesh.triangles().size());

        double covered = 0.0;
        double smallest = Double.MAX_VALUE;
        double longestEdge = 0.0;
        for (Triangle triangle : mesh.triangles()) {
            Vertex v0 = mesh.vertices().get(triangle.i0());
            Vertex v1 = mesh.vertices().get(triangle.i1());
            Vertex v2 = mesh.vertices().get(triangle.i2());
            double area = projectedArea(v0, v1, v2);
            covered += area;
            smallest = Math.min(smallest, area);
            longestEdge = Math.max(longestEdge,
                    Math.max(distance(v0, v1), Math.max(distance(v1, v2), distance(v2, v0))));
        }

        // The body is a triangulation of the *outline*, which for slack cloth
        // is the hull inflated by the edge bows on every free edge. Comparing
        // against the outline polygon still catches holes and doubled
        // triangles; the second check pins down that the bow only ever adds
        // area outside the hull and never moves a corner inward.
        double outlineArea = outlinePolygonArea(mesh);
        check("mesh: covers the outline exactly once",
                Math.abs(covered - outlineArea) < 1e-6 * Math.max(1.0, outlineArea),
                covered + " vs " + outlineArea);
        check("mesh: the outline contains the anchor hull",
                outlineArea >= frame.area() - 1e-9, outlineArea + " vs " + frame.area());
        check("mesh: no degenerate triangle", smallest > 1e-9, smallest);
        // The grid diagonal, not the grid side: a triangle's longest edge spans
        // one radial step and one spoke step, so twice MAX_EDGE is the bound.
        check("mesh: every edge is short", longestEdge <= SailMesh.MAX_EDGE * 2.0, longestEdge);
        check("mesh: outline is subdivided", mesh.spokes() >= 12, mesh.spokes());
        check("mesh: radius is subdivided", mesh.rings() >= 3, mesh.rings());

        // Anchor corners are pinned exactly. A non-corner point may only sit
        // outside the hull by the bow of its own edge, and never along the
        // normal: the bow is in-plane.
        // A free outline point may sit outside the hull by its edge bow plus
        // the gravity sag; both are per-edge caps, so use the largest pair.
        double bow = maxOutlineDisplacement(frame);
        boolean outlineOnAnchors = true;
        int outlineStart = mesh.rings() * mesh.spokes();
        for (int i = outlineStart; i < mesh.vertices().size(); i++) {
            Vertex vertex = mesh.vertices().get(i);
            double allowance = isHullCorner(frame, vertex.a(), vertex.b()) ? 0.0 : bow;
            if (Math.abs(vertex.offset()) > 1e-9
                    || distanceToHull(frame, vertex.a(), vertex.b()) > allowance + 1e-9) {
                outlineOnAnchors = false;
                break;
            }
        }
        check("mesh: outline is the hull bowed by at most bow plus gravity sag", outlineOnAnchors, null);

        // Furling pulls the cloth towards the yard: every point has to end up
        // between the yard line and half way down, never past it. Measured on a
        // taut copy of the same hull: a slack edge is bowed *and* the bow
        // itself scales with unfurl, which would make the exact half-way
        // bound depend on the cloth setting this test is not about.
        SailFrame taut = new SailFrame(frame.axis(), frame.down(), frame.normal(), frame.hull(),
                frame.hullOffsets(), frame.minA(), frame.maxA(), frame.minB(), frame.maxB(),
                frame.yardMinA(), frame.yardMaxA(), frame.area(), 0.0);
        Mesh half = SailMesh.build(taut, 0.5f, SailMesh.OPEN_AIR);
        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        for (Vertex vertex : half.vertices()) {
            lowest = Math.min(lowest, vertex.b());
            highest = Math.max(highest, vertex.b());
        }
        double expectedHighest = frame.minB() + (frame.maxB() - frame.minB()) * 0.5;
        check("mesh: furling collapses towards the yard",
                Math.abs(lowest - frame.minB()) < 1e-9 && Math.abs(highest - expectedHighest) < 1e-9,
                lowest + ".." + highest);
    }

    /**
     * Slack cloth bows its free edges outward.
     *
     * <p>This is the shape the cloth slider is supposed to have: the dome alone
     * left a 200% sail looking like a rigid outline with a soft middle, because
     * every seam stayed a straight chord between two anchors. The bow has to
     * stay zero on a taut sheet, has to be visible at full slack, and must not
     * touch the yard edge — the cloth is laced to the spar there.
     */
    private static void checkEdgeBow() {
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));
        Vec3 axis = new Vec3(1, 0, 0);
        SailFrame taut = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 1.0));
        SailFrame slack = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 2.0));
        check("edge bow: frames exist", taut != null && slack != null, null);
        if (taut == null || slack == null) {
            return;
        }

        Mesh tautMesh = SailMesh.build(taut, 1.0f, SailMesh.OPEN_AIR);
        Mesh slackMesh = SailMesh.build(slack, 1.0f, SailMesh.OPEN_AIR);
        double tautArea = outlinePolygonArea(tautMesh);
        double slackArea = outlinePolygonArea(slackMesh);
        check("edge bow: a taut sail has a straight outline", near(tautArea, taut.area()), tautArea);
        check("edge bow: slack cloth bows the outline outward", slackArea > tautArea + 0.1,
                slackArea - tautArea);

        // The foot (away from the yard, b = maxB) and the two sides (a = minA /
        // maxA) all have a midpoint that is a grid vertex here, so the sagitta
        // is measurable exactly.
        double bowFoot = SailMesh.edgeBow(4.0, slack.bulge());
        double bowSide = SailMesh.edgeBow(3.0, slack.bulge());
        double furthestB = -Double.MAX_VALUE;
        double furthestA = -Double.MAX_VALUE;
        boolean yardStraight = true;
        int outlineStart = slackMesh.rings() * slackMesh.spokes();
        for (int i = outlineStart; i < slackMesh.vertices().size(); i++) {
            Vertex vertex = slackMesh.vertices().get(i);
            if (isHullCorner(slack, vertex.a(), vertex.b())) {
                continue;
            }
            furthestB = Math.max(furthestB, vertex.b());
            furthestA = Math.max(furthestA, vertex.a());
            // A point on the yard edge keeps b = minB; it must also still be on
            // the straight top edge of the hull.
            if (Math.abs(vertex.b() - slack.minB()) < 1e-9
                    && distanceToHull(slack, vertex.a(), vertex.b()) > 1e-9) {
                yardStraight = false;
            }
        }
        check("edge bow: the foot bows past the anchor line",
                furthestB > slack.maxB() + 0.5 * bowFoot, furthestB - slack.maxB());
        check("edge bow: the sides bow outwards",
                furthestA > slack.maxA() + 0.5 * bowSide, furthestA - slack.maxA());
        check("edge bow: the yard edge is not bowed off the spar", yardStraight, null);

        // Every corner is still exactly on its anchor: the bow profile is zero
        // there, and the pinned flag keeps routing from moving it later.
        for (Point2 corner : slack.hull()) {
            check("edge bow: corner " + corner + " stays on its anchor",
                    outlineHasCorner(slackMesh, corner), null);
        }
    }

    /**
     * Gravity sag (always on) and the optional edge billow.
     *
     * <p>Three things have to hold outside the game:
     * <ul>
     *   <li>a taut sheet is identical with or without the edge billow — both
     *       are proportional to the belly, which is zero without slack;</li>
     *   <li>a slack vertical sheet drops its foot by the gravity sag, on top of
     *       its in-plane bow, without moving a corner;</li>
     *   <li>the optional billow moves the edge along the normal (towards the
     *       force) and leaves its in-plane position alone.</li>
     * </ul>
     * The sagged mesh must also remain a triangulation of its own outline.
     */
    private static void checkClothShape() {
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));
        Vec3 axis = new Vec3(1, 0, 0);
        SailFrame taut = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 1.0));
        SailFrame slack = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 2.0));
        check("cloth shape: frames exist", taut != null && slack != null, null);
        if (taut == null || slack == null) {
            return;
        }

        Mesh tautPlain = clothMesh(taut, false);
        Mesh tautBillow = clothMesh(taut, true);
        check("cloth shape: a taut sheet ignores the edge billow",
                sameOutline(tautPlain, tautBillow)
                        && near(maxOffset(tautPlain), maxOffset(tautBillow)),
                maxOffset(tautPlain) + " vs " + maxOffset(tautBillow));

        Mesh plain = clothMesh(slack, false);
        Mesh billow = clothMesh(slack, true);

        // Gravity is always on. The foot midpoint sits lower than the hull by
        // the in-plane bow of its own edge plus the gravity sag; compare
        // against the formula rather than against another mesh.
        double foot = lowestFreeOutline(slack, plain);
        double bow = SailMesh.edgeBow(4.0, slack.bulge());
        double sag = Math.min(SailMesh.GRAVITY_SAG_FRACTION * slack.bulge(),
                SailMesh.GRAVITY_SAG_MAX_FRACTION * 4.0);
        check("cloth shape: gravity plus edge bow drops the foot",
                near(foot, slack.maxB() + bow + sag), foot + " vs " + (slack.maxB() + bow + sag));

        // The billow is normal-only: the foot's (a, b) must not move.
        double billowFoot = lowestFreeOutline(slack, billow);
        check("cloth shape: edge billow does not move the foot in plane",
                near(foot, billowFoot), foot + " vs " + billowFoot);
        double billowAtEdge = highestOutlineOffset(billow) - highestOutlineOffset(plain);
        check("cloth shape: edge billow pushes the edge towards the force",
                billowAtEdge > 0.1, billowAtEdge);
        check("cloth shape: the billow is capped by the edge length",
                billowAtEdge <= SailMesh.EDGE_BILLOW_MAX_FRACTION * 4.0 + 1e-9, billowAtEdge);

        boolean cornersHeld = true;
        for (Point2 corner : slack.hull()) {
            if (!outlineHasCorner(billow, corner)) {
                cornersHeld = false;
            }
        }
        check("cloth shape: neither effect moves an anchor corner", cornersHeld, null);

        double covered = 0.0;
        for (Triangle triangle : billow.triangles()) {
            Vertex v0 = billow.vertices().get(triangle.i0());
            Vertex v1 = billow.vertices().get(triangle.i1());
            Vertex v2 = billow.vertices().get(triangle.i2());
            covered += projectedArea(v0, v1, v2);
        }
        double outline = outlinePolygonArea(billow);
        check("cloth shape: still a triangulation of its sagged outline",
                Math.abs(covered - outline) < 1e-6 * Math.max(1.0, outline),
                covered + " vs " + outline);
    }

    private static Mesh clothMesh(SailFrame frame, boolean edgeBillow) {
        return SailMesh.build(frame, 1.0f, SailMesh.OPEN_AIR, SailMesh.HALF_THICKNESS,
                SailMesh.Detail.DEFAULT, SailMesh.EDGE_BOW_FRACTION,
                SailMesh.EDGE_BOW_MAX_FRACTION, edgeBillow);
    }

    /**
     * Gravity sag must stop at an in-plane obstacle.
     *
     * <p>Routing only moves cloth along the sail normal, so a slack foot
     * sagging into a deck used to be pushed sideways off the sail plane — a
     * visible flap that also broke the surface — or left inside the block when
     * the deck was wider than MAX_ROUTE. The in-plane displacement has to be
     * clamped before routing runs.
     */
    private static void checkGravityAgainstBlocks() {
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));
        SailFrame slack = SailGeometry.fit(new Vec3(1, 0, 0), square,
                new SailGeometry.SailOptions(0, null, 2.0));
        check("gravity block: frame exists", slack != null, null);
        if (slack == null) {
            return;
        }

        // A deck whose top face is half a block below the anchor line. Without
        // the clamp the foot's full sag would put it at b ~= 4.4, far inside.
        SailMesh.SolidQuery deck = point -> point.y < -3.5;
        Mesh mesh = SailMesh.build(slack, 1.0f, deck, SailMesh.HALF_THICKNESS,
                SailMesh.Detail.DEFAULT, SailMesh.EDGE_BOW_FRACTION,
                SailMesh.EDGE_BOW_MAX_FRACTION, false);

        int inside = 0;
        for (Vertex vertex : mesh.vertices()) {
            for (int side = -1; side <= 1; side += 2) {
                if (deck.isSolid(slack.point(vertex.a(), vertex.b(),
                        vertex.offset() + side * SailMesh.HALF_THICKNESS))) {
                    inside++;
                }
            }
        }
        check("gravity block: the sag stops on the deck", inside == 0, inside);

        double foot = lowestFreeOutline(slack, mesh);
        check("gravity block: the free foot stays above the deck", foot < 3.5, foot);

        boolean cornersHeld = true;
        for (Point2 corner : slack.hull()) {
            if (!outlineHasCorner(mesh, corner)) {
                cornersHeld = false;
            }
        }
        check("gravity block: corners still touch their anchors", cornersHeld, null);
    }

    /**
     * The in-plane clamp must release when the cloth has billowed clear of the
     * block.
     *
     * <p>This is the case at a large cloth amount: a block beside the lower
     * edge used to keep the edge pinned no matter how far the belly bulged out
     * of the sail plane. The clamp now tests the cloth's actual normal offset,
     * so once the billow itself clears the block the edge is free to bow and
     * sag again.
     */
    private static void checkClampRelease() {
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));
        SailFrame slack = SailGeometry.fit(new Vec3(1, 0, 0), square,
                new SailGeometry.SailOptions(0, null, 2.0));
        check("clamp release: frame exists", slack != null, null);
        if (slack == null) {
            return;
        }
        // A slab below the anchor line, thin in the normal direction: the
        // unbillowed edge runs into it, the billowed edge passes clear.
        SailMesh.SolidQuery slab = point -> point.y < -3.5
                && point.z > -0.1 && point.z < 0.1;
        Mesh plain = SailMesh.build(slack, 1.0f, slab, SailMesh.HALF_THICKNESS,
                SailMesh.Detail.DEFAULT, 0.35, 0.15, false);
        Mesh billowed = SailMesh.build(slack, 1.0f, slab, SailMesh.HALF_THICKNESS,
                SailMesh.Detail.DEFAULT, 0.35, 0.15, true);

        double plainFoot = lowestFreeOutline(slack, plain);
        double billowedFoot = lowestFreeOutline(slack, billowed);
        check("clamp release: a billowed edge is not still pinned by the block",
                billowedFoot > plainFoot + 0.2, plainFoot + " vs " + billowedFoot);

        double bow = SailMesh.edgeBow(4.0, slack.bulge());
        double sag = Math.min(SailMesh.GRAVITY_SAG_FRACTION * slack.bulge(),
                SailMesh.GRAVITY_SAG_MAX_FRACTION * 4.0);
        check("clamp release: the clear edge reaches its full sag",
                near(billowedFoot, slack.maxB() + bow + sag),
                billowedFoot + " vs " + (slack.maxB() + bow + sag));
    }

    /**
     * A blocked belly must not flip to the other side of the sail plane.
     *
     * <p>Routing used to try the opposite side when the billowing side was
     * walled in. A single vertex crossing the plane is a dent on one face and
     * a spike on the other; at a large cloth amount a whole patch could do it.
     * The cloth may flatten against the obstacle instead.
     */
    private static void checkNoFlipRouting() {
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));
        SailFrame slack = SailGeometry.fit(new Vec3(1, 0, 0), square,
                new SailGeometry.SailOptions(0, null, 2.0));
        check("routing flip: frame exists", slack != null, null);
        if (slack == null) {
            return;
        }
        // A block in front of the middle of the sheet, tall enough that going
        // over it is not an option within MAX_ROUTE.
        SailMesh.SolidQuery patch = point -> point.z < -0.3
                && Math.abs(point.x) < 0.5 && point.y < -1.0 && point.y > -2.0;
        Mesh mesh = SailMesh.build(slack, 1.0f, patch, SailMesh.HALF_THICKNESS,
                SailMesh.Detail.DEFAULT, 0.35, 0.15, false);

        int flipped = 0;
        int inside = 0;
        for (Vertex vertex : mesh.vertices()) {
            if (vertex.offset() < -1.0e-9) {
                flipped++;
            }
            for (int side = -1; side <= 1; side += 2) {
                if (patch.isSolid(slack.point(vertex.a(), vertex.b(),
                        vertex.offset() + side * SailMesh.HALF_THICKNESS))) {
                    inside++;
                }
            }
        }
        check("routing flip: no vertex crosses the sail plane", flipped == 0, flipped);
        check("routing flip: the pressed patch still clears the block", inside == 0, inside);
    }

    /**
     * Large cloth on a slanted leech must keep the outline convex.
     *
     * <p>The sag used to keep the full perpendicular component of gravity. On
     * a slanted edge that component points into the sheet, so a slack sail's
     * leech bowed inward; the fan from the centre folds over that edge, which
     * is what a large cloth amount showed as a dent in the canvas. Only the
     * outward half of the gravity may move the edge.
     */
    private static void checkSlantedSag() {
        List<Vec3> trapezoid = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-3, -3, 0), new Vec3(3, -3, 0));
        SailFrame slack = SailGeometry.fit(new Vec3(1, 0, 0), trapezoid,
                new SailGeometry.SailOptions(0, null, 2.0));
        check("slanted sag: frame exists", slack != null, null);
        if (slack == null) {
            return;
        }
        Mesh mesh = SailMesh.build(slack, 1.0f, SailMesh.OPEN_AIR, SailMesh.HALF_THICKNESS,
                SailMesh.Detail.DEFAULT, 0.35, 0.15, false);

        int start = mesh.rings() * mesh.spokes();
        int n = mesh.spokes();
        boolean convex = true;
        for (int i = 0; i < n; i++) {
            Vertex a = mesh.vertices().get(start + i);
            Vertex b = mesh.vertices().get(start + (i + 1) % n);
            Vertex c = mesh.vertices().get(start + (i + 2) % n);
            double cross = (b.a() - a.a()) * (c.b() - b.b())
                    - (b.b() - a.b()) * (c.a() - b.a());
            if (cross < -1.0e-9) {
                convex = false;
                break;
            }
        }
        check("slanted sag: the outline stays convex", convex, null);

        double covered = 0.0;
        for (Triangle triangle : mesh.triangles()) {
            Vertex v0 = mesh.vertices().get(triangle.i0());
            Vertex v1 = mesh.vertices().get(triangle.i1());
            Vertex v2 = mesh.vertices().get(triangle.i2());
            covered += projectedArea(v0, v1, v2);
        }
        double outline = outlinePolygonArea(mesh);
        check("slanted sag: the fan still tiles the outline",
                Math.abs(covered - outline) < 1.0e-6 * Math.max(1.0, outline),
                covered + " vs " + outline);
    }

    /** The largest b among the outline points that are not anchor corners. */
    private static double lowestFreeOutline(SailFrame frame, Mesh mesh) {
        double lowest = -Double.MAX_VALUE;
        int start = mesh.rings() * mesh.spokes();
        for (int i = start; i < mesh.vertices().size(); i++) {
            Vertex vertex = mesh.vertices().get(i);
            if (!isHullCorner(frame, vertex.a(), vertex.b())) {
                lowest = Math.max(lowest, vertex.b());
            }
        }
        return lowest;
    }

    /** Do two meshes have the same outline ring, point for point? */
    private static boolean sameOutline(Mesh first, Mesh second) {
        if (first.vertices().size() != second.vertices().size()) {
            return false;
        }
        int start = first.rings() * first.spokes();
        for (int i = start; i < first.vertices().size(); i++) {
            Vertex a = first.vertices().get(i);
            Vertex b = second.vertices().get(i);
            if (Math.abs(a.a() - b.a()) > 1e-9 || Math.abs(a.b() - b.b()) > 1e-9) {
                return false;
            }
        }
        return true;
    }

    /** Largest absolute normal offset anywhere in the mesh. */
    private static double maxOffset(Mesh mesh) {
        double max = 0.0;
        for (Vertex vertex : mesh.vertices()) {
            max = Math.max(max, Math.abs(vertex.offset()));
        }
        return max;
    }

    /**
     * Largest signed normal offset on the outline ring. Positive means the
     * edge has left the plane towards the force; the plain build is zero.
     */
    private static double highestOutlineOffset(Mesh mesh) {
        double highest = 0.0;
        int start = mesh.rings() * mesh.spokes();
        for (int i = start; i < mesh.vertices().size(); i++) {
            highest = Math.max(highest, mesh.vertices().get(i).offset());
        }
        return highest;
    }

    /**
     * A vertex that lands inside a solid block must be pushed out along the
     * normal, and the outline must do it too — except at the anchor corners.
     *
     * <p>Two obstacles, because they test different halves of the rule:
     * <ul>
     *   <li>a slab across the middle of the sheet, for the interior;</li>
     *   <li>a beam crossing the bottom edge near a = 1, for the outline. It
     *       stops short of the corners at a = +-2, so the corners stay put
     *       while the edge between them has to bow around the beam.</li>
     * </ul>
     * Both are one block thick in the normal direction, so routing can actually
     * escape; a slab that extended forever along z would be unsurvivable.
     */
    private static void checkRouting(SailFrame frame) {
        if (frame == null) {
            check("routing: frame available", false, null);
            return;
        }
        SailMesh.SolidQuery slab = point -> point.z > -0.5 && point.z < 0.5
                && point.x > -1.0 && point.x < 1.0
                && point.y < -0.6 && point.y > -3.0;
        SailMesh.SolidQuery beam = point -> point.z > -0.45 && point.z < 0.45
                && point.x > 0.2 && point.x < 1.8
                && point.y < -2.5 && point.y > -3.5;
        SailMesh.SolidQuery obstacle = point -> slab.isSolid(point) || beam.isSolid(point);

        Mesh routed = SailMesh.build(frame, 1.0f, obstacle);
        int inside = 0;
        for (Vertex vertex : routed.vertices()) {
            if (obstacle.isSolid(frame.point(vertex.a(), vertex.b(), vertex.offset()))) {
                inside++;
            }
        }
        check("routing: cloth avoids a block in its plane", inside == 0, inside);

        // The sheet is drawn as two layers HALF_THICKNESS either side of the
        // centre line, so routing has to clear the block for both faces. Testing
        // only the centre line is what let the visible edge sit in a beam.
        int facesInside = 0;
        for (Vertex vertex : routed.vertices()) {
            for (int side = -1; side <= 1; side += 2) {
                if (obstacle.isSolid(frame.point(vertex.a(), vertex.b(),
                        vertex.offset() + side * SailMesh.HALF_THICKNESS))) {
                    facesInside++;
                }
            }
        }
        check("routing: both cloth faces clear the block", facesInside == 0, facesInside);

        // The last ring is the outline. Its vertices must still lie on the hull
        // outline in (a, b) — or outside it by no more than the slack bow of
        // their own edge — which is what keeps the cloth attached; only the
        // billow along the normal may change. Anchor corners are exact.
        int outlineStart = routed.rings() * routed.spokes();
        int cornersPinned = 0;
        int cornersMoved = 0;
        int edgeRouted = 0;
        boolean outlineOnHull = true;
        double bow = maxOutlineDisplacement(frame);
        for (int i = outlineStart; i < routed.vertices().size(); i++) {
            Vertex vertex = routed.vertices().get(i);
            boolean corner = isHullCorner(frame, vertex.a(), vertex.b());
            double allowance = corner ? 0.0 : bow;
            if (distanceToHull(frame, vertex.a(), vertex.b()) > allowance + 1e-9) {
                outlineOnHull = false;
                break;
            }
            if (corner) {
                cornersPinned++;
                if (Math.abs(vertex.offset()) > 1e-9) {
                    cornersMoved++;
                }
            } else if (Math.abs(vertex.offset()) > 0.01) {
                edgeRouted++;
            }
        }
        // A small obstacle that fits *between* grid vertices: with one-block
        // triangles it could be seen by neither neighbour and the cloth went
        // straight through it. The probes have to catch it.
        // (b runs from the yard towards the cloth, so the middle of this sail
        // is at b = +1.5.)
        SailMesh.SolidQuery pebble = point -> point.z > -0.3 && point.z < 0.3
                && point.x > 0.15 && point.x < 0.35
                && point.y > 1.65 && point.y < 1.85;
        Mesh pebbled = SailMesh.build(frame, 1.0f, pebble);
        int pebbleNear = 0;
        int pebbleInside = 0;
        for (Vertex vertex : pebbled.vertices()) {
            if (pebble.isSolid(frame.point(vertex.a(), vertex.b(), vertex.offset()))) {
                pebbleInside++;
            }
            if (Math.abs(vertex.a() - 0.25) < SailMesh.MAX_EDGE
                    && Math.abs(vertex.b() - 1.75) < SailMesh.MAX_EDGE
                    && Math.abs(vertex.offset()) > 1e-9) {
                pebbleNear++;
            }
        }
        check("routing: a block between two vertices is seen", pebbleNear > 0, pebbleNear);
        check("routing: the cloth is out of a block between vertices", pebbleInside == 0, pebbleInside);

        // The outline is a curve, not a row of spikes: neighbouring outline
        // vertices may not differ by more than a fraction of a block. Anchor
        // corners are exempt — they are pinned at zero by definition, so a
        // block ending right beside one always leaves a step there.
        double spike = 0.0;
        for (int i = 0; i < routed.spokes(); i++) {
            Vertex here = routed.vertices().get(outlineStart + i);
            Vertex next = routed.vertices().get(outlineStart + (i + 1) % routed.spokes());
            if (isHullCorner(frame, here.a(), here.b()) || isHullCorner(frame, next.a(), next.b())) {
                continue;
            }
            spike = Math.max(spike, Math.abs(next.offset() - here.offset()));
        }
        check("routing: the routed edge bows instead of spiking", spike < 0.3, spike);

        // The same rule in the interior, across the whole grid: a vertex pushed
        // clear of the slab must not leave a step beside its neighbours in the
        // middle of the cloth either, where it is just as visible.
        double interiorSpike = 0.0;
        int spokes = routed.spokes();
        int rings = routed.rings();
        for (int r = 0; r <= rings; r++) {
            for (int i = 0; i < spokes; i++) {
                Vertex here = routed.vertices().get(r * spokes + i);
                Vertex next = routed.vertices().get(r * spokes + (i + 1) % spokes);
                if (isHullCorner(frame, here.a(), here.b()) || isHullCorner(frame, next.a(), next.b())) {
                    continue;
                }
                interiorSpike = Math.max(interiorSpike, Math.abs(next.offset() - here.offset()));
            }
        }
        check("routing: the routed sheet bows instead of spiking", interiorSpike < 0.3, interiorSpike);

        check("routing: outline stays on the anchor hull", outlineOnHull, null);
        check("routing: every anchor corner is present", cornersPinned == frame.hull().size(),
                cornersPinned);
        check("routing: anchor corners are not moved", cornersMoved == 0, cornersMoved);
        // The slab crosses the bottom edge, so a mesh that pins the whole
        // outline leaves the cloth inside the block along that edge.
        check("routing: outline bows around a block", edgeRouted > 0, edgeRouted);
    }

    /**
     * An anchor that is not in the plane of the other three.
     *
     * <p>The fit projects every anchor onto the sail plane, so a corner can end
     * up at the right {@code (a, b)} but the wrong depth — the cloth corner
     * floats in front of its block. The frame now carries each corner's own
     * out-of-plane component, and the mesh has to use it: the outline must pass
     * through every anchor centre, not just through its projection.
     *
     * <p>Three anchors are coplanar and one sits 3 blocks off the plane, which
     * is far enough that the fitted plane itself tilts. Every anchor is a hull
     * corner here, so every one of them is testable.
     */
    private static void checkOffPlaneAnchor() {
        List<Vec3> anchors = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 3));
        SailFrame frame = SailGeometry.fit(new Vec3(1, 0, 0), anchors);
        check("off-plane anchor: a frame exists", frame != null, null);
        if (frame == null) {
            return;
        }
        check("off-plane anchor: the frame keeps four corners", frame.hull().size() == 4,
                frame.hull().size());
        // The fitted plane tilts towards the far anchor, so the projected area
        // is not the 12 of the coplanar square. What matters here is that the
        // frame remembers the corner is off the plane at all.
        boolean carriesOffset = false;
        for (double offset : frame.hullOffsets()) {
            carriesOffset |= Math.abs(offset) > 1.0e-6;
        }
        check("off-plane anchor: the frame carries the corner's distance from the plane",
                carriesOffset, frame.hullOffsets());

        Mesh mesh = SailMesh.build(frame, 1.0f, SailMesh.OPEN_AIR);
        double worst = 0.0;
        for (Vec3 anchor : anchors) {
            double best = Double.MAX_VALUE;
            for (int i = mesh.rings() * mesh.spokes(); i < mesh.vertices().size(); i++) {
                Vertex vertex = mesh.vertices().get(i);
                best = Math.min(best, frame.point(vertex.a(), vertex.b(), vertex.offset())
                        .distanceTo(anchor));
            }
            worst = Math.max(worst, best);
        }
        check("off-plane anchor: every cloth corner touches its block", worst < 1.0e-6, worst);
    }

    /**
     * A sail far larger than the subdivision caps: the case where the grid has
     * to get coarser, and where a fixed-size probe left a gap for a block.
     *
     * <p>Two failures are checked at once: the grid stays within the vertex
     * budget and keeps a sane shape (subdivided in both directions), and
     * neither the vertices nor the surface between them lands inside a
     * one-block obstacle. The surface test is the important one — it samples
     * every triangle, so a coarse cell cannot hide a block from a vertex-only
     * test.
     */
    private static void checkLargeSail() {
        List<Vec3> big = List.of(
                new Vec3(-10, 0, 0), new Vec3(10, 0, 0),
                new Vec3(-10, -14, 0), new Vec3(10, -14, 0));
        // Taut on purpose: with slack cloth the default belly on a 280-block
        // sail is already 3.2 blocks, which would lift the sheet clear of the
        // pebble and make the probe test pass for the wrong reason.
        SailFrame frame = SailGeometry.fit(new Vec3(1, 0, 0), big,
                new SailGeometry.SailOptions(0, null, 1.0));
        check("large sail: a frame exists", frame != null, null);
        if (frame == null) {
            return;
        }
        check("large sail: area", near(frame.area(), 280.0), frame.area());

        // One block sitting inside the cloth, not on any grid line in
        // particular: at this size the cell is coarser than a block, so this is
        // exactly the case a fixed-size probe misses.
        SailMesh.SolidQuery pebble = point -> point.z > -0.5 && point.z < 0.5
                && point.x > 2.4 && point.x < 3.6
                && point.y > -8.6 && point.y < -7.4;
        Mesh mesh = SailMesh.build(frame, 1.0f, pebble);

        check("large sail: within the vertex budget", mesh.vertices().size() <= SailMesh.MAX_VERTICES,
                mesh.vertices().size());
        check("large sail: the grid is still subdivided",
                mesh.rings() >= 8 && mesh.spokes() >= 40, mesh.rings() + "x" + mesh.spokes());

        int inside = 0;
        for (Vertex vertex : mesh.vertices()) {
            if (pebble.isSolid(frame.point(vertex.a(), vertex.b(), vertex.offset()))) {
                inside++;
            }
        }
        check("large sail: no vertex is inside the block", inside == 0, inside);

        // The surface between the vertices: barycentric sampling of every
        // triangle at its centre and its three edge midpoints, both faces.
        // Vertices can all be in air while the plane between them cuts through
        // a block, and at this cell size that gap is large.
        double[][] barycentric = {
                {1.0 / 3.0, 1.0 / 3.0, 1.0 / 3.0},
                {0.5, 0.5, 0.0}, {0.0, 0.5, 0.5}, {0.5, 0.0, 0.5}};
        int surfaceInside = 0;
        for (Triangle triangle : mesh.triangles()) {
            Vertex v0 = mesh.vertices().get(triangle.i0());
            Vertex v1 = mesh.vertices().get(triangle.i1());
            Vertex v2 = mesh.vertices().get(triangle.i2());
            for (double[] w : barycentric) {
                double a = w[0] * v0.a() + w[1] * v1.a() + w[2] * v2.a();
                double b = w[0] * v0.b() + w[1] * v1.b() + w[2] * v2.b();
                double offset = w[0] * v0.offset() + w[1] * v1.offset() + w[2] * v2.offset();
                for (int side = -1; side <= 1; side += 2) {
                    if (pebble.isSolid(frame.point(a, b, offset + side * SailMesh.HALF_THICKNESS))) {
                        surfaceInside++;
                    }
                }
            }
        }
        check("large sail: the surface between vertices is clear", surfaceInside == 0, surfaceInside);

        // A 10x10 sail is the size that was reported as skipping vertices. It
        // has to keep the full half-block cell in both directions: the old
        // 2,400-vertex budget grew the cell, and the old ring clamp could
        // coarsen the radius while leaving the outline dense.
        List<Vec3> ten = List.of(
                new Vec3(-5, 0, 0), new Vec3(5, 0, 0),
                new Vec3(-5, -10, 0), new Vec3(5, -10, 0));
        SailFrame tenFrame = SailGeometry.fit(new Vec3(1, 0, 0), ten);
        check("10x10 sail: a frame exists", tenFrame != null, null);
        if (tenFrame != null) {
            Mesh tenMesh = SailMesh.build(tenFrame, 1.0f, SailMesh.OPEN_AIR);
            double radial = Math.hypot(5.0, 5.0) / tenMesh.rings();
            double tangential = 2.0 * (10.0 + 10.0) / tenMesh.spokes();
            check("10x10 sail: the radial cell is still half a block", radial <= 0.5 + 1e-9, radial);
            check("10x10 sail: the outline cell is still half a block", tangential <= 0.5 + 1e-9,
                    tangential);
            check("10x10 sail: within the vertex budget",
                    tenMesh.vertices().size() <= SailMesh.MAX_VERTICES, tenMesh.vertices().size());
        }
    }

    /** Is this (a, b) point exactly one of the fitted hull's corners? */
    private static boolean isHullCorner(SailFrame frame, double a, double b) {
        for (Point2 corner : frame.hull()) {
            if (Math.abs(corner.x() - a) < 1e-9 && Math.abs(corner.y() - b) < 1e-9) {
                return true;
            }
        }
        return false;
    }

    /**
     * The yard is the segment between the two mast heads, and the furling axis
     * is that segment's direction — not the controller's facing.
     *
     * <p>The cloth is deliberately wider than the spar here: a sail whose
     * anchors reach past both masts still hangs from the masts, so the roll and
     * the spar must not stretch out to the widest anchor.
     */
    private static void checkYard() {
        Vec3 fallback = new Vec3(0, 1, 0);
        // Mast 0 is the frame origin, mast 1 is two blocks along +X.
        List<Vec3> rig = List.of(
                new Vec3(0, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-1, -3, 0), new Vec3(3, -3, 0), new Vec3(1, -3, 0));

        expectVector("yard: axis runs from one mast to the other",
                SailGeometry.yardAxis(rig.get(0), rig.get(1), fallback), new Vec3(2, 0, 0));
        expectVector("yard: one mast alone falls back to the controller axis",
                SailGeometry.yardAxis(rig.get(0), rig.get(0), fallback), fallback);

        SailFrame framed = SailGeometry.fit(new Vec3(1, 0, 0), rig, 2);
        check("yard: frame exists", framed != null, null);
        if (framed == null) {
            return;
        }
        check("yard: the spar is the segment between the masts",
                near(framed.yardLength(), 2.0), framed.yardLength());
        check("yard: the cloth is wider than the spar", near(framed.width(), 4.0), framed.width());
        check("yard: the spar starts at the first mast", near(framed.yardMinA(), 0.0), framed.yardMinA());
        check("yard: the spar is the top edge of the cloth", near(framed.minB(), 0.0), framed.minB());

        // Both overhangs have to gather onto the spar at the same time. A
        // vertical-only collapse left the a = -1 and a = 3 anchors hanging
        // beside the spar at a = 0..2, which read as the sail furling onto one
        // end of the yard.
        Mesh furled = SailMesh.build(framed, 0.0f, SailMesh.OPEN_AIR);
        boolean gathered = !furled.isEmpty();
        double spread = 0.0;
        for (Vertex vertex : furled.vertices()) {
            spread = Math.max(spread, Math.abs(vertex.b() - framed.minB()));
            if (vertex.a() < framed.yardMinA() - 1e-9 || vertex.a() > framed.yardMaxA() + 1e-9) {
                gathered = false;
            }
        }
        check("yard: furling gathers both ends onto the spar",
                gathered && spread < 1e-9, gathered + ", off-spar " + spread);

        // No yard bound: the whole hull width is used, which is what every sail
        // built before masts existed saw, and what a one-mast sail still sees.
        SailFrame flat = SailGeometry.fit(new Vec3(1, 0, 0), rig);
        check("yard: without masts the whole hull is the spar",
                flat != null && near(flat.yardLength(), flat.width()),
                flat == null ? null : flat.yardLength() + " vs " + flat.width());

        // Diagonal masts: nothing here may assume the yard is axis-aligned.
        Vec3 diagonalAxis = SailGeometry.yardAxis(new Vec3(0, 0, 0), new Vec3(3, 0, 3), fallback);
        SailFrame diagonal = SailGeometry.fit(diagonalAxis, List.of(
                new Vec3(0, 0, 0), new Vec3(3, 0, 3),
                new Vec3(-1, -2, 1), new Vec3(4, -2, -1), new Vec3(1, -3, 0)), 2);
        check("yard: a diagonal yard still fits", diagonal != null, null);
        if (diagonal != null) {
            check("yard: a diagonal yard keeps its own direction",
                    near(Math.abs(diagonal.axis().dot(diagonalAxis.normalize())), 1.0), diagonal.axis());
            check("yard: the diagonal spar is the top edge again",
                    near(diagonal.minB(), 0.0), diagonal.minB());
        }
    }

    /**
     * The two values the rigging screen edits.
     *
     * <p>Cloth has to be *quantified*: the belly is not a taste knob, it is the
     * only place slack cloth can go, so a sail carrying 20% more cloth than its
     * outline needs must have a belly of exactly the depth that absorbs 20% more
     * area. The constant below is the coefficient the mesh's bulge profile
     * implies (see {@link SailGeometry}); it is repeated here on purpose, so the
     * check fails if the model silently changes.
     *
     * <p>Thickness has to reach the routing: a sheet set to be thick must be
     * pushed further away from a block than a thin one, otherwise the slider
     * would only change how the cloth is drawn and not where it is.
     */
    private static void checkRigging() {
        List<Vec3> square = List.of(
                new Vec3(-2, 0, 0), new Vec3(2, 0, 0),
                new Vec3(-2, -3, 0), new Vec3(2, -3, 0));
        Vec3 axis = new Vec3(1, 0, 0);
        double areaPerBelly = 2.7239;

        SailFrame taut = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 1.0));
        check("cloth: a taut sheet is flat", taut != null && taut.bulge() == 0.0,
                taut == null ? null : taut.bulge());

        SailFrame slack = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 1.2));
        double expected = Math.sqrt(0.2 * 12.0 / areaPerBelly);
        check("cloth: slack cloth bellies",
                slack != null && slack.bulge() > 0.5, slack == null ? null : slack.bulge());
        check("cloth: the belly absorbs exactly the extra cloth",
                slack != null && Math.abs(slack.bulge() - expected) < 1e-6,
                slack == null ? null : slack.bulge() + " vs " + expected);

        SailFrame fuller = SailGeometry.fit(axis, square, new SailGeometry.SailOptions(0, null, 1.4));
        check("cloth: more cloth means a deeper belly",
                fuller != null && slack != null && fuller.bulge() > slack.bulge(),
                fuller == null ? null : fuller.bulge());

        // The controller's facing picks the front of the cloth; it must not
        // also decide which way the cloth hangs.
        SailFrame turned = SailGeometry.fit(axis, square,
                new SailGeometry.SailOptions(0, new Vec3(0, 0, 1), 1.0));
        check("facing: a frame exists", turned != null, null);
        if (turned != null) {
            expectVector("facing: the controller decides which side is the front",
                    turned.normal(), new Vec3(0, 0, 1));
            expectVector("facing: the cloth still hangs from the yard",
                    turned.down(), new Vec3(0, -1, 0));
            check("facing: area is unchanged", near(turned.area(), 12.0), turned.area());
        }

        SailFrame alongYard = SailGeometry.fit(axis, square,
                new SailGeometry.SailOptions(0, axis, 1.0));
        check("facing: a facing along the yard still fits", alongYard != null, null);
        if (alongYard != null) {
            expectVector("facing: a facing along the yard changes nothing",
                    alongYard.normal(), new Vec3(0, 0, -1));
        }

        // Thickness: a slab 0.03 blocks in front of a flat sheet. A thin sheet
        // fits where it is, a thick one has to move out of the way.
        SailMesh.SolidQuery skin = point -> point.z > 0.03 && point.z < 0.5;
        Mesh thin = SailMesh.build(taut, 1.0f, skin, SailMesh.MIN_HALF_THICKNESS);
        Mesh thick = SailMesh.build(taut, 1.0f, skin, SailMesh.MAX_HALF_THICKNESS);

        boolean thinStays = !thin.isEmpty();
        for (Vertex vertex : thin.vertices()) {
            if (Math.abs(vertex.offset()) > 1e-9) {
                thinStays = false;
                break;
            }
        }
        check("thickness: a thin sheet needs no clearance", thinStays, null);

        int thickInside = 0;
        int moved = 0;
        int interior = thick.rings() * thick.spokes();
        for (int i = 0; i < interior && i < thick.vertices().size(); i++) {
            Vertex vertex = thick.vertices().get(i);
            if (Math.abs(vertex.offset()) > 1e-9) {
                moved++;
            }
            if (skin.isSolid(taut.point(vertex.a(), vertex.b(),
                    vertex.offset() + SailMesh.MAX_HALF_THICKNESS))
                    || skin.isSolid(taut.point(vertex.a(), vertex.b(),
                    vertex.offset() - SailMesh.MAX_HALF_THICKNESS))) {
                thickInside++;
            }
        }
        check("thickness: a thick sheet is routed further out", moved > 0, moved);
        check("thickness: both faces of a thick sheet clear the block", thickInside == 0, thickInside);
    }

    /** Area of a triangle projected onto the (a, b) plane, blocks squared. */
    private static double projectedArea(Vertex a, Vertex b, Vertex c) {
        return Math.abs((b.a() - a.a()) * (c.b() - a.b()) - (c.a() - a.a()) * (b.b() - a.b())) * 0.5;
    }

    private static double distance(Vertex a, Vertex b) {
        return Math.sqrt(Math.pow(b.a() - a.a(), 2) + Math.pow(b.b() - a.b(), 2)
                + Math.pow(b.offset() - a.offset(), 2));
    }

    /**
     * Area of the (a, b) polygon under the outermost ring, blocks squared.
     *
     * <p>This is the region the mesh actually covers: the anchor hull plus the
     * outward bow of every free edge. A taut sail makes it the hull area.
     */
    private static double outlinePolygonArea(Mesh mesh) {
        int start = mesh.rings() * mesh.spokes();
        double doubled = 0.0;
        for (int i = 0; i < mesh.spokes(); i++) {
            Vertex here = mesh.vertices().get(start + i);
            Vertex next = mesh.vertices().get(start + (i + 1) % mesh.spokes());
            doubled += here.a() * next.b() - next.a() * here.b();
        }
        return Math.abs(doubled) * 0.5;
    }

    /**
     * Largest outward bow any hull edge gets at full unfurl, blocks.
     *
     * <p>The yard edge is skipped, mirroring {@link SailMesh} — it is laced to
     * the spar and stays straight.
     */
    private static double maxEdgeBow(SailFrame frame) {
        List<Point2> hull = frame.hull();
        double max = 0.0;
        for (int i = 0; i < hull.size(); i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % hull.size());
            boolean onYard = Math.abs(from.y() - frame.minB()) < 1e-9
                    && Math.abs(to.y() - frame.minB()) < 1e-9;
            if (onYard) {
                continue;
            }
            double length = Math.hypot(to.x() - from.x(), to.y() - from.y());
            max = Math.max(max, SailMesh.edgeBow(length, frame.bulge()));
        }
        return max;
    }

    /**
     * Largest in-plane displacement of a free outline point: its edge bow plus
     * the gravity sag. Both are capped per edge, so this is the per-edge
     * maximum rather than one global constant. Full unfurl only; the checks
     * that use it build at {@code unfurl = 1}.
     */
    private static double maxOutlineDisplacement(SailFrame frame) {
        List<Point2> hull = frame.hull();
        double belly = frame.bulge();
        double max = 0.0;
        for (int i = 0; i < hull.size(); i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % hull.size());
            boolean onYard = Math.abs(from.y() - frame.minB()) < 1e-9
                    && Math.abs(to.y() - frame.minB()) < 1e-9;
            if (onYard) {
                continue;
            }
            double length = Math.hypot(to.x() - from.x(), to.y() - from.y());
            double sag = Math.min(SailMesh.GRAVITY_SAG_FRACTION * belly,
                    SailMesh.GRAVITY_SAG_MAX_FRACTION * length);
            max = Math.max(max, SailMesh.edgeBow(length, belly) + sag);
        }
        return max;
    }

    /** True when the outline ring contains this exact (a, b) point. */
    private static boolean outlineHasCorner(Mesh mesh, Point2 corner) {
        int start = mesh.rings() * mesh.spokes();
        for (int i = start; i < mesh.vertices().size(); i++) {
            Vertex vertex = mesh.vertices().get(i);
            if (Math.abs(vertex.a() - corner.x()) < 1e-9
                    && Math.abs(vertex.b() - corner.y()) < 1e-9) {
                return true;
            }
        }
        return false;
    }

    /** Shortest distance from an (a, b) point to the hull outline, in blocks. */
    private static double distanceToHull(SailFrame frame, double x, double y) {
        List<Point2> hull = frame.hull();
        double best = Double.MAX_VALUE;
        for (int i = 0; i < hull.size(); i++) {
            Point2 from = hull.get(i);
            Point2 to = hull.get((i + 1) % hull.size());
            best = Math.min(best, distanceToSegment(x, y, from, to));
        }
        return best;
    }

    private static double distanceToSegment(double x, double y, Point2 from, Point2 to) {
        double dx = to.x() - from.x();
        double dy = to.y() - from.y();
        double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared < 1e-12) {
            return Math.hypot(x - from.x(), y - from.y());
        }
        double t = ((x - from.x()) * dx + (y - from.y()) * dy) / lengthSquared;
        t = Math.max(0.0, Math.min(1.0, t));
        return Math.hypot(x - (from.x() + dx * t), y - (from.y() + dy * t));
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
