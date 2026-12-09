package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;
import io.github.brooswitminecraft.layeredslopes.slanted.SlantedLayeredGeometry.Corner;

/**
 * MINECRAFT-625: a delegating {@link BakedModel} wrapper that, once {@link
 * SlantedSlopesConfig#isEnabled()}, redraws an EXISTING {@link LayeredBlock} state's cap face
 * (top for a floor-anchored cell, underside for a ceiling-anchored one) and its four side faces
 * from this cell's shared corner heights (see {@link CornerHeights}/{@link
 * SlantedLayeredGeometry}) instead of the stock flat per-layer-count faces. Every other face
 * (the one that stays flat either way -- the underside of a floor cell, or the top of a ceiling
 * one) and every other aspect of the model (particle icon, AO, transforms, overrides...) is
 * delegated unchanged to the original baked model, so this never needs new texture assets.
 *
 * <p>This is the "model-data" render hook the MINECRAFT-625 brief anticipated as the seam for
 * EXISTING, non-block-entity blocks, replacing the MINECRAFT-621 prototype's {@code
 * BlockEntityRenderer} (which only existed because the prototype's block was a plain {@code
 * EntityBlock}): {@link #getModelData} is called by {@code SectionCompiler} for EVERY block at
 * chunk-mesh-compile time, WITH real neighbor read access (a {@code RenderChunkRegion}), even for
 * a block with no {@code BlockEntity} at all -- confirmed by reading {@code SectionCompiler}'s
 * own source (MINECRAFT-625 investigation), not assumed. That gives this model a neighbor-aware
 * sample at the exact point stock per-state baked models cannot reach one, without reintroducing
 * a block entity on every existing world's layered blocks (which MINECRAFT-625 rules out: "no
 * ... world conversion").
 *
 * <p>This re-derives geometry from whatever corner heights {@link #getModelData} resolved for
 * this compile, exactly like the prototype's renderer re-derived from live state every frame --
 * never cached on this model instance -- so corner heights can never drift out of sync with
 * {@link LayeredBlock#getCollisionShape}, which reads the exact same {@link
 * LayeredBlock#resolvedCorners}.
 */
public final class SlantedLayeredBakedModel implements BakedModel {
    private final BakedModel original;

    public SlantedLayeredBakedModel(BakedModel original) {
        this.original = original;
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
        if (!SlantedSlopesConfig.isEnabled() || !(state.getBlock() instanceof LayeredBlock block)) {
            return modelData;
        }
        CornerHeights.ResolvedCorners corners = block.resolvedCorners(state, level, pos);
        return ModelData.builder().with(SlantedCornersProperty.CORNERS, corners).build();
    }

