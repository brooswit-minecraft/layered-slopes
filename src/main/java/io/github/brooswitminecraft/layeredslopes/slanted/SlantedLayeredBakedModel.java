package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.ArrayList;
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
            // this PR's first head -- see MINECRAFT-625 PR #7 review). The null bucket is NOT
            // always empty for a stock layered-block model, though (MINECRAFT-626 finding): a
            // model with a face that has no "cullface" in its JSON -- e.g. the tinted top, base
            // side, and overlay side faces of layered_grass_floor_N.json -- bakes that face into
            // this null bucket instead of its own directional bucket, even though the baked quad
            // still carries a real geometric Direction. Delegating that whole bucket unchanged (as
            // before) left the stock flat top/side/overlay quads rendering underneath/over this
            // model's generated ramp geometry at the same time -- the stippled-seam/z-fighting
            // symptom. Filter it down to only the faces this model has no generated replacement
            // for.
            case DELEGATE_NULL -> unreplacedNullBucketQuads(state, rand, data, renderType, ceiling);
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
     * The stock flat model's own {@code null}-bucket quads that this model has no generated
     * replacement for -- i.e. every face EXCEPT the reshaped cap and the four reshaped sides,
     * which this model regenerates itself from {@code corners} (see {@link #capQuads}/{@link
     * #sideQuads}). See the MINECRAFT-626 finding on {@link #getQuads(BlockState, Direction,
     * RandomSource, ModelData, RenderType)}'s {@code DELEGATE_NULL} case: a stock quad with no
     * "cullface" in its model JSON (e.g. layered grass's tinted top/side/overlay faces) bakes into
     * this null bucket keyed by its own real {@link BakedQuad#getDirection()}, not by which {@code
     * getQuads(..., direction, ...)} call retrieved it -- so simply forwarding the WHOLE bucket
     * left those flat faces rendering underneath/over this model's generated ramp geometry.
     */
    private List<BakedQuad> unreplacedNullBucketQuads(BlockState state, RandomSource rand, ModelData data,
            @Nullable RenderType renderType, boolean ceiling) {
        Direction capFace = ceiling ? Direction.DOWN : Direction.UP;
        List<BakedQuad> stock = original.getQuads(state, null, rand, data, renderType);
        List<BakedQuad> kept = new ArrayList<>(stock.size());
        for (BakedQuad quad : stock) {
            Direction face = quad.getDirection();
            if (face != capFace && !face.getAxis().isHorizontal()) {
                kept.add(quad);
            }
        }
        return kept;
    }

    /**
     * Every stock quad -- across BOTH the {@code direction}-specific bucket and the null/unculled
     * bucket -- that actually, geometrically faces {@code direction} (per {@link
     * BakedQuad#getDirection()}), reused as-is for sprite/tint (no new texture assets). A stock
     * cube face commonly bakes into its matching directional bucket (e.g. a plain block's side),
     * but a face with no "cullface" in its model JSON bakes into the null bucket instead, keyed
     * only by its own geometric direction -- confirmed for layered grass's top/side/overlay faces
     * (MINECRAFT-626: {@code assets/.../layered_grass_floor_*.json} has no {@code cullface} on
     * any of those). Checking the directional bucket alone (the pre-fix behavior) found nothing
     * for grass and fell back to the particle icon -- the dirt-triangle/wrong-sprite symptom.
     * Grass's side also has TWO quads facing a given horizontal direction (a base pass and a
     * tinted overlay pass): both are returned here, in stock order, so a caller can regenerate
     * BOTH passes at the new ramp geometry instead of only the first one found.
     */
    private List<BakedQuad> referenceQuads(BlockState state, RandomSource rand, Direction direction) {
        List<BakedQuad> matches = new ArrayList<>();
        for (BakedQuad quad : original.getQuads(state, direction, rand)) {
            if (quad.getDirection() == direction) {
                matches.add(quad);
            }
        }
        if (!matches.isEmpty()) {
            return matches;
        }
        for (BakedQuad quad : original.getQuads(state, null, rand)) {
            if (quad.getDirection() == direction) {
                matches.add(quad);
            }
        }
        return matches;
    }

    private List<BakedQuad> capQuads(BlockState state, RandomSource rand, CornerHeights.ResolvedCorners corners,
            boolean ceiling, @Nullable RenderType renderType) {
        Direction capFace = ceiling ? Direction.DOWN : Direction.UP;
        List<BakedQuad> references = referenceQuads(state, rand, capFace);
        BakedQuad reference = references.isEmpty() ? null : references.get(0);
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
     * One planar quad per reference pass found for {@code direction}'s side face (see {@link
     * #referenceQuads}), running from the flat reference edge (floor y=0 for a floor-anchored
     * cell, ceiling y=1 for a ceiling-anchored one) to the two shared corner heights at that edge
     * -- always planar since one edge is a fixed constant and the other is a straight line
     * between two points, mirroring {@code SlantedLayeredBlockEntityRenderer#renderSideFace} from
     * the MINECRAFT-621 prototype. Most layered materials have exactly one reference pass (their
     * one side texture); layered grass has two -- its base side texture AND its separately tinted
     * overlay (see {@code layered_grass_floor_N.json}) -- and MINECRAFT-626 requires preserving
     * both passes (and their own tint/alpha) at the new ramp geometry, the same way the stock
     * model stacks them at the flat one. When no reference is found at all, generate the single
     * particle-icon fallback the pre-existing code used, rather than silently generating nothing.
     */
    private List<BakedQuad> sideQuads(BlockState state, RandomSource rand, CornerHeights.ResolvedCorners corners,
            boolean ceiling, Direction direction, @Nullable RenderType renderType) {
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

        List<BakedQuad> references = referenceQuads(state, rand, direction);
        if (references.isEmpty()) {
            return List.of(sideQuad(original.getParticleIcon(), -1, direction, nx, nz,
                    leftX, leftZ, leftY, rightX, rightZ, rightY, flatY));
        }
        List<BakedQuad> quads = new ArrayList<>(references.size());
        for (BakedQuad reference : references) {
            quads.add(sideQuad(reference.getSprite(), reference.getTintIndex(), direction, nx, nz,
                    leftX, leftZ, leftY, rightX, rightZ, rightY, flatY));
        }
        return quads;
    }

    private static BakedQuad sideQuad(TextureAtlasSprite sprite, int tintIndex, Direction direction, float nx, float nz,
            float leftX, float leftZ, float leftY, float rightX, float rightZ, float rightY, float flatY) {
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
        return consumer.bakeQuad();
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
