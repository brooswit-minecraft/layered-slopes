package io.github.brooswitminecraft.layeredslopes.slanted;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;
import io.github.brooswitminecraft.layeredslopes.slanted.SlantedLayeredGeometry.Corner;

/**
 * Draws {@link SlantedLayeredBlock}'s top and side faces from the exact same
 * {@link CornerHeights#sample}/{@link CornerHeights#resolve} result its collision shape reads
 * (see {@link SlantedLayeredBlock#resolvedCorners}) -- see MINECRAFT-621 review finding on PR #5:
 * rendering and collision must share one shared-corner profile, not just collision.
 *
 * <p>The top face's quad is split into two triangles along a diagonal chosen deterministically by
 * {@link SlantedLayeredGeometry#chooseDiagonal} (a pure function of the four corner heights
 * alone), submitted as a single 4-vertex quad whose vertex order places that diagonal on vertices
 * 0 and 2 -- the standard way to steer a nonplanar quad's implicit (0,1,2)/(0,2,3) triangulation
 * via vertex order. Side faces are always planar (their bottom edge is fixed at y=0 for this
 * floor-anchored-only block; see {@link SlantedLayeredBlock} class doc), so each is one ordinary
 * quad running from the two shared corner heights at its edge down to the floor -- this is what
 * keeps the top face and the sides seamless, with no visible gap.
 *
 * <p>This re-derives geometry from live neighbor state every frame rather than caching it on the
 * block entity: {@link SlantedLayeredBlockEntity} persists nothing, and corner heights can change
 * whenever any neighbor does, so caching would just be one more place for render geometry to
 * silently drift out of sync with the collision shape it must match.
 *
 * <p>Texture/tint: reuses whatever sprite the stock per-layer-count baked model (still mapped to
 * by this block's blockstate, just never drawn as the block's own geometry -- see
 * {@link SlantedLayeredBlock#getRenderShape}) already resolves as its particle icon, so this adds
 * no new texture assets. Lighting uses a single flat per-face normal (up for the top face, outward
 * for each side) rather than true per-vertex slope-shaded normals -- a deliberate simplification
 * for this prototype; see the PR description.
 */
public final class SlantedLayeredBlockEntityRenderer implements BlockEntityRenderer<SlantedLayeredBlockEntity> {
    public SlantedLayeredBlockEntityRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(SlantedLayeredBlockEntity blockEntity, float partialTick, PoseStack poseStack,
            MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        Level level = blockEntity.getLevel();
        BlockPos pos = blockEntity.getBlockPos();
        BlockState state = blockEntity.getBlockState();
        if (level == null || !(state.getBlock() instanceof SlantedLayeredBlock block)
                || state.getValue(LayeredBlock.ANCHOR) != Anchor.FLOOR) {
            return;
        }

        CornerHeights.ResolvedCorners corners = block.resolvedCorners(state, level, pos);
        TextureAtlasSprite sprite = particleSprite(state);
        VertexConsumer buffer = bufferSource.getBuffer(RenderType.solid());

        renderTopFace(buffer, poseStack, corners, sprite, packedLight, packedOverlay);
        renderSideFace(buffer, poseStack, corners, Direction.NORTH, sprite, packedLight, packedOverlay);
        renderSideFace(buffer, poseStack, corners, Direction.SOUTH, sprite, packedLight, packedOverlay);
        renderSideFace(buffer, poseStack, corners, Direction.WEST, sprite, packedLight, packedOverlay);
        renderSideFace(buffer, poseStack, corners, Direction.EAST, sprite, packedLight, packedOverlay);
    }

    private static TextureAtlasSprite particleSprite(BlockState state) {
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        return model.getParticleIcon();
    }

    /** x/z in [0,1] (block-local), y in [0,1] (sixteenths/16) for a given corner. */
    private static float cornerX(Corner corner) {
        return (corner == Corner.NW || corner == Corner.SW) ? 0f : 1f;
    }

    private static float cornerZ(Corner corner) {
        return (corner == Corner.NW || corner == Corner.NE) ? 0f : 1f;
    }

    private static float cornerY(Corner corner, CornerHeights.ResolvedCorners corners) {
        return (float) (SlantedLayeredGeometry.heightOf(corner, corners.nw(), corners.ne(), corners.sw(), corners.se()) / 16.0);
    }

