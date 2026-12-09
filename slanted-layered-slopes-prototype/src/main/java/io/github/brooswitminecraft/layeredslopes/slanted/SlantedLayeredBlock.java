package io.github.brooswitminecraft.layeredslopes.slanted;

import javax.annotation.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import io.github.brooswitminecraft.layeredslopes.Anchor;
import io.github.brooswitminecraft.layeredslopes.LayerMath;
import io.github.brooswitminecraft.layeredslopes.LayeredBlock;

/**
 * Opt-in companion to {@link LayeredBlock} (MINECRAFT-621 prototype): a
 * floor-anchored-only layered block that, at each shared corner with a
 * touching eligible neighbor of this exact block, bridges to one
 * deterministic shared corner height (see {@link SharedCornerMath},
 * {@link CornerHeights}) instead of each cell's own flat top.
 *
 * <p>Scope guardrails for this first slice (see MINECRAFT-621): floor-
 * anchored layers only -- placing/stacking still goes through the base
 * {@link LayeredBlock} machinery unchanged, and this class simply never
 * creates a ceiling-anchored instance of itself.
 *
 * <p><b>Rendering</b> is a {@code BlockEntityRenderer} (see
 * {@link SlantedLayeredBlockEntity}, {@link SlantedLayeredBlockEntityRenderer}): the block's
 * baked model is never drawn ({@link #getRenderShape} returns {@link RenderShape#INVISIBLE}), and
 * the block entity renderer instead builds a top face triangulated from the exact same
 * {@link CornerHeights#sample} result (deterministically, via {@link SlantedLayeredGeometry})
 * that {@link #getCollisionShape} below reads, plus side faces that follow the same corner
 * heights so there's no visible gap between the top face and the sides. This closes the
 * MINECRAFT-621 review finding on PR #5 that the stock flat per-layer-count model rendered a flat
 * surface over a varied collider.
 *
 * <p>Collision ({@link #getCollisionShape}) is a <b>bounded voxel-shape
 * approximation</b>, not an exact ramp mesh: the cell's footprint is split
 * into four fixed quadrant columns (NW/NE/SW/SE), each one a single box
 * whose top is that quadrant's shared corner height (falling back to this
 * cell's own flat height where that corner didn't bridge). That keeps the
 * shape to at most four boxes regardless of neighbor configuration -- cheap
 * for {@code Level.clip} (vanilla's collider contract, the same one DIV's
 * wheel rays use) and for player collision -- while still tracking the
 * same corner heights the render model uses: both this method and the
 * renderer resolve corners through the single shared
 * {@link CornerHeights#resolve} so they can never disagree about a corner's
 * height.
 */
public class SlantedLayeredBlock extends LayeredBlock implements EntityBlock {
    public static final MapCodec<SlantedLayeredBlock> CODEC = simpleCodec(SlantedLayeredBlock::new);

    public SlantedLayeredBlock(Properties properties) {
        // dynamicShape() is load-bearing, not cosmetic: without it vanilla's BlockBehaviour.Cache
        // precomputes and permanently caches getCollisionShape()'s result ONCE per BlockState
        // using EmptyBlockGetter/BlockPos.ZERO (see BlockBehaviour.BlockStateBase.Cache) -- i.e.
        // with no real neighbors, so every position would silently get the same always-isolated,
        // never-bridged flat shape forever, regardless of this cell's actual live neighbors. This
        // block's shape depends on position (via CornerHeights#sample), so it must opt out of
        // that per-state cache. (Found while adding a GameTest that reads real per-quadrant box
        // heights instead of just the shape's overall bounds -- MINECRAFT-621 review finding on
        // PR #5.)
        super(properties.dynamicShape());
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /**
     * This slice is floor-anchored only (see class doc): always place/stack as a floor layer,
     * regardless of which face was clicked, instead of inheriting {@link LayeredBlock}'s
     * click-the-underside-to-hang-from-the-ceiling behavior.
     */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState existing = context.getLevel().getBlockState(context.getClickedPos());
        if (existing.is(this)) {
            return existing.setValue(LAYERS, LayerMath.addLayer(existing.getValue(LAYERS)));
        }
        return defaultBlockState();
    }

    /**
     * Shape caching that assumes a state's shape never varies by position
     * is wrong for this block (its shape depends on live neighbor state,
     * not just its own state) -- never let vanilla precompute/cache it.
     */
    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return false;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return rampShape(state, level, pos);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return rampShape(state, level, pos);
    }

    /**
     * The resolved corner heights this cell's collision shape is built from, for {@code pos} and
     * its live neighbors right now. Exposed (not just inlined into {@link #rampShape}) so the
     * renderer and tests can read the exact same values a collision check at this position would
     * -- see the class doc's "both this method and the renderer" note.
     */
    public CornerHeights.ResolvedCorners resolvedCorners(BlockState state, BlockGetter level, BlockPos pos) {
        int ownHeight = state.getValue(LAYERS);
        CornerHeights.Corners corners = CornerHeights.sample(level, pos, this, state);
        return CornerHeights.resolve(corners, ownHeight);
    }

    private VoxelShape rampShape(BlockState state, BlockGetter level, BlockPos pos) {
        if (state.getValue(ANCHOR) != Anchor.FLOOR) {
            // Ceiling layers of this block are never produced by this class, but stay defensive: fall
            // back to the ordinary flat shape rather than bridging something this slice never promises to.
            return Block.box(0, LayerMath.minY(true, state.getValue(LAYERS)), 0, 16, LayerMath.maxY(true, state.getValue(LAYERS)), 16);
        }
        CornerHeights.ResolvedCorners corners = resolvedCorners(state, level, pos);

        VoxelShape shape = quadrantBox(0, 0, corners.nw());
        shape = Shapes.joinUnoptimized(shape, quadrantBox(8, 0, corners.ne()), BooleanOp.OR);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(0, 8, corners.sw()), BooleanOp.OR);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(8, 8, corners.se()), BooleanOp.OR);
        return shape.optimize();
    }

    private static VoxelShape quadrantBox(int minX, int minZ, double top) {
        return Block.box(minX, 0, minZ, minX + 8, top, minZ + 8);
    }

    /**
     * Rendering is entirely owned by {@link SlantedLayeredBlockEntityRenderer}; the stock
     * per-layer-count baked model this block state still maps to (for break particles etc.) is
     * never drawn as the block's own geometry (see class doc).
     */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SlantedLayeredBlockEntity(pos, state);
    }
}
