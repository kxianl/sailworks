package dev.sailworks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.sailworks.content.controller.SailControllerBlockEntity;
import dev.sailworks.sail.SailGeometry;
import dev.sailworks.sail.SailGeometry.Point2;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the sail as a cloth sheet.
 *
 * <p>Everything is computed in block-relative coordinates: the controller's
 * block corner is the origin of the pose stack, so {@code (0.5, 0.5, 0.5)} is
 * its centre. This is the same frame the block entity sees, which is what makes
 * the maths valid inside a Sable sub-level as well as in the overworld.
 *
 * <p>Shape:
 * <ul>
 *   <li>the furling "yard" is the controller's rotation axis;</li>
 *   <li>the sheet hangs towards the anchor centroid, in the plane spanned by
 *       the axis and that direction;</li>
 *   <li>the outline is the convex hull of the projected anchors;</li>
 *   <li>furling uniformly shrinks the sheet towards the yard, so the outline
 *       stays recognisable at every unfurl value;</li>
 *   <li>a normal-direction bulge, largest at the centroid, keeps it from
 *       reading as flat cardboard.</li>
 * </ul>
 *
 * <p>Placeholder texture: vanilla white wool. The sail is decoration-first, so
 * a readable cloth surface matters more than dyed variants right now.
 */
public class SailControllerRenderer implements BlockEntityRenderer<SailControllerBlockEntity> {

    /** Vanilla cloth texture used until the mod ships its own. */
    private static final ResourceLocation CLOTH =
            ResourceLocation.withDefaultNamespace("textures/block/white_wool.png");

    /** Below this unfurl the sheet is invisible and only the roll is drawn. */
    private static final float MIN_VISIBLE_UNFURL = 0.02f;

    /** Inner ring position, as a fraction from the hull towards the centroid. */
    private static final double RING = 0.5;

    /** Bulge at the centroid, in blocks, for a 1-block-square sail. Scales with size. */
    private static final double BULGE_PER_BLOCK = 0.10;

    /** Renderer provider signature requires a context constructor. */
    public SailControllerRenderer(BlockEntityRendererProvider.Context context) {
    }

    /**
     * The sail is much larger than the controller block, so the vanilla
     * one-block bounds would cull the sheet the moment the controller leaves the
     * frustum, while the cloth is still on screen. Cover the controller, every
     * bound anchor and a margin for the bulge and the yard overhang.
     */
    @Override
    public AABB getRenderBoundingBox(SailControllerBlockEntity be) {
        BlockPos origin = be.getBlockPos();
        AABB box = new AABB(origin);
        for (BlockPos anchor : be.getAnchors()) {
            box = box.minmax(new AABB(anchor));
        }
        return box.inflate(2.0);
    }

    @Override
    public void render(SailControllerBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        List<BlockPos> anchors = be.getAnchors();
        if (anchors.size() < SailGeometry.MIN_ANCHORS) {
            return;
        }

        Frame frame = Frame.build(be, anchors);
        if (frame == null) {
            return;
        }

        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(CLOTH));
        PoseStack.Pose pose = poseStack.last();