    private void renderTopFace(VertexConsumer buffer, PoseStack poseStack, CornerHeights.ResolvedCorners corners,
            TextureAtlasSprite sprite, int packedLight, int packedOverlay) {
        Corner[] order = SlantedLayeredGeometry.clockwiseVertexOrder(corners);
        PoseStack.Pose pose = poseStack.last();
        for (Corner corner : order) {
            float x = cornerX(corner);
            float z = cornerZ(corner);
            float y = cornerY(corner, corners);
            vertex(buffer, pose, sprite, x, y, z, x, z, 0f, 1f, 0f, packedLight, packedOverlay);
        }
    }

    /**
     * One planar quad for the side face on {@code direction}, running from this cell's floor
     * (y=0) up to the two shared corner heights at that edge -- always planar since the bottom
     * edge is a fixed constant and the top edge is a straight line between two points.
     */
    private void renderSideFace(VertexConsumer buffer, PoseStack poseStack, CornerHeights.ResolvedCorners corners,
            Direction direction, TextureAtlasSprite sprite, int packedLight, int packedOverlay) {
        Corner leftTop;
        Corner rightTop;
        switch (direction) {
            case NORTH -> { leftTop = Corner.NE; rightTop = Corner.NW; }
            case SOUTH -> { leftTop = Corner.SW; rightTop = Corner.SE; }
            case WEST -> { leftTop = Corner.NW; rightTop = Corner.SW; }
            case EAST -> { leftTop = Corner.SE; rightTop = Corner.NE; }
            default -> throw new IllegalArgumentException("not a horizontal side: " + direction);
        }
        float leftX = cornerX(leftTop);
        float leftZ = cornerZ(leftTop);
        float rightX = cornerX(rightTop);
        float rightZ = cornerZ(rightTop);
        float leftY = cornerY(leftTop, corners);
        float rightY = cornerY(rightTop, corners);

        PoseStack.Pose pose = poseStack.last();
        float nx = direction.getStepX();
        float nz = direction.getStepZ();

        vertex(buffer, pose, sprite, leftX, 0f, leftZ, 0f, 1f, nx, 0f, nz, packedLight, packedOverlay);
        vertex(buffer, pose, sprite, rightX, 0f, rightZ, 1f, 1f, nx, 0f, nz, packedLight, packedOverlay);
        vertex(buffer, pose, sprite, rightX, rightY, rightZ, 1f, 0f, nx, 0f, nz, packedLight, packedOverlay);
        vertex(buffer, pose, sprite, leftX, leftY, leftZ, 0f, 0f, nx, 0f, nz, packedLight, packedOverlay);
    }

    /**
     * Emits one vertex, applying {@code pose}'s transform to both the position and the normal.
     *
     * <p>{@code u}/{@code v} MUST be a 0..1 fraction of the sprite, not a 0..16 texel coordinate:
     * {@link TextureAtlasSprite#getU(float)}/{@code #getV(float)} compute {@code u0 + (u1-u0)*u}
     * with no /16 scaling in this pinned 1.21.1 runtime (confirmed by disassembling the shipped
     * class -- John's visual-acceptance finding on MINECRAFT-621 PR #5, "repeating multicolored
     * texture-atlas collage" instead of dirt, was this call site passing a 0..16 texel value,
     * which overshot the sprite's own [u0,u1] bounds by 16x into neighboring atlas regions).
     */
    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, TextureAtlasSprite sprite,
            float x, float y, float z, float u, float v, float nx, float ny, float nz,
            int packedLight, int packedOverlay) {
        Vector3f position = pose.pose().transformPosition(new Vector3f(x, y, z));
        Vector3f normal = pose.normal().transform(new Vector3f(nx, ny, nz));
        buffer.addVertex(position.x(), position.y(), position.z())
                .setColor(255, 255, 255, 255)
                .setUv(sprite.getU(u), sprite.getV(v))
                .setOverlay(packedOverlay)
                .setLight(packedLight)
                .setNormal(normal.x(), normal.y(), normal.z());
    }

    @Override
    public boolean shouldRenderOffScreen(SlantedLayeredBlockEntity blockEntity) {
        return false;
    }
}
