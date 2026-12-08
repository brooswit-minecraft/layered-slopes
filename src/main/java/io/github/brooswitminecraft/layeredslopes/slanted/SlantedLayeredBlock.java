package io.github.brooswitminecraft.layeredslopes.slanted;

import java.util.OptionalInt;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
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
 * <p><b>Rendering in this slice is intentionally simplified and does NOT
 * yet tilt the top face.</b> A fully neighbor-aware custom {@code BakedModel}
 * needs model data keyed off a {@code BlockEntity} in this NeoForge version
 * (plain block-state-only {@code getQuads} has no level/position to sample
 * neighbors with), which is materially more plumbing than this first slice
 * budgets for -- see the PR description for the investigated alternative
 * and why it's deferred. This block renders with the same static per-
 * layer-count box model the stock {@link LayeredBlock} materials use. The
 * real, tested, shared-corner-height computation ({@link CornerHeights#sample})
 * is wired into collision below, which is this prototype's primary technical
 * concern (DIV wheel rays and player collision via vanilla {@code Level.clip}).
 * Hooking the same computation into rendering is the next step once a
 * {@code BlockEntity}-backed model-data path is built.
 *
 * <p>Collision ({@link #getCollisionShape}) is a <b>bounded voxel-shape
 * approximation</b>, not an exact ramp mesh: the cell's footprint is split
 * into four fixed quadrant columns (NW/NE/SW/SE), each one a single box
 * whose top is that quadrant's shared corner height (falling back to this
 * cell's own flat height where that corner didn't bridge). That keeps the
 * shape to at most four boxes regardless of neighbor configuration -- cheap
 * for {@code Level.clip} (vanilla's collider contract, the same one DIV's
 * wheel rays use) and for player collision -- while still tracking the
 * same corner heights the render model uses.
 */
public class SlantedLayeredBlock extends LayeredBlock {
    public static final MapCodec<SlantedLayeredBlock> CODEC = simpleCodec(SlantedLayeredBlock::new);

    public SlantedLayeredBlock(Properties properties) {
        super(properties);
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

    private VoxelShape rampShape(BlockState state, BlockGetter level, BlockPos pos) {
        if (state.getValue(ANCHOR) != Anchor.FLOOR) {
            // Ceiling layers of this block are never produced by this class, but stay defensive: fall
            // back to the ordinary flat shape rather than bridging something this slice never promises to.
            return Block.box(0, LayerMath.minY(true, state.getValue(LAYERS)), 0, 16, LayerMath.maxY(true, state.getValue(LAYERS)), 16);
        }
        int ownHeight = state.getValue(LAYERS);
        CornerHeights.Corners corners = CornerHeights.sample(level, pos, this, state);

        VoxelShape shape = quadrantBox(0, 0, corners.nw(), ownHeight);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(8, 0, corners.ne(), ownHeight), BooleanOp.OR);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(0, 8, corners.sw(), ownHeight), BooleanOp.OR);
        shape = Shapes.joinUnoptimized(shape, quadrantBox(8, 8, corners.se(), ownHeight), BooleanOp.OR);
        return shape.optimize();
    }

    private static VoxelShape quadrantBox(int minX, int minZ, OptionalInt cornerHeight, int ownHeight) {
        int top = cornerHeight.orElse(ownHeight);
        return Block.box(minX, 0, minZ, minX + 8, top, minZ + 8);
    }
}