        float unfurl = be.getClientUnfurl(partialTick);
        if (unfurl < MIN_VISIBLE_UNFURL) {
            drawRoll(consumer, pose, frame, packedLight, packedOverlay);
            return;
        }
        drawSheet(consumer, pose, frame, unfurl, packedLight, packedOverlay);
        drawYard(consumer, pose, frame, packedLight, packedOverlay);
    }

    // ------------------------------------------------------------------
    // Sheet
    // ------------------------------------------------------------------

    private static void drawSheet(VertexConsumer consumer, PoseStack.Pose pose, Frame frame, float unfurl,
                                  int light, int overlay) {
        List<Point2> hull = frame.hull();
        int count = hull.size();
        if (count < SailGeometry.MIN_ANCHORS) {
            return;
        }

        // Full-size centroid; the sheet shrinks towards the yard by scaling b.
        double centerA = 0.0;
        double centerB = 0.0;
        for (Point2 point : hull) {
            centerA += point.x();
            centerB += point.y();
        }
        centerA /= count;
        centerB /= count;

        double bulge = frame.bulge() * unfurl;
        double spanA = Math.max(1.0e-3, frame.maxA() - frame.minA());

        Vec3 center = frame.point(centerA, centerB, unfurl, bulge);

        for (int i = 0; i < count; i++) {
            Point2 a = hull.get(i);
            Point2 b = hull.get((i + 1) % count);
            Point2 innerA = lerp(a, centerA, centerB);
            Point2 innerB = lerp(b, centerA, centerB);

            Vec3 va = frame.point(a.x(), a.y(), unfurl, 0.0);
            Vec3 vb = frame.point(b.x(), b.y(), unfurl, 0.0);
            Vec3 via = frame.point(innerA.x(), innerA.y(), unfurl, bulge * 0.65);
            Vec3 vib = frame.point(innerB.x(), innerB.y(), unfurl, bulge * 0.65);

            // Outer band, then the inner ring, then the fan to the centroid.
            triangle(consumer, pose, va, vb, vib, frame.normal(), light, overlay,
                    uv(a.x(), a.y(), frame, spanA), uv(b.x(), b.y(), frame, spanA),
                    uv(innerB.x(), innerB.y(), frame, spanA));
            triangle(consumer, pose, va, vib, via, frame.normal(), light, overlay,
                    uv(a.x(), a.y(), frame, spanA), uv(innerB.x(), innerB.y(), frame, spanA),
                    uv(innerA.x(), innerA.y(), frame, spanA));
            triangle(consumer, pose, via, vib, center, frame.normal(), light, overlay,
                    uv(innerA.x(), innerA.y(), frame, spanA), uv(innerB.x(), innerB.y(), frame, spanA),
                    uv(centerA, centerB, frame, spanA));
        }
    }

    private static Point2 lerp(Point2 from, double toA, double toB) {
        return new Point2(from.x() + (toA - from.x()) * RING, from.y() + (toB - from.y()) * RING);
    }

    private static float[] uv(double a, double b, Frame frame, double spanA) {
        float u = (float) ((a - frame.minA()) / spanA);
        float v = (float) Math.max(0.0, Math.min(1.0, b / Math.max(1.0e-3, frame.maxB())));
        return new float[]{u, v};
    }

    // ------------------------------------------------------------------
    // Yard and roll
    // ------------------------------------------------------------------

    /** The rolled-up sail: a thin prism lying along the rotation axis. */
    private static void drawRoll(VertexConsumer consumer, PoseStack.Pose pose, Frame frame,
                                 int light, int overlay) {
        Vec3 along = frame.axis().scale(frame.maxA() - frame.minA());
        Vec3 base = frame.point(frame.minA(), 0.0, 1.0f, 0.0);
        Vec3 side = frame.down().scale(0.09);
        Vec3 up = frame.normal().scale(0.09);
        box(consumer, pose, base, along, side, up, frame.normal(), light, overlay);
    }

    /** A visible rod along the yard so an empty controller still reads as a mast head. */
    private static void drawYard(VertexConsumer consumer, PoseStack.Pose pose, Frame frame,
                                 int light, int overlay) {
        Vec3 along = frame.axis().scale((frame.maxA() - frame.minA()) + 0.4);
        Vec3 base = frame.point(frame.minA() - 0.2, 0.0, 1.0f, 0.0);
        Vec3 side = frame.down().scale(0.05);
        Vec3 up = frame.normal().scale(0.05);
        box(consumer, pose, base, along, side, up, frame.normal(), light, overlay);
    }

    private static void box(VertexConsumer consumer, PoseStack.Pose pose, Vec3 base, Vec3 along, Vec3 side, Vec3 up,
                            Vec3 normal, int light, int overlay) {
        Vec3 p000 = base.subtract(side).subtract(up);
        Vec3 p100 = p000.add(along);
        Vec3 p010 = p000.add(side.scale(2));
        Vec3 p110 = p100.add(side.scale(2));
        Vec3 p001 = p000.add(up.scale(2));
        Vec3 p101 = p100.add(up.scale(2));
        Vec3 p011 = p010.add(up.scale(2));
        Vec3 p111 = p110.add(up.scale(2));

        quad(consumer, pose, p000, p100, p110, p010, normal, light, overlay);
        quad(consumer, pose, p001, p011, p111, p101, normal, light, overlay);
        quad(consumer, pose, p000, p001, p101, p100, normal, light, overlay);
        quad(consumer, pose, p010, p110, p111, p011, normal, light, overlay);
        quad(consumer, pose, p000, p010, p011, p001, normal, light, overlay);
        quad(consumer, pose, p100, p101, p111, p110, normal, light, overlay);
    }

    // ------------------------------------------------------------------
    // Vertex helpers
    // ------------------------------------------------------------------

    private static void triangle(VertexConsumer consumer, PoseStack.Pose pose,
                                 Vec3 a, Vec3 b, Vec3 c, Vec3 normal, int light, int overlay,
                                 float[] uvA, float[] uvB, float[] uvC) {
        vertex(consumer, pose, a, normal, light, overlay, uvA);
        vertex(consumer, pose, b, normal, light, overlay, uvB);
        vertex(consumer, pose, c, normal, light, overlay, uvC);
    }

    private static void quad(VertexConsumer consumer, PoseStack.Pose pose,
                             Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 normal, int light, int overlay) {
        float[][] uv = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        vertex(consumer, pose, a, normal, light, overlay, uv[0]);
        vertex(consumer, pose, b, normal, light, overlay, uv[1]);
        vertex(consumer, pose, c, normal, light, overlay, uv[2]);
        vertex(consumer, pose, d, normal, light, overlay, uv[3]);
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, Vec3 position, Vec3 normal,
                               int light, int overlay, float[] uv) {
        consumer.addVertex(pose, (float) position.x, (float) position.y, (float) position.z)
                .setColor(255, 255, 255, 255)
                .setUv(uv[0], uv[1])
                .setOverlay(overlay)
                .setLight(light)
                .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }

    // ------------------------------------------------------------------
    // Frame
    // ------------------------------------------------------------------

    /**
     * Sail plane frame, in block-relative coordinates.
     *
     * <p>{@code axis} is the furling yard (the controller's facing), {@code down}
     * points from the yard towards the anchors, perpendicular to {@code axis}.
     */
    private record Frame(Vec3 origin, Vec3 axis, Vec3 down, Vec3 normal,
                         List<Point2> hull, double minA, double maxA, double maxB, double bulge) {

        static Frame build(SailControllerBlockEntity be, List<BlockPos> anchors) {
            BlockPos blockPos = be.getBlockPos();
            Vec3 origin = new Vec3(0.5, 0.5, 0.5);

            Direction facing = be.getBlockState().getValue(dev.sailworks.content.controller.SailControllerBlock.FACING);
            Vec3 axis = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());

            Vec3 centroid = Vec3.ZERO;
            List<Vec3> centers = new ArrayList<>(anchors.size());
            for (BlockPos anchor : anchors) {
                Vec3 relative = new Vec3(anchor.getX() - blockPos.getX() + 0.5,
                        anchor.getY() - blockPos.getY() + 0.5,
                        anchor.getZ() - blockPos.getZ() + 0.5);
                centers.add(relative);
                centroid = centroid.add(relative);
            }
            centroid = centroid.scale(1.0 / centers.size());

            Vec3 towards = centroid.subtract(origin);
            Vec3 down = towards.subtract(axis.scale(towards.dot(axis)));
            if (down.lengthSqr() < 1.0e-6) {
                // Anchors sit on the axis: no direction to hang towards.
                return null;
            }
            down = down.normalize();
            Vec3 normal = axis.cross(down).normalize();

            List<Point2> projected = new ArrayList<>(centers.size());
            double minA = Double.MAX_VALUE;
            double maxA = -Double.MAX_VALUE;
            double maxB = 0.0;
            for (Vec3 center : centers) {
                Vec3 relative = center.subtract(origin);
                double a = relative.dot(axis);
                double b = relative.dot(down);
                projected.add(new Point2(a, b));
                minA = Math.min(minA, a);
                maxA = Math.max(maxA, a);
                maxB = Math.max(maxB, b);
            }

            List<Point2> hull = SailGeometry.convexHull(projected);
            if (hull.size() < SailGeometry.MIN_ANCHORS) {
                return null;
            }

            // A wider sail billows more, but keep it bounded so large sails do
            // not clip through the hull they are attached to.
            double bulge = Math.min(1.0, BULGE_PER_BLOCK * Math.sqrt((maxA - minA) * Math.max(maxB, 0.1)));
            return new Frame(origin, axis, down, normal, hull, minA, maxA, maxB, bulge);
        }

        /**
         * Point on the sheet.
         *
         * @param a      coordinate along the yard, blocks
         * @param b      coordinate away from the yard, blocks (before furling)
         * @param unfurl 0..1; scales {@code b} so the sheet retracts to the yard
         * @param bulge  displacement along the plane normal, blocks
         */
        Vec3 point(double a, double b, float unfurl, double bulge) {
            return origin
                    .add(axis.scale(a))
                    .add(down.scale(b * unfurl))
                    .add(normal.scale(bulge));
        }
    }
}