    @Override
    @Deprecated
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction direction, RandomSource random) {
        return original.getQuads(state, direction, random);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
            ModelData data, @Nullable RenderType renderType) {
        CornerHeights.ResolvedCorners corners = data.get(SlantedCornersProperty.CORNERS);
        if (corners == null || state == null || !(state.getBlock() instanceof LayeredBlock)) {
            return original.getQuads(state, side, rand, data, renderType);
        }
        boolean ceiling = state.getValue(LayeredBlock.ANCHOR) == Anchor.CEILING;
        return switch (FaceRoute.of(side, ceiling)) {
            // Every quad this model generates (the cap and the four sides) carries a real,
            // meaningful Direction (see capQuads/sideQuads' consumer.setDirection calls) -- none
            // of them belong in the null/"unculled" bucket. The chunk renderer calls getQuads
            // once per real Direction (each subject to neighbor-occlusion culling via
            // Block.shouldRenderFace) PLUS once with direction == null for quads that have no
            // cull face and must always render regardless of neighbors. Returning our directional
            // quads again there, on top of their own per-direction calls, rendered them TWICE and
            // made the null-bucket copy immune to neighbor culling (a real, reviewed defect on
            // this PR's first head -- see MINECRAFT-625 PR #7 review). Delegate to the original
            // model's own null bucket instead, which is empty for every stock layered-block model
            // (a plain full cube), exactly matching this model having nothing uncullable to add.
            case DELEGATE_NULL -> original.getQuads(state, null, rand, data, renderType);
            case DELEGATE_FLAT, DELEGATE_OTHER -> original.getQuads(state, side, rand, data, renderType);
            case GENERATED_CAP -> capQuads(state, rand, corners, ceiling, renderType);
            case GENERATED_SIDE -> sideQuads(state, rand, corners, ceiling, side, renderType);
        };
    }

    /**
     * Which face-bucket a given {@code getQuads} call must be routed to -- isolated out of
     * {@link #getQuads(BlockState, Direction, RandomSource, ModelData, RenderType)} specifically
     * so it could be unit tested in isolation from everything else that method touches
     * (BlockState/ModelData/RenderType, none of which this logic actually needs). That attempt
     * confirmed a real, concrete constraint of this module rather than a style choice: this
     * module's {@code test} source set has no Minecraft classes on its compile classpath at all
     * -- only JUnit (see build.gradle's {@code dependencies} block) -- so even referencing the
     * plain {@link Direction} enum from a test here fails with "package net.minecraft.core does
     * not exist", confirmed by actually trying it. A {@code FaceRouteTest} is therefore not
     * feasible without promoting this module's test source set onto the Minecraft/NeoForge
     * classpath (a bigger, separate change) or laundering {@link Direction} through a
     * string/int surrogate the real call site doesn't use (which would stop testing the actual
     * code). Correctness here instead rests on this method's own small size, the inline reasoning
     * above, and {@code ./gradlew runGameTestServer} actually booting and passing with the
     * feature flipped both off and on (see MINECRAFT-625 PR #7 for that evidence) -- the
     * documented, ticket-sanctioned fallback for render-path behavior this module's unit tests
     * cannot reach.
     *
     * <p>This is the exact decision that had the duplication bug: {@code side == null} must
     * NEVER route to a generated bucket (that was the defect), and every real {@link Direction}
     * must route to EXACTLY one bucket, never two.
     */
    enum FaceRoute {
        /** The null/"unculled" bucket -- always delegates; never one of this model's own quads. */
        DELEGATE_NULL,
        /** The one face that stays flat either way (floor's underside, or ceiling's top). */
        DELEGATE_FLAT,
        /** A direction this model has no opinion on (shouldn't occur for a plain cube; kept as a safe fallback). */
        DELEGATE_OTHER,
        /** The reshaped cap: top for a floor cell, underside for a ceiling cell. */
        GENERATED_CAP,
        /** One of the four reshaped side walls. */
        GENERATED_SIDE;

        static FaceRoute of(@Nullable Direction side, boolean ceiling) {
            if (side == null) {
                return DELEGATE_NULL;
            }
            Direction capFace = ceiling ? Direction.DOWN : Direction.UP;
            Direction flatFace = ceiling ? Direction.UP : Direction.DOWN;
            if (side == flatFace) {
                return DELEGATE_FLAT;
            }
            if (side == capFace) {
                return GENERATED_CAP;
            }
            if (side.getAxis().isHorizontal()) {
                return GENERATED_SIDE;
            }
            return DELEGATE_OTHER;
        }
    }

    /** y in [0,1] (block-local fraction) for this corner, under {@code ceiling}'s mirrored mapping. */
    private static float cornerY(Corner corner, CornerHeights.ResolvedCorners corners, boolean ceiling) {
        int height = SlantedLayeredGeometry.heightOf(corner, corners.nw(), corners.ne(), corners.sw(), corners.se());
        return (ceiling ? (16 - height) : height) / 16.0f;
    }

    private static float cornerX(Corner corner) {
        return (corner == Corner.NW || corner == Corner.SW) ? 0f : 1f;
    }

    private static float cornerZ(Corner corner) {
        return (corner == Corner.NW || corner == Corner.NE) ? 0f : 1f;
    }

    /**
     * Whatever sprite/tint the stock flat model already resolves for {@code direction}'s face,
     * reused as-is (no new texture assets) -- falls back to the particle icon/no tint if this
     * block's stock model happens to carry no quad for that direction.
     */
    private BakedQuad referenceQuad(BlockState state, RandomSource rand, Direction direction) {
        List<BakedQuad> quads = original.getQuads(state, direction, rand);
        return quads.isEmpty() ? null : quads.get(0);
    }

    private List<BakedQuad> capQuads(BlockState state, RandomSource rand, CornerHeights.ResolvedCorners corners,
            boolean ceiling, @Nullable RenderType renderType) {
        Direction capFace = ceiling ? Direction.DOWN : Direction.UP;
        BakedQuad reference = referenceQuad(state, rand, capFace);
        TextureAtlasSprite sprite = reference != null ? reference.getSprite() : original.getParticleIcon();
        int tintIndex = reference != null ? reference.getTintIndex() : -1;

        // A ceiling underside's triangles must wind in the REVERSED order from a floor top's --
        // remapping Y alone cannot flip which way a quad faces (see SlantedLayeredGeometry class
        // doc: a triangle's normal Y-component depends only on X/Z, never Y), so the vertex-order
        // overload itself carries the ceiling flag, not just the Y-coordinate lookup below.
        Corner[] order = SlantedLayeredGeometry.clockwiseVertexOrder(corners, ceiling);
        QuadBakingVertexConsumer consumer = new QuadBakingVertexConsumer();
        consumer.setDirection(capFace);
        consumer.setSprite(sprite);
        consumer.setTintIndex(tintIndex);
        consumer.setShade(true);
        consumer.setHasAmbientOcclusion(true);
        for (Corner corner : order) {
            float x = cornerX(corner);
            float z = cornerZ(corner);
            float y = cornerY(corner, corners, ceiling);
            consumer.addVertex(x, y, z).setColor(255, 255, 255, 255)
                    .setUv(sprite.getU(x), sprite.getV(z))
                    .setNormal(0f, ceiling ? -1f : 1f, 0f);
        }
        return List.of(consumer.bakeQuad());
    }

    /**
     * One planar quad for {@code direction}'s side face, running from the flat reference edge
     * (floor y=0 for a floor-anchored cell, ceiling y=1 for a ceiling-anchored one) to the two
     * shared corner heights at that edge -- always planar since one edge is a fixed constant and
     * the other is a straight line between two points, mirroring {@code
     * SlantedLayeredBlockEntityRenderer#renderSideFace} from the MINECRAFT-621 prototype.
     */
    private List<BakedQuad> sideQuads(BlockState state, RandomSource rand, CornerHeights.ResolvedCorners corners,
            boolean ceiling, Direction direction, @Nullable RenderType renderType) {
        BakedQuad reference = referenceQuad(state, rand, direction);
        TextureAtlasSprite sprite = reference != null ? reference.getSprite() : original.getParticleIcon();
        int tintIndex = reference != null ? reference.getTintIndex() : -1;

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
        float leftY = cornerY(leftTop, corners, ceiling);
        float rightY = cornerY(rightTop, corners, ceiling);
        float flatY = ceiling ? 1f : 0f;

        float nx = direction.getStepX();
        float nz = direction.getStepZ();

        QuadBakingVertexConsumer consumer = new QuadBakingVertexConsumer();
        consumer.setDirection(direction);
        consumer.setSprite(sprite);
        consumer.setTintIndex(tintIndex);
        consumer.setShade(true);
        consumer.setHasAmbientOcclusion(true);
        vertex(consumer, sprite, leftX, flatY, leftZ, 0f, 1f, nx, 0f, nz);
        vertex(consumer, sprite, rightX, flatY, rightZ, 1f, 1f, nx, 0f, nz);
        vertex(consumer, sprite, rightX, rightY, rightZ, 1f, 0f, nx, 0f, nz);
        vertex(consumer, sprite, leftX, leftY, leftZ, 0f, 0f, nx, 0f, nz);
        return List.of(consumer.bakeQuad());
    }

    private static void vertex(QuadBakingVertexConsumer consumer, TextureAtlasSprite sprite,
            float x, float y, float z, float u, float v, float nx, float ny, float nz) {
        consumer.addVertex(x, y, z)
                .setColor(255, 255, 255, 255)
                .setUv(sprite.getU(u), sprite.getV(v))
                .setNormal(nx, ny, nz);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return original.useAmbientOcclusion();
    }

    @Override
    public boolean isGui3d() {
        return original.isGui3d();
    }

    @Override
    public boolean usesBlockLight() {
        return original.usesBlockLight();
    }

    @Override
    public boolean isCustomRenderer() {
        return original.isCustomRenderer();
    }

    @Override
    @Deprecated
    public TextureAtlasSprite getParticleIcon() {
        return original.getParticleIcon();
    }

    @Override
    public TextureAtlasSprite getParticleIcon(ModelData data) {
        return original.getParticleIcon(data);
    }

    @Override
    @Deprecated
    public ItemTransforms getTransforms() {
        return original.getTransforms();
    }

    @Override
    public ItemOverrides getOverrides() {
        return original.getOverrides();
    }
}
