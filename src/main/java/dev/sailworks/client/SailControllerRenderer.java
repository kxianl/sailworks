package dev.sailworks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.sailworks.content.controller.SailControllerBlock;
import dev.sailworks.content.controller.SailControllerBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * M1 probe renderer.
 *
 * <p>Draws a block-local axis cross plus a wireframe square that grows with the
 * unfurl value. The square is deliberately non-textured: this renderer exists
 * to verify that a block entity renderer inside a moving Sable sub-level is
 * transformed correctly. If it is, the real cloth mesh can replace the square.
 */
public class SailControllerRenderer implements BlockEntityRenderer<SailControllerBlockEntity> {

    public SailControllerRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(SailControllerBlockEntity be, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        VertexConsumer lines = bufferSource.getBuffer(RenderType.lines());

        // Local axes: +X red, +Y green, +Z blue, 1.5 blocks long.
        line(lines, poseStack, 0.5f, 0.5f, 0.5f, 2.0f, 0.5f, 0.5f, 255, 0, 0, 255);
        line(lines, poseStack, 0.5f, 0.5f, 0.5f, 0.5f, 2.0f, 0.5f, 0, 255, 0, 255);
        line(lines, poseStack, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 2.0f, 0, 0, 255, 255);

        Direction facing = be.getBlockState().getValue(SailControllerBlock.FACING);
        Vec3 normal = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());

        Vec3 up = Math.abs(normal.y) > 0.5 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 tangentA = normal.cross(up).normalize();
        Vec3 tangentB = normal.cross(tangentA).normalize();

        float unfurl = be.getClientUnfurl(partialTick);
        float half = 0.5f * unfurl;
        Vec3 center = new Vec3(0.5, 0.5, 0.5).add(normal.scale(1.0));

        Vec3 c1 = center.add(tangentA.scale(half)).add(tangentB.scale(half));
        Vec3 c2 = center.add(tangentA.scale(-half)).add(tangentB.scale(half));
        Vec3 c3 = center.add(tangentA.scale(-half)).add(tangentB.scale(-half));
        Vec3 c4 = center.add(tangentA.scale(half)).add(tangentB.scale(-half));

        int r = 0, g = 255, b = 180, a = 255;
        line(lines, poseStack, c1, c2, r, g, b, a);
        line(lines, poseStack, c2, c3, r, g, b, a);
        line(lines, poseStack, c3, c4, r, g, b, a);
        line(lines, poseStack, c4, c1, r, g, b, a);

        // Unfurl bar along the normal: length grows from 0 to 2 blocks.
        Vec3 barEnd = new Vec3(0.5, 0.5, 0.5).add(normal.scale(2.0 * unfurl));
        line(lines, poseStack, new Vec3(0.5, 0.5, 0.5), barEnd, 255, 255, 0, 255);
    }

    private static void line(VertexConsumer vc, PoseStack poseStack, Vec3 from, Vec3 to,
                             int r, int g, int b, int a) {
        line(vc, poseStack, (float) from.x, (float) from.y, (float) from.z,
                (float) to.x, (float) to.y, (float) to.z, r, g, b, a);
    }

    private static void line(VertexConsumer vc, PoseStack poseStack,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             int r, int g, int b, int a) {
        Matrix4f matrix = poseStack.last().pose();
        vc.addVertex(matrix, x1, y1, z1)
                .setColor(r, g, b, a)
                .setNormal(poseStack.last(), 0.0f, 1.0f, 0.0f);
        vc.addVertex(matrix, x2, y2, z2)
                .setColor(r, g, b, a)
                .setNormal(poseStack.last(), 0.0f, 1.0f, 0.0f);
    }
}
